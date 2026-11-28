package com.willian.netbloq.vpn

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.willian.netbloq.data.Prefs

/** Pontos de entrada para ligar e desligar o bloqueio. */
object Firewall {
    fun start(ctx: Context) {
        val i = Intent(ctx, FirewallService::class.java).setAction(FirewallService.ACTION_START)
        try {
            ContextCompat.startForegroundService(ctx, i)
        } catch (e: Exception) {
            Prefs.setWanted(false)
        }
    }

    fun stop(ctx: Context) {
        val i = Intent(ctx, FirewallService::class.java).setAction(FirewallService.ACTION_STOP)
        try {
            ctx.startService(i)
        } catch (e: Exception) {
            Prefs.setWanted(false)
            Status.running.value = false
        }
    }
}
