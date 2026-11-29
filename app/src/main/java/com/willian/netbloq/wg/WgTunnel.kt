package com.willian.netbloq.wg

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

enum class TunnelState { OFF, CONNECTING, UP }

/** Estado do túnel para a interface. */
object TunnelStatus {
    val state = MutableStateFlow(TunnelState.OFF)
    val message = MutableStateFlow("")
    val endpoint = MutableStateFlow("")

    /** Instante (ms desde 1970) do último handshake concluído; 0 = nunca. */
    val lastHandshake = MutableStateFlow(0L)
    val tx = MutableStateFlow(0L)
    val rx = MutableStateFlow(0L)

    fun reset() {
        state.value = TunnelState.OFF
        message.value = ""
        endpoint.value = ""
        lastHandshake.value = 0L
        tx.value = 0L
        rx.value = 0L
    }
}

/** Acesso ao túnel em execução (usado pela tela para o teste de conexão). */
object TunnelHolder {
    @Volatile
    var current: WgTunnel? = null
}

class ProbeResult(val ok: Boolean, val ms: Long, val detail: String)

/**
 * Cliente WireGuard em espaço de usuário (somente o papel de iniciador).
 *
 * Segue o protocolo Noise_IKpsk2 da especificação: handshake, mensagens de transporte,
 * troca de chaves a cada 2 minutos, keepalive e proteção contra repetição de pacotes.
 * Se o túnel não estiver conectado, os pacotes são retidos por pouco tempo e depois
 * descartados: nunca saem sem criptografia.
 *
 * Não implementa: papel de respondedor, cookie reply (servidor sob ataque) e vários peers.
 */
class WgTunnel(
    private val cfg: WgConfig,
    private val protectSocket: (DatagramSocket) -> Boolean,
    private val toTun: (ByteArray, Int, Int) -> Unit
) {
    companion object {
        private val ASCII = Charsets.US_ASCII
        private val CONSTRUCTION = "Noise_IKpsk2_25519_ChaChaPoly_BLAKE2s".toByteArray(ASCII)
        private val IDENTIFIER = "WireGuard v1 zx2c4 Jason@zx2c4.com".toByteArray(ASCII)
        private val LABEL_MAC1 = "mac1----".toByteArray(ASCII)
        private val EMPTY = ByteArray(0)
        private const val REKEY_AFTER_MS = 120_000L
        private const val REJECT_AFTER_MS = 180_000L
        private const val REKEY_TIMEOUT_MS = 5_000L
        private const val QUEUE_MAX = 32
    }

    private class Probe(val dstIp: ByteArray, val srcPort: Int, val id: Int) {
        val latch = java.util.concurrent.CountDownLatch(1)
        @Volatile var ok = false
        @Volatile var detail = ""
    }

    private class Handshake(val chain: ByteArray, val hash: ByteArray, val ePriv: ByteArray, val localIdx: Int)

    private class Session(
        val localIdx: Int,
        val remoteIdx: Int,
        val sendKey: ByteArray,
        val recvKey: ByteArray,
        val created: Long
    ) {
        var sendCounter = 0L
        private var maxSeen = -1L
        private val seen = BooleanArray(WINDOW)

        /** Janela anti-repetição de 2048 pacotes. */
        @Synchronized
        fun accept(c: Long): Boolean {
            if (c < 0) return false
            if (c + WINDOW <= maxSeen) return false
            if (c > maxSeen) {
                val from = maxSeen + 1
                val n = minOf(c - maxSeen, WINDOW.toLong())
                for (i in 0 until n) seen[((from + i) % WINDOW).toInt()] = false
                maxSeen = c
            } else if (seen[(c % WINDOW).toInt()]) {
                return false
            }
            seen[(c % WINDOW).toInt()] = true
            return true
        }

        companion object {
            const val WINDOW = 2048
        }
    }

    private val rnd = SecureRandom()
    private val staticPub = WgCrypto.publicKey(cfg.privateKey)
    private val psk = cfg.presharedKey ?: ByteArray(32)
    private val mac1KeyOut = WgCrypto.hash(LABEL_MAC1, cfg.peerPublicKey)
    private val mac1KeyIn = WgCrypto.hash(LABEL_MAC1, staticPub)
    private val ciInit = WgCrypto.hash(CONSTRUCTION)
    private val hiInit = WgCrypto.hash(WgCrypto.hash(ciInit, IDENTIFIER), cfg.peerPublicKey)
    private val staticStatic = WgCrypto.dh(cfg.privateKey, cfg.peerPublicKey)
    private val mtu = cfg.mtu ?: 1280

    private val lock = Any()
    @Volatile
    private var running = false

    private var socket: DatagramSocket? = null
    @Volatile
    private var endpoint: InetSocketAddress? = null
    private var lastResolveAt = 0L

    private var pending: Handshake? = null
    private val sessions = HashMap<Int, Session>()
    private var current: Session? = null
    private val queue = ArrayDeque<ByteArray>()

    @Volatile
    private var lastSend = 0L
    private var lastInitAt = 0L
    private var lastTs = 0L

    @Volatile
    private var probe: Probe? = null

    private val txBytes = AtomicLong()
    private val rxBytes = AtomicLong()

    private var recvThread: Thread? = null
    private var timerThread: Thread? = null

    // ------------------------------------------------------------------ ciclo de vida

    fun start() {
        if (running) return
        running = true
        TunnelStatus.reset()
        TunnelStatus.state.value = TunnelState.CONNECTING
        openSocket()
        recvThread = Thread({ recvLoop() }, "wg-recv").also { it.isDaemon = true; it.start() }
        timerThread = Thread({ timerLoop() }, "wg-timer").also { it.isDaemon = true; it.start() }
    }

    fun stop() {
        running = false
        synchronized(lock) {
            try {
                socket?.close()
            } catch (e: Exception) {
            }
            socket = null
            sessions.clear()
            current = null
            pending = null
            queue.clear()
        }
        recvThread?.interrupt()
        timerThread?.interrupt()
        TunnelStatus.reset()
    }

    /** O celular trocou de rede: novo socket e um keepalive para o servidor aprender o novo endereço. */
    fun onNetworkChanged() {
        if (!running) return
        endpoint = null
        openSocket()
        synchronized(lock) { lastInitAt = 0L }
        lastSend = 0L
    }

    private fun openSocket() {
        val s = try {
            DatagramSocket()
        } catch (e: Exception) {
            TunnelStatus.message.value = "Não foi possível abrir a conexão"
            return
        }
        if (!protectSocket(s)) {
            TunnelStatus.message.value = "O Android recusou proteger a conexão do túnel"
            try {
                s.close()
            } catch (e: Exception) {
            }
            return
        }
        var old: DatagramSocket? = null
        synchronized(lock) {
            old = socket
            socket = s
        }
        try {
            old?.close()
        } catch (e: Exception) {
        }
    }

    private fun resolveEndpoint() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastResolveAt < 3000) return
        lastResolveAt = now
        try {
            val a = InetAddress.getByName(cfg.endpointHost)
            endpoint = InetSocketAddress(a, cfg.endpointPort)
            TunnelStatus.endpoint.value = "${a.hostAddress}:${cfg.endpointPort}"
        } catch (e: Exception) {
            TunnelStatus.message.value = "Não foi possível encontrar o servidor ${cfg.endpointHost}"
        }
    }

    // ------------------------------------------------------------------ laços

    private fun recvLoop() {
        val buf = ByteArray(4096)
        val pkt = DatagramPacket(buf, buf.size)
        while (running) {
            val s = synchronized(lock) { socket }
            if (s == null) {
                sleepQuiet(200)
                continue
            }
            try {
                pkt.length = buf.size
                s.receive(pkt)
            } catch (e: Exception) {
                if (!running) break
                sleepQuiet(100)
                continue
            }
            try {
                handle(buf, pkt.length, pkt)
            } catch (e: Exception) {
                // Pacote malformado: ignora.
            }
        }
    }

    private fun timerLoop() {
        var tick = 0
        while (running) {
            if (!sleepQuiet(500)) break
            val now = SystemClock.elapsedRealtime()
            if (endpoint == null) resolveEndpoint()

            var doInit = false
            var doKeepalive = false
            synchronized(lock) {
                val cur = current
                if (cur != null && now - cur.created >= REJECT_AFTER_MS) {
                    current = null
                    TunnelStatus.state.value = TunnelState.CONNECTING
                }
                val c = current
                val needsHandshake = c == null || now - c.created >= REKEY_AFTER_MS
                if (needsHandshake && now - lastInitAt >= REKEY_TIMEOUT_MS) doInit = true
                if (c != null && cfg.keepalive > 0 && now - lastSend >= cfg.keepalive * 1000L) {
                    doKeepalive = true
                }
            }
            if (doInit) sendInitiation()
            if (doKeepalive) sendKeepalive()
            tick++
            if (tick % 2 == 0) {
                TunnelStatus.tx.value = txBytes.get()
                TunnelStatus.rx.value = rxBytes.get()
            }
        }
    }

    private fun sleepQuiet(ms: Long): Boolean = try {
        Thread.sleep(ms)
        true
    } catch (e: InterruptedException) {
        false
    }

    // ------------------------------------------------------------------ handshake

    private fun timestamp(): ByteArray {
        val nowNs = System.currentTimeMillis() * 1_000_000L
        lastTs = maxOf(nowNs, lastTs + 1)
        val secs = lastTs / 1_000_000_000L + 0x400000000000000aL
        val nanos = (lastTs % 1_000_000_000L).toInt()
        return ByteBuffer.allocate(12).putLong(secs).putInt(nanos).array()
    }

    private fun sendInitiation() {
        val ep = endpoint ?: return
        val ePriv = ByteArray(32)
        rnd.nextBytes(ePriv)
        val ePub = WgCrypto.publicKey(ePriv)

        var idx = 0
        synchronized(lock) {
            do {
                idx = rnd.nextInt()
            } while (idx == 0 || sessions.containsKey(idx))
        }

        val c1 = WgCrypto.kdf1(ciInit, ePub)
        var h = WgCrypto.hash(hiInit, ePub)
        val (c2, k1) = WgCrypto.kdf2(c1, WgCrypto.dh(ePriv, cfg.peerPublicKey))
        val encStatic = WgCrypto.aeadEncrypt(k1, 0L, staticPub, 0, staticPub.size, h)
        h = WgCrypto.hash(h, encStatic)
        val (c3, k2) = WgCrypto.kdf2(c2, staticStatic)
        val ts = timestamp()
        val encTs = WgCrypto.aeadEncrypt(k2, 0L, ts, 0, ts.size, h)
        h = WgCrypto.hash(h, encTs)

        val msg = ByteArray(148)
        msg[0] = 1
        putLe32(msg, 4, idx)
        System.arraycopy(ePub, 0, msg, 8, 32)
        System.arraycopy(encStatic, 0, msg, 40, 48)
        System.arraycopy(encTs, 0, msg, 88, 28)
        val mac1 = WgCrypto.mac16(mac1KeyOut, msg, 0, 116)
        System.arraycopy(mac1, 0, msg, 116, 16)

        synchronized(lock) {
            pending = Handshake(c3, h, ePriv, idx)
            lastInitAt = SystemClock.elapsedRealtime()
        }
        sendRaw(msg, msg.size, ep)
    }

    private fun handleResponse(buf: ByteArray, len: Int) {
        if (len != 92) return
        val sender = getLe32(buf, 4)
        val receiver = getLe32(buf, 8)
        val hs = synchronized(lock) { pending } ?: return
        if (hs.localIdx != receiver) return

        val mac = WgCrypto.mac16(mac1KeyIn, buf, 0, 60)
        if (!WgCrypto.constantTimeEquals(mac, 0, buf, 60, 16)) return

        val ePub = buf.copyOfRange(12, 44)
        var c = WgCrypto.kdf1(hs.chain, ePub)
        var h = WgCrypto.hash(hs.hash, ePub)
        c = WgCrypto.kdf1(c, WgCrypto.dh(hs.ePriv, ePub))
        c = WgCrypto.kdf1(c, WgCrypto.dh(cfg.privateKey, ePub))
        val (c4, tau, k) = WgCrypto.kdf3(c, psk)
        h = WgCrypto.hash(h, tau)
        WgCrypto.aeadDecrypt(k, 0L, buf, 44, 16, h) ?: return

        val (tSend, tRecv) = WgCrypto.kdf2(c4, EMPTY)
        val now = SystemClock.elapsedRealtime()
        val session = Session(hs.localIdx, sender, tSend, tRecv, now)
        var flush: List<ByteArray> = emptyList()
        synchronized(lock) {
            if (pending !== hs) return
            pending = null
            sessions.entries.removeAll { now - it.value.created > REJECT_AFTER_MS * 3 }
            sessions[session.localIdx] = session
            current = session
            flush = ArrayList(queue)
            queue.clear()
        }
        TunnelStatus.state.value = TunnelState.UP
        TunnelStatus.message.value = ""
        TunnelStatus.lastHandshake.value = System.currentTimeMillis()

        if (flush.isEmpty()) {
            sendTransport(session, EMPTY, 0)
        } else {
            for (p in flush) sendTransport(session, p, p.size)
        }
    }

    // ------------------------------------------------------------------ dados

    private fun handle(buf: ByteArray, len: Int, pkt: DatagramPacket) {
        if (len < 4) return
        when (buf[0].toInt() and 0xFF) {
            2 -> handleResponse(buf, len)
            4 -> handleTransport(buf, len, pkt)
            else -> {
                // Tipo 1 (iniciação do servidor) e 3 (cookie) não são tratados.
            }
        }
    }

    private fun handleTransport(buf: ByteArray, len: Int, pkt: DatagramPacket) {
        if (len < 32) return
        val receiverIdx = getLe32(buf, 4)
        val counter = getLe64(buf, 8)
        val s = synchronized(lock) { sessions[receiverIdx] } ?: return
        val plain = WgCrypto.aeadDecrypt(s.recvKey, counter, buf, 16, len - 16, EMPTY) ?: return
        if (!s.accept(counter)) return

        rxBytes.addAndGet(len.toLong())
        // Roaming: o servidor pode ter mudado de endereço.
        try {
            endpoint = InetSocketAddress(pkt.address, pkt.port)
        } catch (e: Exception) {
        }
        if (plain.isEmpty()) return // keepalive
        val ipLen = ipPacketLength(plain)
        if (ipLen <= 0 || ipLen > plain.size) return
        val pr = probe
        if (pr != null && matchProbe(plain, ipLen, pr)) return
        toTun(plain, 0, ipLen)
    }

    /** Recebe um pacote IP vindo da interface virtual e o envia cifrado. */
    fun sendPacket(buf: ByteArray, n: Int) {
        val s = synchronized(lock) {
            val c = current
            if (c == null) {
                if (queue.size >= QUEUE_MAX) queue.removeFirst()
                queue.addLast(buf.copyOf(n))
            }
            c
        } ?: return
        sendTransport(s, buf, n)
    }

    private fun sendKeepalive() {
        val s = synchronized(lock) { current } ?: return
        sendTransport(s, EMPTY, 0)
    }

    private fun sendTransport(s: Session, buf: ByteArray, n: Int) {
        val ep = endpoint ?: return
        val padded = if (n == 0) 0 else minOf(((n + 15) / 16) * 16, maxOf(mtu, n))
        val plain = ByteArray(padded)
        System.arraycopy(buf, 0, plain, 0, n)
        val counter = synchronized(s) { s.sendCounter++ }
        val ct = WgCrypto.aeadEncrypt(s.sendKey, counter, plain, 0, padded, EMPTY)
        val out = ByteArray(16 + ct.size)
        out[0] = 4
        putLe32(out, 4, s.remoteIdx)
        putLe64(out, 8, counter)
        System.arraycopy(ct, 0, out, 16, ct.size)
        sendRaw(out, out.size, ep)
        txBytes.addAndGet(out.size.toLong())
        lastSend = SystemClock.elapsedRealtime()
    }

    private fun sendRaw(data: ByteArray, len: Int, ep: InetSocketAddress) {
        val s = synchronized(lock) { socket } ?: return
        try {
            s.send(DatagramPacket(data, len, ep))
        } catch (e: Exception) {
            // Rede indisponível no momento: o handshake tenta de novo.
        }
    }

    // ------------------------------------------------------------------ teste de conexão

    /**
     * Envia uma consulta DNS (tipo A) PELO TÚNEL, direto no protocolo, e espera a resposta.
     * Prova que o handshake, a cifra nos dois sentidos e o roteamento do servidor funcionam.
     * Bloqueante: chame fora da thread principal.
     */
    fun dnsProbe(server: String, name: String, timeoutMs: Long = 4000): ProbeResult {
        val s = synchronized(lock) { current }
            ?: return ProbeResult(false, 0, "túnel sem sessão (a troca de chaves ainda não terminou)")
        val srcCidr = cfg.addresses.firstOrNull { !it.isV6 }
            ?: return ProbeResult(false, 0, "a configuração não tem endereço IPv4")
        val dst = try {
            InetAddress.getByName(server).address
        } catch (e: Exception) {
            return ProbeResult(false, 0, "endereço de DNS inválido")
        }
        if (dst.size != 4) return ProbeResult(false, 0, "o teste só usa DNS IPv4")
        val src = InetAddress.getByName(srcCidr.address).address
        val port = 40000 + rnd.nextInt(20000)
        val id = rnd.nextInt(65536)
        val pkt = buildDnsQuery(src, dst, port, id, name)
        val p = Probe(dst, port, id)
        probe = p
        val t0 = SystemClock.elapsedRealtime()
        sendTransport(s, pkt, pkt.size)
        val got = try {
            p.latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            false
        }
        probe = null
        val ms = SystemClock.elapsedRealtime() - t0
        return if (!got) ProbeResult(false, ms, "sem resposta em ${timeoutMs / 1000} s")
        else ProbeResult(p.ok, ms, p.detail)
    }

    private fun buildDnsQuery(src: ByteArray, dst: ByteArray, srcPort: Int, id: Int, name: String): ByteArray {
        val q = java.io.ByteArrayOutputStream()
        q.write(id shr 8); q.write(id and 0xFF)
        q.write(0x01); q.write(0x00) // recursão desejada
        q.write(0); q.write(1) // uma pergunta
        for (i in 0 until 6) q.write(0)
        for (label in name.split('.')) {
            val b = label.toByteArray(Charsets.US_ASCII)
            q.write(b.size)
            q.write(b)
        }
        q.write(0)
        q.write(0); q.write(1) // tipo A
        q.write(0); q.write(1) // classe IN
        val dns = q.toByteArray()
        val udpLen = 8 + dns.size
        val total = 20 + udpLen
        val p = ByteArray(total)
        p[0] = 0x45
        p[2] = (total shr 8).toByte(); p[3] = total.toByte()
        val ipId = rnd.nextInt(65536)
        p[4] = (ipId shr 8).toByte(); p[5] = ipId.toByte()
        p[6] = 0x40 // não fragmentar
        p[8] = 64
        p[9] = 17 // UDP
        System.arraycopy(src, 0, p, 12, 4)
        System.arraycopy(dst, 0, p, 16, 4)
        val ck = ipChecksum(p, 20)
        p[10] = (ck shr 8).toByte(); p[11] = ck.toByte()
        p[20] = (srcPort shr 8).toByte(); p[21] = srcPort.toByte()
        p[22] = 0; p[23] = 53
        p[24] = (udpLen shr 8).toByte(); p[25] = udpLen.toByte()
        System.arraycopy(dns, 0, p, 28, dns.size)
        return p
    }

    private fun ipChecksum(p: ByteArray, len: Int): Int {
        var sum = 0
        var i = 0
        while (i < len) {
            sum += ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
            i += 2
        }
        while ((sum shr 16) != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum.inv() and 0xFFFF
    }

    private fun u16(p: ByteArray, o: Int): Int = ((p[o].toInt() and 0xFF) shl 8) or (p[o + 1].toInt() and 0xFF)

    private fun skipName(p: ByteArray, start: Int, len: Int): Int {
        var pos = start
        while (pos < len) {
            val b = p[pos].toInt() and 0xFF
            if (b == 0) return pos + 1
            if ((b and 0xC0) == 0xC0) return pos + 2
            pos += b + 1
        }
        return len
    }

    /** Se o pacote decifrado é a resposta da sonda, registra o resultado e o retém (não vai ao app). */
    private fun matchProbe(p: ByteArray, len: Int, pr: Probe): Boolean {
        if (len < 28 || ((p[0].toInt() shr 4) and 0xF) != 4) return false
        val ihl = (p[0].toInt() and 0xF) * 4
        if (p[9].toInt() != 17 || len < ihl + 8 + 12) return false
        for (i in 0 until 4) if (p[12 + i] != pr.dstIp[i]) return false
        if (u16(p, ihl + 2) != pr.srcPort) return false
        val d = ihl + 8
        if (u16(p, d) != pr.id) return false
        val rcode = p[d + 3].toInt() and 0xF
        val qd = u16(p, d + 4)
        val an = u16(p, d + 6)
        var pos = d + 12
        for (i in 0 until qd) {
            pos = skipName(p, pos, len) + 4
        }
        var ip: String? = null
        for (i in 0 until an) {
            pos = skipName(p, pos, len)
            if (pos + 10 > len) break
            val type = u16(p, pos)
            val rdlen = u16(p, pos + 8)
            if (type == 1 && rdlen == 4 && pos + 14 <= len) {
                ip = (0 until 4).joinToString(".") { (p[pos + 10 + it].toInt() and 0xFF).toString() }
                break
            }
            pos += 10 + rdlen
        }
        pr.ok = rcode == 0 && ip != null
        pr.detail = when {
            ip != null -> ip
            rcode != 0 -> "o servidor respondeu com erro (código $rcode)"
            else -> "resposta sem endereço"
        }
        pr.latch.countDown()
        return true
    }

    // ------------------------------------------------------------------ utilitários

    private fun ipPacketLength(p: ByteArray): Int {
        if (p.isEmpty()) return 0
        return when ((p[0].toInt() shr 4) and 0xF) {
            4 -> if (p.size >= 4) ((p[2].toInt() and 0xFF) shl 8) or (p[3].toInt() and 0xFF) else 0
            6 -> if (p.size >= 6) 40 + (((p[4].toInt() and 0xFF) shl 8) or (p[5].toInt() and 0xFF)) else 0
            else -> 0
        }
    }

    private fun putLe32(b: ByteArray, off: Int, v: Int) {
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).putInt(off, v)
    }

    private fun putLe64(b: ByteArray, off: Int, v: Long) {
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).putLong(off, v)
    }

    private fun getLe32(b: ByteArray, off: Int): Int =
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getInt(off)

    private fun getLe64(b: ByteArray, off: Int): Long =
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getLong(off)
}
