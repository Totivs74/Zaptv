package com.zaptv.pro

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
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
    private var lastW = 0
    private var lastH = 0

    private val h = Handler(Looper.getMainLooper())

    // quick reconnect: no picture soon after tuning -> retry straight away
    private val firstCheckMs = 3000L
    private val nextCheckMs = 5000L
    private val maxQuickRetries = 2
    private var quickRetries = 0
    private val startGuard = Runnable {
        if (player != null && current != null && !firstFrameDone) {
            if (quickRetries < maxQuickRetries) {
                quickRetries++
                Telemetry.event("quick_reconnect", current?.id, mapOf(
                    "try" to quickRetries,
                    "after_ms" to (System.currentTimeMillis() - tZap)))
                reconnectLive("no_picture")
            }
        }
    }

    private fun armStartGuard(delayMs: Long) {
        h.removeCallbacks(startGuard)
        h.postDelayed(startGuard, delayMs)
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
                reconnectLive("error:${error.errorCodeName}")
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
        lastW = 0; lastH = 0
        quickRetries = 0
        armStartGuard(firstCheckMs)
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
        if (quickRetries < maxQuickRetries) armStartGuard(if (quickRetries == 0) firstCheckMs else nextCheckMs)
        else h.removeCallbacks(startGuard)
        lastPos = -1L
        noProgressTicks = 0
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
            val progressed = lastPos < 0 || (pos - lastPos) > 250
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
                    "h" to lastH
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
        }
    }

    fun release() {
        h.removeCallbacks(monitor)
        h.removeCallbacks(startGuard)
        view.player = null
        player?.release()
        player = null
    }
}
