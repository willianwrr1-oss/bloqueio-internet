package com.willian.netbloq.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.willian.netbloq.data.Prefs

/** Religa o bloqueio depois de reiniciar o celular ou atualizar o app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            Prefs.init(context)
            if (!Prefs.startOnBoot.value || !Prefs.wanted.value) return
            // Só liga se o Android já tiver a permissão de VPN concedida (sem tela de confirmação).
            if (VpnService.prepare(context) != null) return
            Firewall.start(context)
        } catch (e: Exception) {
        }
    }
}
