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

    /** Picture size: 0 = Fit, 1 = Fill, 2 = Zoom. */
    var resizeMode: Int
        get() = sp.getInt("resize", 0)
        set(v) = sp.edit().putInt("resize", v).apply()

    // Favourites and hidden channels, stored per device as sets of channel ids.
    private fun idSet(key: String): MutableSet<String> =
        HashSet(sp.getStringSet(key, emptySet()) ?: emptySet())

    fun isFav(id: String) = idSet("favs").contains(id)
    fun toggleFav(id: String) {
        val s = idSet("favs"); if (!s.remove(id)) s.add(id)
        sp.edit().putStringSet("favs", s).apply()
    }

    fun isHidden(id: String) = idSet("hidden").contains(id)
    fun toggleHidden(id: String) {
        val s = idSet("hidden"); if (!s.remove(id)) s.add(id)
        sp.edit().putStringSet("hidden", s).apply()
    }
    fun hiddenIds(): Set<String> = idSet("hidden")
    fun favIds(): Set<String> = idSet("favs")
    fun clearFavs() = sp.edit().remove("favs").apply()
    fun clearHidden() = sp.edit().remove("hidden").apply()

    // ---- recently watched (newest first) and the channel before the current one ----
    val recent: List<String>
        get() = (sp.getString("recent", "") ?: "").split('\n').filter { it.isNotEmpty() }

    fun addRecent(id: String) {
        val l = listOf(id) + recent.filter { it != id }
        sp.edit().putString("recent", l.take(20).joinToString("\n")).apply()
    }
    fun clearRecent() = sp.edit().remove("recent").apply()

    var prevChannelId: String
        get() = sp.getString("prev", "") ?: ""
        set(v) = sp.edit().putString("prev", v).apply()

    // ---- startup ----
    var autoBoot: Boolean
        get() = sp.getBoolean("auto_boot", false)
        set(v) = sp.edit().putBoolean("auto_boot", v).apply()
    var autoWake: Boolean
        get() = sp.getBoolean("auto_wake", false)
        set(v) = sp.edit().putBoolean("auto_wake", v).apply()
    /** true = open on the last channel, false = open on the channel grid. */
    var openWithLast: Boolean
        get() = sp.getBoolean("open_last", true)
        set(v) = sp.edit().putBoolean("open_last", v).apply()

    // ---- voice ----
    var voiceEnabled: Boolean
        get() = sp.getBoolean("voice", true)
        set(v) = sp.edit().putBoolean("voice", v).apply()

    // ---- display ----
    /** Seconds the channel banner stays after a switch. 0 = off. */
    var bannerSec: Int
        get() = sp.getInt("banner_sec", 4)
        set(v) = sp.edit().putInt("banner_sec", v).apply()
    var showClock: Boolean
        get() = sp.getBoolean("clock", true)
        set(v) = sp.edit().putBoolean("clock", v).apply()
    /** Channel grid columns: 5 (bigger logos) or 6. */
    var gridCols: Int
        get() = sp.getInt("grid_cols", 5)
        set(v) = sp.edit().putInt("grid_cols", v).apply()

    // ---- remote keys ----
    // ---- recordings: where you stopped, and which ones you have opened ----
    fun resumeMs(id: String): Long = sp.getLong("resume_" + id, 0L)
    fun setResume(id: String, ms: Long) { sp.edit().putLong("resume_" + id, ms).apply() }
    fun clearResume(id: String) { sp.edit().remove("resume_" + id).apply() }
    fun isWatched(id: String) = idSet("watched").contains(id)
    fun markWatched(id: String) {
        val s = idSet("watched"); s.add(id); sp.edit().putStringSet("watched", s).apply()
    }

    fun keyFor(a: Action): Int = sp.getInt("key_" + a.name, a.defaultKey)
    fun setKeyFor(a: Action, code: Int) {
        val e = sp.edit()
        // one key does one thing: free it from any other action first
        for (o in Action.values()) if (o != a && keyFor(o) == code && code != KeyMap.NONE) e.putInt("key_" + o.name, KeyMap.NONE)
        e.putInt("key_" + a.name, code).apply()
    }
    fun resetKeys() {
        val e = sp.edit()
        for (a in Action.values()) e.remove("key_" + a.name)
        e.apply()
    }
}
