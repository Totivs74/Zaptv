package com.zaptv.pro

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

/**
 * Plays one recording. OK = pause/play, Left/Right = 30 s back/forward (hold: 2 min),
 * Down = quick menu, Up = show the bar, Back = back to the list (remembers where you
 * stopped). A recording still in progress can be watched from the start.
 */
class PlaybackActivity : Activity() {
    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_WHEN = "when"
        const val EXTRA_START_MS = "start_ms"
        const val EXTRA_DUR = "dur"
        /** Set when the viewer chose "Live TV": the main screen then closes Recordings. */
        @Volatile var goLive = false
    }

    private lateinit var prefs: Prefs
    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private lateinit var choice: ChoiceBox
    private lateinit var top: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var progress: LinearLayout
    private lateinit var tNow: TextView
    private lateinit var tAll: TextView
    private lateinit var playBtn: TextView
    private lateinit var status: TextView
    private val h = Handler(Looper.getMainLooper())
    private var id = ""
    private var title = ""
    private var chName = ""
    private var whenText = ""
    private var durGuess = 0.0
    private var ended = false

    private val hideBar = Runnable { if (player?.isPlaying == true && !choice.isOpen) { bar.visibility = View.GONE; top.visibility = View.GONE } }
    private val tick = object : Runnable {
        override fun run() { updateBar(); h.postDelayed(this, 500) }
    }
    private val hideStatus = Runnable { status.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = Prefs(this)
        id = intent.getStringExtra(EXTRA_ID) ?: ""
        title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        chName = intent.getStringExtra(EXTRA_CHANNEL) ?: ""
        whenText = intent.getStringExtra(EXTRA_WHEN) ?: ""
        durGuess = intent.getDoubleExtra(EXTRA_DUR, 0.0)
        val startMs = intent.getLongExtra(EXTRA_START_MS, 0L)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        view = PlayerView(this)
        view.useController = false
        root.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))

        top = vbox()
        top.background = rounded(0x99030725.toInt(), dp(12).toFloat())
        top.setPadding(dp(16), dp(12), dp(16), dp(12))
        top.addView(label("RECORDING  ·  ${chName.uppercase()}", 13f, Col.CORAL, true), lp(WRAP, WRAP))
        top.addView(label(title, 20f, Col.TEXT, true), lp(WRAP, WRAP).apply { topMargin = dp(3) })
        top.addView(label("Recorded $whenText", 13f, Col.TEXT), lp(WRAP, WRAP).apply { topMargin = dp(3) })
        root.addView(top, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(dp(32), dp(28), 0, 0) })

        bar = vbox()
        bar.background = rounded(Col.CARD, dp(18).toFloat(), dp(1), Col.LINE)
        bar.setPadding(dp(22), dp(16), dp(22), dp(14))
        val row1 = hbox()
        tNow = label("0:00", 15f, Col.TEXT, true)
        tAll = label("", 15f, Col.MUTED)
        progress = progressBar(0f, Col.ACCENT)
        row1.addView(tNow, lp(dp(80), WRAP))
        row1.addView(progress, lp(0, dp(8), 1f))
        tAll.gravity = Gravity.END
        row1.addView(tAll, lp(dp(80), WRAP))
        bar.addView(row1, lp(MATCH, WRAP))
        val row2 = hbox()
        row2.gravity = Gravity.CENTER
        row2.addView(chip("◀◀  30 s"), lp(WRAP, WRAP))
        playBtn = chip("❚❚  Pause", true)
        row2.addView(playBtn, lp(WRAP, WRAP).apply { leftMargin = dp(14); rightMargin = dp(14) })
        row2.addView(chip("30 s  ▶▶"), lp(WRAP, WRAP))
        bar.addView(row2, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        val hint = label("OK pause / play  ·  Left / Right 30 s (hold: 2 min)  ·  Down: quick menu  ·  Back: to the list", 14f, Col.TEXT)
        hint.gravity = Gravity.CENTER
        bar.addView(hint, lp(MATCH, WRAP).apply { topMargin = dp(10) })
        root.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(32), 0, dp(32), dp(32)) })

        status = label("", 15f, Col.TEXT)
        status.background = rounded(Col.CARD, dp(12).toFloat(), dp(1), Col.LINE)
        status.setPadding(dp(16), dp(10), dp(16), dp(10))
        status.visibility = View.GONE
        root.addView(status, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(28), dp(32), 0) })

        choice = ChoiceBox(this)
        root.addView(choice, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)

        prefs.markWatched(id)
        startPlayer(startMs)
    }

    private fun chip(text: String, on: Boolean = false): TextView {
        val t = label(text, 15f, Col.TEXT, true)
        t.setPadding(dp(18), dp(10), dp(18), dp(10))
        t.background = if (on) rounded(0x2619E3FF, dp(22).toFloat(), dp(2), Col.ACCENT) else rounded(Col.SURF2, dp(22).toFloat())
        return t
    }

    private fun startPlayer(startMs: Long) {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("ZapTVPro/1.0 (Linux; Android TV)")
            .setConnectTimeoutMs(10000).setReadTimeoutMs(10000)
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(http))
            .setRenderersFactory(DefaultRenderersFactory(this)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                .setEnableDecoderFallback(true))
            .build()
        player = p
        view.player = p
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && !ended) { ended = true; showBar(); askAtEnd() }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playBtn.text = if (isPlaying) "❚❚  Pause" else "▶  Play"
                showBar()
            }
            override fun onPlayerError(error: PlaybackException) {
                flash("Playback problem (${error.errorCodeName}), trying again…")
                h.postDelayed({ val pos = p.currentPosition; p.prepare(); p.seekTo(pos); p.play() }, 2000)
            }
        })
        val item = MediaItem.Builder().setUri(Rec.playUrl(id)).setMimeType(MimeTypes.APPLICATION_M3U8).build()
        p.setMediaItem(item, startMs)
        p.prepare()
        p.playWhenReady = true
        h.post(tick)
        showBar()
    }

    private fun durationMs(): Long {
        val d = player?.duration ?: C.TIME_UNSET
        return if (d != C.TIME_UNSET && d > 0) d else (durGuess * 1000).toLong()
    }

    private fun updateBar() {
        val p = player ?: return
        val pos = p.currentPosition.coerceAtLeast(0)
        val dur = durationMs()
        tNow.text = Rec.dur(pos / 1000.0)
        tAll.text = if (dur > 0) Rec.dur(dur / 1000.0) else ""
        setProgress(progress, if (dur > 0) pos.toFloat() / dur else 0f)
    }

    private fun showBar() {
        bar.visibility = View.VISIBLE; top.visibility = View.VISIBLE
        updateBar()
        h.removeCallbacks(hideBar)
        h.postDelayed(hideBar, 4000)
    }

    private fun flash(text: String) {
        status.text = text; status.visibility = View.VISIBLE
        h.removeCallbacks(hideStatus); h.postDelayed(hideStatus, 3000)
    }

    private fun seekBy(ms: Long) {
        val p = player ?: return
        val dur = durationMs()
        var t = p.currentPosition + ms
        if (t < 0) t = 0
        if (dur > 0 && t > dur - 1000) t = dur - 1000
        p.seekTo(t)
        showBar()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (choice.handleKey(event)) return true
        if (choice.isOpen) return super.dispatchKeyEvent(event)
        val down = event.action == KeyEvent.ACTION_DOWN
        val p = player
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (down && event.repeatCount == 0 && p != null) { if (p.isPlaying) p.pause() else p.play(); showBar() }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (down) seekBy(if (event.repeatCount > 0) -120_000L else -30_000L)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (down) seekBy(if (event.repeatCount > 0) 120_000L else 30_000L)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> { if (down) showBar(); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down && event.repeatCount == 0) quickMenu(); return true }
            KeyEvent.KEYCODE_BACK -> { if (down && event.repeatCount == 0) leave(); return true }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun current(): RecItem? = Rec.items.firstOrNull { it.id == id }

    private fun quickMenu() {
        showBar()
        val r = current()
        val list = arrayListOf(
            Choice("↺  Jump to the start") { player?.seekTo(0); showBar() },
            Choice("⇥  Jump 10 minutes ahead") { seekBy(600_000L) },
            Choice("✕  Delete this recording", danger = true) { askDelete() },
            Choice(if (r?.keep == true) "★  Stop keeping" else "★  Keep (never delete automatically)") {
                val on = !(r?.keep ?: false)
                Rec.keep(id, on) { ok, _ -> flash(if (!ok) "Could not change it" else if (on) "★ Kept: it won't be deleted automatically" else "Not kept any more") }
            },
            Choice("i   Info") { showInfo() },
            Choice("▤  Back to Recordings") { leave() },
            Choice("●  Live TV") { goLive = true; leave() }
        )
        choice.show("Quick menu", title, chName, list, side = true)
    }

    private fun showInfo() {
        val r = current()
        val lines = if (r == null) "" else "${Rec.mins(r.durSec)}  ·  ${Rec.size(r.size)}" +
            (if (r.gaps > 0) "  ·  ${r.gaps} short gap(s) where the source dropped" else "") +
            (if (r.recording) "  ·  still recording" else "")
        choice.show("Info", title, "$chName  ·  $whenText", listOf(Choice(lines.ifBlank { "No details" }, r?.desc ?: "") {}, Choice("Close") {}))
    }

    private fun askDelete() {
        choice.show("Delete recording", "Delete \"$title\"?", "This can't be undone.", listOf(
            Choice("No, keep it") {},
            Choice("Yes, delete", danger = true) {
                Rec.delete(id) { ok, _ -> if (ok) { prefs.clearResume(id); finishSaving(false) } else flash("Could not delete it") }
            }))
    }

    private fun askAtEnd() {
        choice.show("Finished", title, "What would you like to do with it?", listOf(
            Choice("Back to Recordings") { leave() },
            Choice("Keep it") { leave() },
            Choice("Delete this recording", danger = true) { askDelete() }
        ), closed = { leave() })
    }

    private fun leave() = finishSaving(true)

    private fun finishSaving(save: Boolean) {
        val p = player
        if (save && p != null) {
            val pos = p.currentPosition
            val dur = durationMs()
            if (pos > 30_000L && (dur <= 0 || pos < dur - 60_000L) && !ended) prefs.setResume(id, pos) else prefs.clearResume(id)
        }
        finish()
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        view.player = null
        player?.release()
        player = null
        super.onDestroy()
    }
}
