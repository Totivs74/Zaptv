package com.zaptv.pro

/** One channel from the playlist. [id] is the relay channel id (from /live/<id>/) when present. */
data class Channel(
    val id: String,
    val name: String,
    val url: String,
    val group: String = "",
    val logo: String = "",
    val number: Int = 0
)

/** Settings the relay hands the client, so the player can be tuned from the server. */
data class RelayConfig(
    val bufMinMs: Int = 15000,
    val bufMaxMs: Int = 50000,
    val bufPlayMs: Int = 2500,
    val bufRebufMs: Int = 5000,
    // How far behind the live edge to sit. Bigger = safer against relay jitter
    // (the Android starvation/loop problem), at the cost of latency.
    val liveTargetMs: Int = 18000,
    val liveMaxSpeed: Float = 1.04f,
    val logEveryMs: Int = 5000,
    val telemetry: Boolean = true
)
