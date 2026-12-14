package com.zaptv.pro

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Collects player events and flushes them to the relay in small batches, on a
 * background thread. The relay stores them per device so they can be read back
 * server-side to see exactly what the player did.
 */
object Telemetry {
    private val q = ConcurrentLinkedQueue<JSONObject>()
    @Volatile private var running = false
    @Volatile private var device = "thomson"
    @Volatile private var everyMs = 5000
    @Volatile private var enabled = true
    private var worker: Thread? = null
    private val t0 = System.currentTimeMillis()

    fun start(device: String, everyMs: Int, enabled: Boolean) {
        this.device = device
        this.everyMs = if (everyMs < 1000) 1000 else everyMs
        this.enabled = enabled
        if (running) return
        running = true
        worker = Thread {
            while (running) {
                try { Thread.sleep(this.everyMs.toLong()) } catch (_: InterruptedException) {}
                flush()
            }
            flush()
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        worker?.interrupt()
        flush()
    }

    /** Record one event. [data] values should be String/Number/Boolean. */
    fun event(ev: String, ch: String? = null, data: Map<String, Any?> = emptyMap()) {
        if (!enabled) return
        val o = JSONObject()
        o.put("ev", ev)
        o.put("ms", System.currentTimeMillis() - t0)
        if (ch != null) o.put("ch", ch)
        for ((k, v) in data) o.put(k, v)
        q.add(o)
        if (q.size > 400) q.poll() // never grow unbounded if the server is unreachable
    }

    private fun flush() {
        if (!enabled || q.isEmpty() || Relay.base.isEmpty()) return
        val arr = JSONArray()
        var n = 0
        while (n < 60) {
            val o = q.poll() ?: break
            arr.put(o); n++
        }
        if (arr.length() == 0) return
        val url = "${Relay.base}/clientlog?dev=$device" + if (Relay.token.isNotEmpty()) "&t=${Relay.token}" else ""
        val ok = Http.postJson(url, arr.toString())
        if (!ok) {
            // put them back so the next flush retries, but cap the backlog
            for (i in 0 until arr.length()) {
                if (q.size < 300) q.add(arr.getJSONObject(i))
            }
        }
    }
}
