package com.zaptv.pro

import android.content.Context

/** Tiny settings store. Defaults target Bulent's relay. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("zaptvpro", Context.MODE_PRIVATE)

    // Blank by default on purpose: the playlist URL carries a private token, so it
    // is never baked into the (public) app. It is entered once in Settings.
    var m3uUrl: String
        get() = sp.getString("m3u", "") ?: ""
        set(v) = sp.edit().putString("m3u", v.trim()).apply()

    /** Label this device carries in the telemetry the relay stores. */
    var device: String
        get() = sp.getString("device", "thomson") ?: "thomson"
        set(v) = sp.edit().putString("device", v.trim()).apply()

    var lastChannelId: String
        get() = sp.getString("last", "") ?: ""
        set(v) = sp.edit().putString("last", v).apply()
}
