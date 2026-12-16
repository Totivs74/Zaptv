package com.zaptv.pro

import android.app.Application

class App : Application() {
    lateinit var prefs: Prefs
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        AutoStart.sync(this)
    }
}
