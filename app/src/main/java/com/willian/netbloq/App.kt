package com.willian.netbloq

import android.app.Application
import com.willian.netbloq.data.Prefs
import com.willian.netbloq.update.Updater
import com.willian.netbloq.vpn.NetTracker

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        NetTracker.start(this)
        Updater.restore(this)
    }
}
