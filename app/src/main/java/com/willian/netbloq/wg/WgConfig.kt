package com.willian.netbloq.wg

import android.util.Base64

data class Cidr(val address: String, val prefix: Int) {
    val isV6: Boolean get() = address.contains(':')
}

/** Configuração WireGuard no formato do arquivo .conf (um único peer). */
class WgConfig(
    val privateKey: ByteArray,
    val addresses: List<Cidr>,
    val dns: List<String>,
    val mtu: Int?,
    val peerPublicKey: ByteArray,
    val presharedKey: ByteArray?,
    val allowedIps: List<Cidr>,
    val endpointHost: String,
    val endpointPort: Int,
    val keepalive: Int
) {
    val peerFingerprint: String
        get() = Base64.encodeToString(peerPublicKey, Base64.NO_WRAP).take(8)

    val endpointText: String get() = "$endpointHost:$endpointPort"

    companion object {
        /** Lê o texto do .conf. Lança IllegalArgumentException com uma mensagem em português. */
        fun parse(text: String): WgConfig {
            var section = ""
            var peers = 0
            var priv: ByteArray? = null
            val addresses = ArrayList<Cidr>()
            val dns = ArrayList<String>()
            var mtu: Int? = null
            var pub: ByteArray? = null
            var psk: ByteArray? = null
            val allowed = ArrayList<Cidr>()
            var host: String? = null
            var port = 51820
            var keepalive = 0

            for (raw in text.lines()) {
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                if (line.startsWith("[")) {
                    section = line.lowercase()
                    if (section == "[peer]") peers++
                    continue
                }
                val eq = line.indexOf('=')
                if (eq < 0) continue
                val k = line.substring(0, eq).trim().lowercase()
                val v = line.substring(eq + 1).trim()

                if (section == "[interface]") {
                    when (k) {
                        "privatekey" -> priv = key(v, "PrivateKey")
                        "address" -> addresses.addAll(cidrs(v))
                        "dns" -> for (d in v.split(',')) {
                            val t = d.trim()
                            if (isIp(t)) dns.add(t)
                        }
                        "mtu" -> mtu = v.toIntOrNull()?.takeIf { it in 576..1500 }
                    }
                } else if (section == "[peer]" && peers == 1) {
                    when (k) {
                        "publickey" -> pub = key(v, "PublicKey")
                        "presharedkey" -> psk = key(v, "PresharedKey")
                        "allowedips" -> allowed.addAll(cidrs(v))
                        "persistentkeepalive" -> keepalive = v.toIntOrNull()?.coerceIn(0, 600) ?: 0
                        "endpoint" -> {
                            try {
                                if (v.startsWith("[")) {
                                    val e = v.indexOf(']')
                                    host = v.substring(1, e)
                                    port = v.substring(e + 2).toInt()
                                } else {
                                    val c = v.lastIndexOf(':')
                                    host = v.substring(0, c)
                                    port = v.substring(c + 1).toInt()
                                }
                            } catch (e: Exception) {
                                throw IllegalArgumentException("Endpoint inválido")
                            }
                        }
                    }
                }
            }

            val p = priv ?: throw IllegalArgumentException("Falta a PrivateKey na seção [Interface]")
            if (addresses.isEmpty()) throw IllegalArgumentException("Falta o Address na seção [Interface]")
            val pk = pub ?: throw IllegalArgumentException("Falta a PublicKey na seção [Peer]")
            val h = host ?: throw IllegalArgumentException("Falta o Endpoint na seção [Peer]")
            if (allowed.isEmpty()) allowed.add(Cidr("0.0.0.0", 0))
            return WgConfig(p, addresses, dns, mtu, pk, psk, allowed, h, port, keepalive)
        }

        private fun key(v: String, name: String): ByteArray {
            val b = try {
                Base64.decode(v, Base64.DEFAULT)
            } catch (e: Exception) {
                throw IllegalArgumentException("$name inválida")
            }
            if (b.size != 32) throw IllegalArgumentException("$name inválida")
            return b
        }

        private fun cidrs(v: String): List<Cidr> {
            val out = ArrayList<Cidr>()
            for (part in v.split(',')) {
                val t = part.trim()
                if (t.isEmpty()) continue
                val slash = t.indexOf('/')
                val addr = if (slash >= 0) t.substring(0, slash) else t
                val max = if (addr.contains(':')) 128 else 32
                val prefix = if (slash >= 0) t.substring(slash + 1).toIntOrNull() else max
                if (prefix == null || prefix !in 0..max || !isIp(addr)) {
                    throw IllegalArgumentException("Endereço inválido: $t")
                }
                out.add(Cidr(addr, prefix))
            }
            return out
        }

        private fun isIp(s: String): Boolean =
            s.contains(':') || Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(s)
    }
}
