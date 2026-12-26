package com.zaptv.pro

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.URLEncoder

/** One recording (finished, running or planned). Times in ms. */
data class RecItem(
    val id: String, val ch: String, val title: String, val desc: String,
    val start: Long, val end: Long, val status: String, val seriesId: String?,
    val size: Long, val durSec: Double, val gaps: Int, val keep: Boolean,
    val hasThumb: Boolean, val note: String
) {
    val finished get() = status == "done" || status == "incomplete"
    val recording get() = status == "recording"
    val scheduled get() = status == "scheduled"
    val failed get() = status == "failed"
}

/** "Record every episode" rule. */
data class SeriesRule(val id: String, val ch: String, val title: String, val count: Int, val upcoming: Int)

/**
 * Recordings, kept by the relay (both TVs see the same library). This keeps a fresh
 * copy of the list (every 30 s, and right after any change) and sends the actions.
 */
object Rec {
    @Volatile var items: List<RecItem> = emptyList(); private set
    @Volatile var series: List<SeriesRule> = emptyList(); private set
    @Volatile var diskUsed = 0L; private set
    @Volatile var diskTotal = 0L; private set
    @Volatile var hoursLeft = 0.0; private set
    @Volatile var available = false; private set

    /** Called on the main thread whenever the list changes. */
    val listeners = mutableListOf<() -> Unit>()

    private val h = Handler(Looper.getMainLooper())
    private var started = false
    private const val REFRESH_MS = 30_000L

    fun start() {
        if (started) return
        started = true
        loop()
    }

    private fun loop() {
        refresh()
        h.postDelayed({ loop() }, REFRESH_MS)
    }

    fun refresh(after: (() -> Unit)? = null) {
        Thread {
            load()
            h.post { fireChanged(); after?.invoke() }
        }.start()
    }

    private fun fireChanged() { for (l in listeners.toList()) try { l() } catch (_: Exception) {} }

    private fun load() {
        val base = Relay.base
        if (base.isEmpty()) return
        val body = Http.get("$base/rec/list?t=${Relay.token}", 10000) ?: return
        try {
            val o = JSONObject(body)
            val arr = o.optJSONArray("recs")
            val list = ArrayList<RecItem>()
            if (arr != null) for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                list.add(RecItem(
                    r.optString("id"), r.optString("ch"), r.optString("title"), r.optString("desc"),
                    r.optLong("start") * 1000L, r.optLong("end") * 1000L, r.optString("status"),
                    if (r.isNull("series_id")) null else r.optString("series_id"),
                    r.optLong("size"), r.optDouble("dur", 0.0), r.optInt("gaps"), r.optBoolean("keep"),
                    r.optBoolean("has_thumb"), r.optString("note")
                ))
            }
            val sarr = o.optJSONArray("series")
            val sl = ArrayList<SeriesRule>()
            if (sarr != null) for (i in 0 until sarr.length()) {
                val s = sarr.optJSONObject(i) ?: continue
                sl.add(SeriesRule(s.optString("id"), s.optString("ch"), s.optString("title"), s.optInt("count"), s.optInt("upcoming")))
            }
            val d = o.optJSONObject("disk")
            items = list
            series = sl
            diskUsed = d?.optLong("used") ?: 0L
            diskTotal = d?.optLong("total") ?: 0L
            hoursLeft = d?.optDouble("hours_left", 0.0) ?: 0.0
            available = true
        } catch (_: Exception) {
        }
    }

    // ---- questions the screens ask ----
    fun activeFor(ch: String): RecItem? = items.firstOrNull { it.ch == ch && it.recording }
    fun recordingChannels(): Set<String> = items.filter { it.recording }.map { it.ch }.toSet()
    fun plannedAt(ch: String, startMs: Long): RecItem? =
        items.firstOrNull { it.ch == ch && (it.scheduled || it.recording) && Math.abs(it.start - startMs) < 180_000L }
    fun seriesFor(ch: String, title: String): SeriesRule? {
        val k = key(title)
        return series.firstOrNull { it.ch == ch && key(it.title) == k }
    }
    private fun key(t: String) = t.lowercase().replace(Regex("\\(.*?\\)"), " ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    fun playUrl(id: String) = "${Relay.base}/rec/$id/index.m3u8?t=${Relay.token}"
    fun thumbUrl(id: String) = "${Relay.base}/rec/$id/thumb.jpg?t=${Relay.token}"

    // ---- actions (done(ok, error) runs on the main thread, after the list is fresh) ----
    private fun call(path: String, params: Map<String, String>, done: (Boolean, String?) -> Unit) {
        Thread {
            val q = StringBuilder("${Relay.base}$path?t=${Relay.token}")
            for ((k, v) in params) q.append('&').append(k).append('=').append(URLEncoder.encode(v, "UTF-8"))
            val body = Http.get(q.toString(), 12000)
            var ok = false
            var err: String? = "No answer from the server"
            if (body != null) try {
                val o = JSONObject(body)
                ok = o.optBoolean("ok")
                err = if (o.isNull("error")) null else o.optString("error")
            } catch (_: Exception) {}
            load()
            h.post { fireChanged(); done(ok, err) }
        }.start()
    }

    fun add(ch: String, startMs: Long, endMs: Long, title: String, desc: String, series: Boolean, instant: Boolean,
            done: (Boolean, String?) -> Unit) =
        call("/rec/add", mapOf("ch" to ch, "start" to (startMs / 1000).toString(), "end" to (endMs / 1000).toString(),
            "title" to title, "desc" to desc, "series" to if (series) "1" else "0", "instant" to if (instant) "1" else "0"), done)

    fun stop(id: String, done: (Boolean, String?) -> Unit) = call("/rec/stop", mapOf("id" to id), done)
    fun cancel(id: String, done: (Boolean, String?) -> Unit) = call("/rec/cancel", mapOf("id" to id), done)
    fun delete(id: String, done: (Boolean, String?) -> Unit) = call("/rec/delete", mapOf("id" to id), done)
    fun keep(id: String, on: Boolean, done: (Boolean, String?) -> Unit) = call("/rec/keep", mapOf("id" to id, "on" to if (on) "1" else "0"), done)
    fun addSeries(ch: String, title: String, done: (Boolean, String?) -> Unit) = call("/rec/series/add", mapOf("ch" to ch, "title" to title), done)
    fun delSeries(id: String, purge: Boolean, done: (Boolean, String?) -> Unit) = call("/rec/series/del", mapOf("id" to id, "purge" to if (purge) "1" else "0"), done)

    // ---- formatting ----
    fun size(b: Long): String = if (b >= 1_000_000_000L) "%.1f GB".format(b / 1e9) else "%d MB".format(b / 1_000_000L)
    fun dur(sec: Double): String {
        val s = sec.toLong(); val hh = s / 3600; val mm = (s % 3600) / 60; val ss = s % 60
        return if (hh > 0) "%d:%02d:%02d".format(hh, mm, ss) else "%d:%02d".format(mm, ss)
    }
    fun mins(sec: Double): String { val m = (sec / 60).toLong(); return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" }
    fun whenText(start: Long, end: Long): String = "${Epg.day(start)} ${Epg.hm(start)}–${Epg.hm(end)}"
}
