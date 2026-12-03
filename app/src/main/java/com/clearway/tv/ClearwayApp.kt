package com.clearway.tv

import android.app.Application

class ClearwayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        UserConfig.init(this)
        Prefs.init(this)
        Stats.init(this)
        Standby.load()
        InputMonitor.start(this)
        Thread {
            GridFonts.warm(this)
            HlSprites.prewarm(resources.displayMetrics.density)
        }.start()
    }
}
