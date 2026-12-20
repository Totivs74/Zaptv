package com.zaptv.pro

import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/** One programme in the TV guide. Times are in milliseconds (UTC epoch). */
data class Prog(val start: Long, val end: Long, val title: String, val desc: String)

/**
 * TV guide, fetched from the relay's /epg (the server refreshes it twice a day and
 * only lists channels whose guide was checked by hand). Refreshed here every hour.
 * Channels without a guide simply return nothing, and the screens show the channel
 * name only.
 */
object Epg {
    @Volatile private var data: Map<String, List<Prog>> = emptyMap()
    @Volatile var loadedAt = 0L
        private set
    private var started = false
    private val h = Handler(Looper.getMainLooper())
    private const val REFRESH_MS = 60 * 60 * 1000L

    fun start() {
        if (started) return
        started = true
        refresh()
    }

    private fun refresh() {
        Thread {
            load()
            h.postDelayed({ refresh() }, REFRESH_MS)
        }.start()
    }

    private fun load() {
        val base = Relay.base
        if (base.isEmpty()) return
        val body = Http.get(base + "/epg?t=" + Relay.token, 15000) ?: return
        try {
            val chans = JSONObject(body).optJSONObject("channels") ?: return
            val m = HashMap<String, List<Prog>>()
            val keys = chans.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val arr = chans.optJSONArray(id) ?: continue
                val list = ArrayList<Prog>(arr.length())
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONArray(i) ?: continue
                    list.add(Prog(p.optLong(0) * 1000L, p.optLong(1) * 1000L, p.optString(2), p.optString(3)))
                }
                m[id] = list
            }
            data = m
            loadedAt = System.currentTimeMillis()
        } catch (_: Exception) {
        }
    }

    fun has(id: String): Boolean = data[id]?.isNotEmpty() == true

    fun now(id: String, t: Long = System.currentTimeMillis()): Prog? =
        data[id]?.firstOrNull { it.start <= t && t < it.end }

    fun next(id: String, t: Long = System.currentTimeMillis()): Prog? {
        val after = now(id, t)?.end ?: t
        return data[id]?.firstOrNull { it.start >= after }
    }

    /** What is on now and later (for the guide list). */
    fun upcoming(id: String, t: Long = System.currentTimeMillis()): List<Prog> =
        data[id]?.filter { it.end > t } ?: emptyList()

    /** 0..1 how far the current programme has got. */
    fun progress(p: Prog, t: Long = System.currentTimeMillis()): Float =
        if (p.end > p.start) ((t - p.start).toFloat() / (p.end - p.start)).coerceIn(0f, 1f) else 0f

    fun hm(ms: Long): String {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
    }

    /** "Today", "Tomorrow" or a short day name, for the guide list. */
    fun day(ms: Long): String {
        val c = java.util.Calendar.getInstance()
        val today = c.get(java.util.Calendar.DAY_OF_YEAR)
        c.timeInMillis = ms
        val d = c.get(java.util.Calendar.DAY_OF_YEAR)
        return when (d - today) {
            0 -> "Today"
            1, -364, -365 -> "Tomorrow"
            else -> java.text.SimpleDateFormat("EEE", java.util.Locale.ENGLISH).format(java.util.Date(ms))
        }
    }
}
