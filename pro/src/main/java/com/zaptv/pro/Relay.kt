package com.zaptv.pro

import org.json.JSONObject
import java.net.URL

/**
 * Talks to Bulent's relay. base and token are derived from the channel URLs
 * (…/live/<id>/…?t=<token>), so the only thing to configure is the playlist URL.
 */
object Relay {
    @Volatile var base: String = ""   // e.g. http://host:8888 (learned from the playlist)
    @Volatile var token: String = ""

    /** Download + parse the playlist, and learn base/token from it. */
    fun loadChannels(m3uUrl: String): List<Channel> {
        val text = Http.get(m3uUrl) ?: return emptyList()
        learnFromM3uUrl(m3uUrl)
        val chans = M3u.parse(text)
        chans.firstOrNull()?.let { learnFromChannelUrl(it.url) }
        return chans
    }

    private fun learnFromM3uUrl(m3uUrl: String) {
        try {
            val u = URL(m3uUrl)
            if (base.isEmpty()) base = originOf(u)
            if (token.isEmpty()) {
                // …/p/<token>.m3u
                val seg = u.path.substringAfterLast('/')
                val t = seg.removeSuffix(".m3u")
                if (t.isNotBlank()) token = t
            }
        } catch (_: Exception) {}
    }

    private fun learnFromChannelUrl(chUrl: String) {
        try {
            val u = URL(chUrl)
            base = originOf(u)
            val q = u.query ?: ""
            for (p in q.split('&')) {
                if (p.startsWith("t=")) { token = p.substring(2); break }
            }
        } catch (_: Exception) {}
    }

    private fun originOf(u: URL): String {
        val port = if (u.port == -1) "" else ":${u.port}"
        return "${u.protocol}://${u.host}$port"
    }

    fun notify(channelId: String) {
        if (base.isEmpty()) return
        val url = "$base/notify?ch=$channelId" + if (token.isNotEmpty()) "&t=$token" else ""
        Thread { Http.ping(url) }.start()
    }

    /** Server-tuned player settings. Falls back to defaults if the endpoint is absent. */
    fun fetchConfig(): RelayConfig {
        if (base.isEmpty()) return RelayConfig()
        val url = "$base/clientconfig" + if (token.isNotEmpty()) "?t=$token" else ""
        val body = Http.get(url, 6000) ?: return RelayConfig()
        return try {
            val j = JSONObject(body)
            RelayConfig(
                bufMinMs = j.optInt("buf_min_ms", 15000),
                bufMaxMs = j.optInt("buf_max_ms", 50000),
                bufPlayMs = j.optInt("buf_play_ms", 2500),
                bufRebufMs = j.optInt("buf_rebuf_ms", 5000),
                liveTargetMs = j.optInt("live_target_ms", 18000),
                liveMaxSpeed = j.optDouble("live_max_speed", 1.04).toFloat(),
                logEveryMs = j.optInt("log_every_ms", 5000),
                telemetry = j.optBoolean("telemetry", true)
            )
        } catch (_: Exception) {
            RelayConfig()
        }
    }
}
