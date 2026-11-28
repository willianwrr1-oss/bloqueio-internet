package com.willian.netbloq.vpn

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.willian.netbloq.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Botão nas configurações rápidas para ligar e desligar o bloqueio. */
class FirewallTile : TileService() {
    private var scope: CoroutineScope? = null
    private var job: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        val s = CoroutineScope(Dispatchers.Main)
        scope = s
        job = s.launch {
            Status.running.collect { refresh(it) }
        }
    }

    override fun onStopListening() {
        job?.cancel()
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (Status.running.value) {
            Firewall.stop(this)
            return
        }
        if (VpnService.prepare(this) == null) {
            Firewall.start(this)
        } else {
            openApp()
        }
    }

    private fun refresh(running: Boolean) {
        val t = qsTile ?: return
        t.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Bloqueio de rede"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (running) "Ligado" else "Desligado"
        t.updateTile()
    }

    private fun openApp() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }
}
