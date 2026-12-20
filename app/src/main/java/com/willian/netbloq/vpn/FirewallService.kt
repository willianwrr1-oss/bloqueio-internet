package com.willian.netbloq.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.willian.netbloq.MainActivity
import com.willian.netbloq.R
import com.willian.netbloq.data.AppRepository
import com.willian.netbloq.data.AppRule
import com.willian.netbloq.data.FirewallMode
import com.willian.netbloq.data.NetType
import com.willian.netbloq.data.Prefs
import com.willian.netbloq.data.TunnelScope
import com.willian.netbloq.wg.TunnelHolder
import com.willian.netbloq.wg.TunnelState
import com.willian.netbloq.wg.TunnelStatus
import com.willian.netbloq.wg.WgConfig
import com.willian.netbloq.wg.WgTunnel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Firewall por app com túnel criptografado opcional.
 *
 * Sem túnel: só os apps bloqueados entram na VPN e tudo que chega nela é descartado.
 * Com túnel: os apps escolhidos entram na VPN; os bloqueados são descartados e todo o resto
 * é cifrado com WireGuard e enviado ao servidor. Se o túnel cair, nada sai sem criptografia.
 */
class FirewallService : VpnService() {

    companion object {
        const val ACTION_START = "com.willian.netbloq.START"
        const val ACTION_STOP = "com.willian.netbloq.STOP"
        private const val CHANNEL = "firewall"
        private const val NOTIF_ID = 1
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private val statsLock = Any()

    private var tun: ParcelFileDescriptor? = null
    @Volatile
    private var tunOut: FileOutputStream? = null
    @Volatile
    private var currentBlocked: Set<String>? = null
    private var currentSig: List<Any?>? = null
    private var started = false
    private var lastNet: NetType? = null

    private var wg: WgTunnel? = null
    private var wgCfgText: String? = null

    private val pending = HashMap<String, Long>()
    private var pendingTotal = 0L

    private val uidCache = ConcurrentHashMap<Long, Int>()
    private val pkgCache = ConcurrentHashMap<Int, String>()
    private val uidBlocked = ConcurrentHashMap<Int, Boolean>()
    @Volatile
    private var cacheStamp = 0L

    private lateinit var cm: ConnectivityManager
    private val pkgTick = MutableStateFlow(0)

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            AppRepository.invalidate()
            pkgTick.value = pkgTick.value + 1
        }
    }

    override fun onCreate() {
        super.onCreate()
        cm = getSystemService(ConnectivityManager::class.java)
        val ch = NotificationChannel(CHANNEL, "Bloqueio ativo", NotificationManager.IMPORTANCE_LOW)
        ch.description = "Mostra que o bloqueio de internet está ligado"
        ch.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)

        val f = IntentFilter(Intent.ACTION_PACKAGE_ADDED)
        f.addAction(Intent.ACTION_PACKAGE_REMOVED)
        f.addDataScheme("package")
        ContextCompat.registerReceiver(this, pkgReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopFirewall()
            return START_NOT_STICKY
        }
        goForeground()
        if (!started) {
            started = true
            Status.running.value = true
            Prefs.setWanted(true)
            startJobs()
        }
        return START_STICKY
    }

    override fun onRevoke() {
        // O usuário desligou a VPN nas configurações ou outro app de VPN assumiu.
        stopFirewall()
        super.onRevoke()
    }

    override fun onDestroy() {
        scope.cancel()
        synchronized(lock) {
            closeTun()
            stopWg()
        }
        try {
            unregisterReceiver(pkgReceiver)
        } catch (e: Exception) {
        }
        flushStats()
        Prefs.persistStats()
        Status.running.value = false
        super.onDestroy()
    }

    // ---------------------------------------------------------------- ciclo de vida

    private fun startJobs() {
        scope.launch {
            val triggers = merge(
                Prefs.rules.map { },
                Prefs.mode.map { },
                Prefs.blockSystemInAllow.map { },
                Prefs.tunnelEnabled.map { },
                Prefs.tunnelConfig.map { },
                Prefs.tunnelScope.map { },
                Prefs.tunnelApps.map { },
                NetTracker.type.map { },
                pkgTick.map { }
            )
            // collectLatest + delay funciona como "debounce": só aplica quando as mudanças param.
            triggers.collectLatest {
                delay(300)
                applyConfig()
            }
        }
        scope.launch {
            var tick = 0
            while (isActive) {
                delay(1000)
                flushStats()
                tick++
                if (tick % 3 == 0 && Prefs.notifCounters.value) updateNotification()
                if (tick % 10 == 0) Prefs.persistStats()
            }
        }
    }

    private fun stopFirewall() {
        synchronized(lock) {
            started = false
            closeTun()
            stopWg()
        }
        flushStats()
        Prefs.persistStats()
        Prefs.setWanted(false)
        Status.running.value = false
        scope.coroutineContext.cancelChildren()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---------------------------------------------------------------- regras

    private fun marked(r: AppRule, net: NetType): Boolean = when (net) {
        NetType.WIFI -> r.wifi
        NetType.MOBILE -> r.mobile
        NetType.NONE -> r.wifi || r.mobile
    }

    /** O próprio NetBloq nunca entra na lista: precisa de internet para buscar atualização. */
    private fun computeBlocked(): Set<String> = computeBlockedRaw() - packageName

    private fun computeBlockedRaw(): Set<String> {
        val net = NetTracker.type.value
        val rules = Prefs.rules.value
        return when (Prefs.mode.value) {
            FirewallMode.BLOCK_SELECTED -> {
                val out = HashSet<String>()
                for ((pkg, r) in rules) if (marked(r, net)) out.add(pkg)
                out
            }
            FirewallMode.ALLOW_SELECTED -> {
                val blockSystem = Prefs.blockSystemInAllow.value
                val out = HashSet<String>()
                for (app in AppRepository.loadSync(this)) {
                    if (app.isSystem && !blockSystem) continue
                    val allowed = rules[app.pkg]?.let { marked(it, net) } ?: false
                    if (!allowed) out.add(app.pkg)
                }
                out
            }
        }
    }

    private fun parseCfg(text: String?): WgConfig? {
        if (text == null) return null
        return try {
            WgConfig.parse(text)
        } catch (e: Exception) {
            TunnelStatus.message.value = e.message ?: "Configuração do túnel inválida"
            null
        }
    }

    private fun applyConfig() {
        synchronized(lock) {
            if (!started) return
            val net = NetTracker.type.value
            val blocked = computeBlocked()
            val cfgText = if (Prefs.tunnelEnabled.value) Prefs.tunnelConfig.value else null
            val cfg = parseCfg(cfgText)

            if (lastNet != null && lastNet != net) wg?.onNetworkChanged()
            lastNet = net

            val sig = listOf<Any?>(
                blocked,
                if (cfg != null) cfgText else null,
                Prefs.tunnelScope.value,
                Prefs.tunnelApps.value
            )
            if (tun != null && sig == currentSig) {
                updateNotification()
                return
            }

            if (cfg == null) {
                stopWg()
            } else if (wg == null || wgCfgText != cfgText) {
                stopWg()
                startWg(cfg, cfgText)
            }
            establishTun(blocked, cfg, sig)
        }
    }

    private fun startWg(cfg: WgConfig, text: String?) {
        val t = WgTunnel(
            cfg,
            { s -> protect(s) },
            { b, off, len ->
                try {
                    tunOut?.write(b, off, len)
                } catch (e: Exception) {
                    // Interface fechada durante a troca: descarta.
                }
            }
        )
        wg = t
        wgCfgText = text
        TunnelHolder.current = t
        t.start()
    }

    private fun stopWg() {
        TunnelHolder.current = null
        wg?.stop()
        wg = null
        wgCfgText = null
    }

    private fun establishTun(blocked: Set<String>, cfg: WgConfig?, sig: List<Any?>) {
        val b = Builder().setSession("NetBloq").setBlocking(true)

        if (cfg == null) {
            // Modo só bloqueio: roteia para a VPN apenas os apps bloqueados.
            b.setMtu(1500)
                .addAddress("10.111.222.1", 32)
                .addAddress("fd00:111:222::1", 128)
                // Rotas para IPv4 e IPv6: sem a rota IPv6 o app bloqueado escaparia por ela.
                .addRoute("0.0.0.0", 0)
                .addRoute("::", 0)
            var added = 0
            for (p in blocked) {
                try {
                    b.addAllowedApplication(p)
                    added++
                } catch (e: Exception) {
                    // App desinstalado: ignora.
                }
            }
            // Sem nenhum app permitido, o Android roteia TODOS os apps pela VPN.
            // Para evitar isso, a lista nunca fica vazia: entra o próprio NetBloq.
            if (added == 0) {
                try {
                    b.addAllowedApplication(packageName)
                } catch (e: Exception) {
                }
            }
        } else {
            // Modo túnel: a interface leva o endereço e as rotas do servidor WireGuard.
            b.setMtu(cfg.mtu ?: 1280)
            for (a in cfg.addresses) {
                try {
                    b.addAddress(a.address, a.prefix)
                } catch (e: Exception) {
                }
            }
            val hasV6 = cfg.addresses.any { it.isV6 }
            for (r in cfg.allowedIps) {
                if (r.isV6 && !hasV6) continue
                try {
                    b.addRoute(r.address, r.prefix)
                } catch (e: Exception) {
                }
            }
            // O DNS precisa passar pelo túnel, senão as consultas vazam.
            val dns = if (cfg.dns.isEmpty()) listOf("1.1.1.1", "1.0.0.1") else cfg.dns
            for (d in dns) {
                try {
                    b.addDnsServer(d)
                } catch (e: Exception) {
                }
            }
            if (Prefs.tunnelScope.value == TunnelScope.ALL) {
                try {
                    b.addDisallowedApplication(packageName)
                } catch (e: Exception) {
                }
            } else {
                // Só os escolhidos + os bloqueados (que precisam estar dentro para serem descartados).
                val inside = HashSet<String>(Prefs.tunnelApps.value)
                inside.addAll(blocked)
                var added = 0
                for (p in inside) {
                    try {
                        b.addAllowedApplication(p)
                        added++
                    } catch (e: Exception) {
                    }
                }
                if (added == 0) {
                    try {
                        b.addAllowedApplication(packageName)
                    } catch (e: Exception) {
                    }
                }
            }
        }

        val fresh = try {
            b.establish()
        } catch (e: Exception) {
            TunnelStatus.message.value = "Falha ao criar a interface: ${e.message ?: "erro desconhecido"}"
            null
        }
        if (fresh == null) {
            // Permissão de VPN revogada ou configuração impossível.
            stopFirewall()
            return
        }
        val old = tun
        tunOut = null
        tun = fresh
        tunOut = FileOutputStream(fresh.fileDescriptor)
        currentBlocked = blocked
        currentSig = sig
        uidBlocked.clear()
        startReader(fresh, wg)
        try {
            old?.close()
        } catch (e: Exception) {
        }
        updateNotification()
    }

    private fun closeTun() {
        tunOut = null
        try {
            tun?.close()
        } catch (e: Exception) {
        }
        tun = null
        currentBlocked = null
        currentSig = null
    }

    // ---------------------------------------------------------------- pacotes

    private fun startReader(pfd: ParcelFileDescriptor, w: WgTunnel?) {
        val t = Thread({
            val input = FileInputStream(pfd.fileDescriptor)
            val buf = ByteArray(32768)
            try {
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) {
                        if (w == null) countDrop(ownerUid(buf, n)) else onTunnelPacket(w, buf, n)
                    }
                }
            } catch (e: Exception) {
                // Interface fechada: fim da leitura.
            }
        }, "netbloq-reader")
        t.isDaemon = true
        t.start()
    }

    /** Com túnel: descarta o que é de app bloqueado e envia o resto cifrado. */
    private fun onTunnelPacket(w: WgTunnel, buf: ByteArray, n: Int) {
        val blocked = currentBlocked
        if (blocked != null && blocked.isNotEmpty()) {
            val uid = ownerUid(buf, n)
            if (uid >= 0 && isUidBlocked(uid, blocked)) {
                countDrop(uid)
                return
            }
        }
        w.sendPacket(buf, n)
    }

    private fun isUidBlocked(uid: Int, blocked: Set<String>): Boolean {
        val cached = uidBlocked[uid]
        if (cached != null) return cached
        val pkgs = packageManager.getPackagesForUid(uid)
        val result = pkgs != null && pkgs.any { it in blocked }
        uidBlocked[uid] = result
        return result
    }

    private fun countDrop(uid: Int) {
        val pkg = if (uid >= 0) pkgOfUid(uid) else null
        synchronized(statsLock) {
            pendingTotal++
            if (pkg != null) pending[pkg] = (pending[pkg] ?: 0L) + 1L
        }
    }

    private fun pkgOfUid(uid: Int): String? {
        val cached = pkgCache[uid]
        if (cached != null) return cached.ifEmpty { null }
        val name = try {
            packageManager.getPackagesForUid(uid)?.firstOrNull() ?: ""
        } catch (e: Exception) {
            ""
        }
        pkgCache[uid] = name
        return name.ifEmpty { null }
    }

    /** Descobre qual app gerou o pacote (Android 10+, permitido ao app dono da VPN). */
    private fun ownerUid(buf: ByteArray, n: Int): Int {
        val now = SystemClock.elapsedRealtime()
        if (now - cacheStamp > 10_000 || uidCache.size > 2000) {
            uidCache.clear()
            cacheStamp = now
        }
        try {
            if (n < 20) return -1
            val version = (buf[0].toInt() shr 4) and 0xF
            val proto: Int
            val hdr: Int
            val src: ByteArray
            val dst: ByteArray
            if (version == 4) {
                hdr = (buf[0].toInt() and 0xF) * 4
                proto = buf[9].toInt() and 0xFF
                src = buf.copyOfRange(12, 16)
                dst = buf.copyOfRange(16, 20)
            } else if (version == 6) {
                if (n < 40) return -1
                hdr = 40
                proto = buf[6].toInt() and 0xFF
                src = buf.copyOfRange(8, 24)
                dst = buf.copyOfRange(24, 40)
            } else {
                return -1
            }
            if (proto != 6 && proto != 17) return -1
            if (n < hdr + 4) return -1
            val sp = ((buf[hdr].toInt() and 0xFF) shl 8) or (buf[hdr + 1].toInt() and 0xFF)
            val dp = ((buf[hdr + 2].toInt() and 0xFF) shl 8) or (buf[hdr + 3].toInt() and 0xFF)
            val key = (proto.toLong() shl 32) or sp.toLong()
            val cached = uidCache[key]
            if (cached != null) return cached
            val uid = cm.getConnectionOwnerUid(
                proto,
                InetSocketAddress(InetAddress.getByAddress(src), sp),
                InetSocketAddress(InetAddress.getByAddress(dst), dp)
            )
            uidCache[key] = uid
            return uid
        } catch (e: Exception) {
            return -1
        }
    }

    private fun flushStats() {
        val (total, map) = synchronized(statsLock) {
            val r = Pair(pendingTotal, HashMap(pending))
            pendingTotal = 0L
            pending.clear()
            r
        }
        if (total > 0) Prefs.addStats(total, map)
    }

    // ---------------------------------------------------------------- notificação

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, FirewallService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val count = currentBlocked?.size ?: 0
        val net = NetTracker.label(NetTracker.type.value)
        val nf = NumberFormat.getInstance(Locale("pt", "BR"))
        var text = if (count == 1) "1 app sem internet · $net" else "$count apps sem internet · $net"
        if (wg != null) {
            text += when (TunnelStatus.state.value) {
                TunnelState.UP -> " · túnel cifrado ativo"
                TunnelState.CONNECTING -> " · conectando o túnel"
                TunnelState.OFF -> ""
            }
        }
        if (Prefs.notifCounters.value) {
            text += " · ${nf.format(Prefs.totalBlocked.value)} tentativas barradas"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("Bloqueio ativo")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .addAction(0, "Parar", stop)
            .build()
    }

    private fun goForeground() {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun updateNotification() {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
        } catch (e: Exception) {
        }
    }
}
