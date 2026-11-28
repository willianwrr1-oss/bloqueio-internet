package com.willian.netbloq.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.willian.netbloq.data.NetType
import kotlinx.coroutines.flow.MutableStateFlow

/** Estado de execução do firewall, visível para a interface. */
object Status {
    val running = MutableStateFlow(false)
}

/** Acompanha se o celular está no Wi-Fi ou nos dados móveis (ignorando a própria VPN). */
object NetTracker {
    val type = MutableStateFlow(NetType.NONE)

    private val nets = HashMap<Network, NetworkCapabilities>()
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start(ctx: Context) {
        if (callback != null) return
        val cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                synchronized(nets) { nets[network] = caps }
                recompute()
            }

            override fun onLost(network: Network) {
                synchronized(nets) { nets.remove(network) }
                recompute()
            }
        }
        try {
            cm.registerNetworkCallback(request, cb)
            callback = cb
        } catch (e: Exception) {
            // Sem permissão ou serviço indisponível: o tipo de rede fica "sem rede".
        }
    }

    private fun recompute() {
        var wifi = false
        var mobile = false
        synchronized(nets) {
            for (c in nets.values) {
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ) wifi = true
                else if (c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) mobile = true
            }
        }
        // Sem nenhuma rede, mantém o último valor para não religar a VPN à toa.
        when {
            wifi -> type.value = NetType.WIFI
            mobile -> type.value = NetType.MOBILE
        }
    }

    fun label(t: NetType): String = when (t) {
        NetType.WIFI -> "Wi-Fi"
        NetType.MOBILE -> "Dados móveis"
        NetType.NONE -> "Sem rede"
    }
}
