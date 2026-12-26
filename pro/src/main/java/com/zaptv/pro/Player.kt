package com.zaptv.pro

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

/**
 * Relay-native live player. One ExoPlayer, reused across zaps. No preload
 * manager and no cache — those were what replayed stale segments and looped.
 * Every zap sets a fresh live media item; errors and stalls reconnect to the
 * live edge instead of replaying. All behaviour is reported to Telemetry.
 */
@UnstableApi
class RelayPlayer(private val ctx: Context, private val view: PlayerView, private var cfg: RelayConfig) {

    private var player: ExoPlayer? = null
    private var current: Channel? = null

    // zap timing
    private var tZap = 0L
    private var firstFrameDone = false

    // stall / loop detection
    private var lastPos = -1L
    private var noProgressTicks = 0
    // "Is it really playing?" is judged by picture frames shown and by the stream's
    // real clock, NOT by the position number: on a live channel that number counts
    // from the start of the relay's sliding window and can stay put (or even go
    // down) while playback is perfectly fine, which caused false "stall" reconnects.
    private var lastFrames = -1L
    private var lastAbs = Long.MIN_VALUE
    private val tlWindow = Timeline.Window()
    private var lastW = 0
    private var lastH = 0

    private val h = Handler(Looper.getMainLooper())

    // Quick reconnect, only when a load is really stuck. After tuning (or a
    // reconnect) we watch how much video has been buffered:
    //  - nothing at all after 3 s           -> stuck, reconnect
    //  - it was arriving but stopped 3 s     -> stuck, reconnect
    //  - still not playing after 8 s         -> too slow, reconnect
    // While data keeps arriving we leave it alone: a heavy 1080p channel over a
    // long distance can need 3-6 s, and restarting it only made it slower.
    // At most maxQuickRetries per channel change, so it can never loop.
    private val firstCheckMs = 3000L
    private val checkEveryMs = 500L
    private val stalledMs = 3000L
    private val giveUpMs = 8000L
    private val maxQuickRetries = 2
    private var quickRetries = 0
    private var tLoad = 0L
    private var lastBuf = 0L
    private var lastProgressAt = 0L
    private val startGuard = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (current == null || firstFrameDone) return
            if (quickRetries >= maxQuickRetries) return
            val now = System.currentTimeMillis()
            val elapsed = now - tLoad
            val buf = p.totalBufferedDuration
            if (buf > lastBuf) { lastBuf = buf; lastProgressAt = now }
            val reason = when {
                buf <= 0L -> "nothing_arrived"
                now - lastProgressAt >= stalledMs -> "stopped_arriving"
                elapsed >= giveUpMs -> "too_slow"
                else -> null
            }
            if (reason == null) {
                h.postDelayed(this, checkEveryMs)     // data is flowing: keep waiting
                return
            }
            quickRetries++
            Telemetry.event("quick_reconnect", current?.id, mapOf(
                "try" to quickRetries,
                "reason" to reason,
                "buf_ms" to buf,
                "after_ms" to (now - tZap)))
            reconnectLive("no_picture")
        }
    }

    /** A new load just began (zap or reconnect): start watching it. */
    private fun watchLoad() {
        h.removeCallbacks(startGuard)
        val now = System.currentTimeMillis()
        tLoad = now; lastBuf = 0L; lastProgressAt = now
        h.postDelayed(startGuard, firstCheckMs)
    }

    // Errors: retry at once, then back off (1, 2, 4, 8 s) instead of retrying many
    // times a second. Give up after 6 failures with no picture in between (2 for
    // errors that can never fix themselves, e.g. a picture format this TV's decoder
    // can't play) and tell the viewer, so the app never looks frozen in a loop.
    // Any zap starts fresh; a picture appearing resets the count.
    var onGiveUp: ((String) -> Unit)? = null
    private val maxErrorTries = 6
    private val maxUnfixableTries = 2
    private val unfixable = setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
    )
    private var errorCount = 0
    private var pendingWhy = ""
    private val errorRetry = Runnable { reconnectLive(pendingWhy) }

    private fun handleError(error: PlaybackException) {
        errorCount++
        h.removeCallbacks(errorRetry)
        val cantFix = error.errorCode in unfixable
        val limit = if (cantFix) maxUnfixableTries else maxErrorTries
        if (errorCount >= limit) { giveUp(error, cantFix); return }
        val why = "error:${error.errorCodeName}"
        if (errorCount == 1) {
            reconnectLive(why)
        } else {
            h.removeCallbacks(startGuard)            // the timed retry below owns this load
            pendingWhy = why
            val delay = minOf(1000L shl (errorCount - 2), 8000L)
            Telemetry.event("retry_wait", current?.id, mapOf("try" to errorCount, "wait_ms" to delay))
            h.postDelayed(errorRetry, delay)
        }
    }

    private fun giveUp(error: PlaybackException, cantFix: Boolean) {
        h.removeCallbacks(startGuard)
        h.removeCallbacks(errorRetry)
        player?.stop()
        val ch = current
        Telemetry.event("give_up", ch?.id, mapOf("code" to error.errorCodeName, "tries" to errorCount))
        val name = ch?.name ?: "This channel"
        onGiveUp?.invoke(
            if (cantFix) "This TV can't play $name's picture format. Please choose another channel."
            else "Can't play $name right now. Try another channel, or come back to it later."
        )
    }

    private val monitor = object : Runnable {
        override fun run() {
            tick()
            h.postDelayed(this, cfg.logEveryMs.toLong())
        }
    }

    fun updateConfig(c: RelayConfig) { cfg = c }

    /** Picture size: 0 = Fit, 1 = Fill, 2 = Zoom. */
    fun setResize(mode: Int) {
        view.resizeMode = when (mode) {
            1 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
            2 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    }

    fun currentChannel(): Channel? = current

    fun init() {
        if (player != null) return
        // Media-side user agent carries "Android" so the relay serves the full
        // near-live window to this client.
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("ZapTVPro/1.0 (Linux; Android TV)")
            .setConnectTimeoutMs(8000)
            .setReadTimeoutMs(8000)
            .setAllowCrossProtocolRedirects(true)

        val mediaFactory = DefaultMediaSourceFactory(ctx)
            .setDataSourceFactory(httpFactory)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(cfg.bufMinMs, cfg.bufMaxMs, cfg.bufPlayMs, cfg.bufRebufMs)
            .build()

        val renderers = DefaultRenderersFactory(ctx)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        val p = ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(mediaFactory)
            .setLoadControl(loadControl)
            .setRenderersFactory(renderers)
            .build()

        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> {
                        if (!firstFrameDone) {
                            firstFrameDone = true
                            errorCount = 0
                            h.removeCallbacks(startGuard)
                            Telemetry.event("ready", current?.id, mapOf("zap_ms" to (System.currentTimeMillis() - tZap)))
                        }
                    }
                    Player.STATE_BUFFERING -> Telemetry.event("buffering", current?.id)
                    Player.STATE_ENDED -> {
                        Telemetry.event("ended", current?.id)
                        reconnectLive("ended")
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Telemetry.event("error", current?.id, mapOf("code" to error.errorCodeName, "msg" to (error.message ?: "")))
                handleError(error)
            }

            override fun onPositionDiscontinuity(
                oldPos: Player.PositionInfo,
                newPos: Player.PositionInfo,
                reason: Int
            ) {
                // A channel change removes the old item and reports its last position
                // as "old" — that is NOT a loop. Only an unexpected INTERNAL backwards
                // jump inside the same stream counts as a real loop.
                if (reason == Player.DISCONTINUITY_REASON_INTERNAL &&
                    oldPos.mediaItemIndex == newPos.mediaItemIndex
                ) {
                    val back = oldPos.positionMs - newPos.positionMs
                    if (back > 3000) {
                        Telemetry.event("loop", current?.id, mapOf("back_ms" to back, "reason" to reason))
                        reconnectLive("loop")
                    }
                }
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width != lastW || size.height != lastH) {
                    lastW = size.width; lastH = size.height
                    Telemetry.event("video", current?.id, mapOf("w" to size.width, "h" to size.height))
                }
            }
        })

        p.playWhenReady = true
        view.player = p
        view.setUseController(false)
        player = p
        h.postDelayed(monitor, cfg.logEveryMs.toLong())
    }

    fun play(ch: Channel) {
        val p = player ?: return
        current = ch
        tZap = System.currentTimeMillis()
        firstFrameDone = false
        lastPos = -1L
        noProgressTicks = 0
        lastFrames = -1L
        lastAbs = Long.MIN_VALUE
        lastW = 0; lastH = 0
        quickRetries = 0
        errorCount = 0
        h.removeCallbacks(errorRetry)
        watchLoad()
        Telemetry.event("zap", ch.id, mapOf("name" to ch.name))
        Relay.notify(ch.id)

        val item = MediaItem.Builder()
            .setUri(ch.url)
            .setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(cfg.liveTargetMs.toLong())
                    .setMaxPlaybackSpeed(cfg.liveMaxSpeed)
                    .build()
            )
            .build()
        p.setMediaItem(item)
        p.prepare()
        p.play()
    }

    /** Rebuild from the live playlist instead of replaying buffered/stale media. */
    private fun reconnectLive(why: String) {
        val p = player ?: return
        val ch = current ?: return
        Telemetry.event("reconnect", ch.id, mapOf("why" to why))
        p.stop()
        val wasPlaying = firstFrameDone
        firstFrameDone = false
        // after a quick retry, check again a bit later; a mid-play reconnect
        // gets one fresh quick-retry budget
        if (wasPlaying) quickRetries = 0
        if (quickRetries < maxQuickRetries) watchLoad()
        else h.removeCallbacks(startGuard)
        lastPos = -1L
        noProgressTicks = 0
        lastFrames = -1L
        lastAbs = Long.MIN_VALUE
        val item = MediaItem.Builder()
            .setUri(ch.url)
            .setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(cfg.liveTargetMs.toLong())
                    .setMaxPlaybackSpeed(cfg.liveMaxSpeed)
                    .build()
            )
            .build()
        p.setMediaItem(item)
        p.prepare()
        p.play()
    }

    private fun tick() {
        val p = player ?: return
        if (p.playbackState == Player.STATE_READY && p.playWhenReady) {
            val pos = p.currentPosition
            val frames = p.videoDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount.toLong() } ?: -1L
            var abs = pos
            val tl = p.currentTimeline
            if (!tl.isEmpty && p.currentMediaItemIndex < tl.windowCount) {
                tl.getWindow(p.currentMediaItemIndex, tlWindow)
                if (tlWindow.windowStartTimeMs != C.TIME_UNSET) abs = tlWindow.windowStartTimeMs + pos
            }
            val firstLook = lastFrames < 0 && lastAbs == Long.MIN_VALUE
            val framesMoved = frames >= 0 && lastFrames >= 0 && frames != lastFrames   // up, or reset by a new decoder
            val clockMoved = lastAbs != Long.MIN_VALUE && abs - lastAbs > 250
            val progressed = firstLook || framesMoved || clockMoved
            lastFrames = frames
            lastAbs = abs
            if (progressed) {
                noProgressTicks = 0
            } else {
                noProgressTicks++
            }
            lastPos = pos

            val liveOff = p.currentLiveOffset
            Telemetry.event(
                "pos", current?.id,
                mapOf(
                    "pos" to pos,
                    "buf_ahead" to (p.totalBufferedDuration),
                    "live_off" to (if (liveOff == C.TIME_UNSET) -1 else liveOff),
                    "h" to lastH,
                    "fr" to frames
                )
            )

            // stalled while it believes it is playing → reconnect to live
            if (noProgressTicks.toLong() * cfg.logEveryMs >= 8000) {
                Telemetry.event("stall", current?.id, mapOf("for_ms" to noProgressTicks.toLong() * cfg.logEveryMs))
                noProgressTicks = 0
                reconnectLive("stall")
            }
        } else {
            lastPos = -1L
            lastFrames = -1L
            lastAbs = Long.MIN_VALUE
        }
    }

    /** Stop live playback while a recording plays (play(ch) starts it again). */
    fun pauseLive() {
        h.removeCallbacks(startGuard)
        h.removeCallbacks(errorRetry)
        player?.stop()
    }

    fun release() {
        h.removeCallbacks(monitor)
        h.removeCallbacks(startGuard)
        h.removeCallbacks(errorRetry)
        view.player = null
        player?.release()
        player = null
    }
}
