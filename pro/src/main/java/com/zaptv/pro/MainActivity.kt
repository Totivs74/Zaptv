package com.zaptv.pro

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView

@UnstableApi
class MainActivity : Activity() {

    lateinit var prefs: Prefs
        private set
    lateinit var player: RelayPlayer
        private set

    private lateinit var playerView: PlayerView
    private lateinit var osd: Osd
    private lateinit var grid: Grid
    private lateinit var options: Options
    private lateinit var guide: GuideOverlay
    private lateinit var recordings: RecordingsOverlay
    private lateinit var voice: VoiceOverlay
    private lateinit var status: TextView
    private lateinit var numberView: TextView
    private lateinit var clockView: TextView

    // hold OK = voice; hold up/down = scroll without playing every channel
    private var okDown = false
    private var okLong = false
    private var previewIdx = -1
    private val voiceHold = Runnable {
        if (okDown) { okLong = true; startVoice() }
    }
    private val clockTick = object : Runnable {
        override fun run() {
            val c = java.util.Calendar.getInstance()
            clockView.text = "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
            h.postDelayed(this, 20_000)
        }
    }

    private var channels: List<Channel> = emptyList()
    private var current: Channel? = null
    @Volatile private var loading = false

    private val h = Handler(Looper.getMainLooper())
    private var numberBuf = ""
    private val numberClear = Runnable { commitNumber() }
    private val hideStatus = Runnable { status.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = (application as App).prefs
        Logos.init(this)

        val root = FrameLayout(this).apply { setBackgroundColor(Col.BG) }

        playerView = PlayerView(this).apply {
            setUseController(false)
            setBackgroundColor(Col.BG)
        }
        root.addView(playerView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        status = label("Loading channels…", 16f, Col.TEXT).apply {
            setBackgroundColor(0xB3000000.toInt()); setPadding(dp(18), dp(10), dp(18), dp(10)); visibility = View.GONE
        }
        root.addView(status, FrameLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.TOP or Gravity.START; setMargins(dp(28), dp(28), 0, 0) })

        numberView = label("", 40f, Col.TEXT, true).apply {
            background = rounded(Col.CARD, dp(10).toFloat(), dp(1), Col.LINE)
            setPadding(dp(22), dp(10), dp(22), dp(10)); visibility = View.GONE
        }
        root.addView(numberView, FrameLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.TOP or Gravity.END; setMargins(0, dp(84), dp(28), 0) })

        clockView = label("", 20f, Col.TEXT, true).apply {
            setShadowLayer(6f, 0f, 0f, 0xFF000000.toInt()); visibility = View.GONE
        }
        root.addView(clockView, FrameLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.TOP or Gravity.END; setMargins(0, dp(28), dp(32), 0) })

        osd = Osd(this)
        root.addView(osd, FrameLayout.LayoutParams(MATCH, MATCH))
        grid = Grid(this)
        root.addView(grid, FrameLayout.LayoutParams(MATCH, MATCH))
        options = Options(this)
        root.addView(options, FrameLayout.LayoutParams(MATCH, MATCH))
        guide = GuideOverlay(this)
        root.addView(guide, FrameLayout.LayoutParams(MATCH, MATCH))
        recordings = RecordingsOverlay(this)
        root.addView(recordings, FrameLayout.LayoutParams(MATCH, MATCH))
        voice = VoiceOverlay(this)
        root.addView(voice, FrameLayout.LayoutParams(MATCH, MATCH))

        setContentView(root)

        player = RelayPlayer(this, playerView, RelayConfig())
        player.onGiveUp = { msg -> showStatus(msg, 10_000) }
        loadAndStart()
    }

    // ---- data ----

    fun allChannels(): List<Channel> = channels.filter { !prefs.isHidden(it.id) }

    fun currentChannel(): Channel? = current

    private fun loadAndStart() {
        if (loading) return
        if (prefs.m3uUrl.isBlank()) {
            showStatus("Press OK to open Settings and enter your playlist URL.")
            return
        }
        loading = true
        showStatus("Loading channels…")
        Thread {
            val chans = Relay.loadChannels(prefs.m3uUrl)
            val cfg = Relay.fetchConfig()
            runOnUiThread {
                loading = false
                if (chans.isEmpty()) {
                    showStatus("No channels. Press OK for Settings and check the URL.")
                    return@runOnUiThread
                }
                channels = chans
                Telemetry.start(prefs.device, cfg.logEveryMs, cfg.telemetry)
                Epg.start()
                player.updateConfig(cfg)
                player.init()
                player.setResize(prefs.resizeMode)
                val list = allChannels()
                val start = list.firstOrNull { it.id == prefs.lastChannelId } ?: list.firstOrNull()
                if (start != null) playChannel(start)
                if (!prefs.openWithLast) openGrid()
            }
        }.start()
    }

    fun playChannel(ch: Channel) {
        val before = current
        if (before != null && before.id != ch.id) prefs.prevChannelId = before.id
        current = ch
        prefs.lastChannelId = ch.id
        prefs.addRecent(ch.id)
        player.play(ch)
        osd.show(ch)
    }

    fun zap(delta: Int) {
        val list = allChannels()
        if (list.isEmpty()) return
        val i = list.indexOfFirst { it.id == current?.id }
        val next = (((if (i < 0) 0 else i) + delta) % list.size + list.size) % list.size
        playChannel(list[next])
    }

    // ---- overlays ----

    fun openGrid() { osd.hideNow(); grid.open() }
    fun closeGrid() { grid.close(); playerView.requestFocus() }
    fun openOptions() { osd.hideNow(); options.open() }
    fun closeOptions() { options.close(); playerView.requestFocus() }
    fun openSettings() { startActivity(Intent(this, SettingsActivity::class.java)) }

    /** TV guide for [c] (or the playing channel). Opening it does not change what plays. */
    fun openGuide(c: Channel?) {
        val ch = c ?: current ?: allChannels().firstOrNull() ?: return
        osd.hideNow(); grid.close(); options.close()
        guide.open(ch)
    }
    fun closeGuide() { guide.close(); playerView.requestFocus() }
    fun openRecordings() { osd.hideNow(); grid.close(); options.close(); recordings.open() }
    fun closeRecordings() { recordings.close(); playerView.requestFocus() }

    fun toast(text: String) = showStatus(text)

    private fun previousChannel() {
        val p = allChannels().firstOrNull { it.id == prefs.prevChannelId }
        if (p != null) playChannel(p) else showStatus("No previous channel yet")
    }

    private fun toggleFavourite() {
        val ch = current ?: return
        prefs.toggleFav(ch.id)
        showStatus(if (prefs.isFav(ch.id)) "★ Added to favourites: ${ch.name}" else "Removed from favourites: ${ch.name}")
    }

    private fun startVoice() {
        if (!prefs.voiceEnabled) { showStatus("Voice command is off in Settings"); return }
        osd.hideNow(); voice.start()
    }

    /** Held up/down: move a cursor and show where you are, without playing. */
    private fun previewStep(delta: Int) {
        val list = allChannels()
        if (list.isEmpty()) return
        if (previewIdx < 0) previewIdx = list.indexOfFirst { it.id == current?.id }.coerceAtLeast(0)
        previewIdx = ((previewIdx + delta) % list.size + list.size) % list.size
        osd.show(list[previewIdx], force = true)
    }

    private fun runAction(a: Action) {
        when (a) {
            Action.VOICE -> startVoice()
            Action.GRID -> if (channels.isEmpty()) openSettings() else openGrid()
            Action.FAVOURITE -> toggleFavourite()
            Action.PREV_CHANNEL -> previousChannel()
            Action.SETTINGS -> openSettings()
            Action.OPTIONS -> if (channels.isEmpty()) openSettings() else openOptions()
            Action.GUIDE -> if (channels.isEmpty()) openSettings() else openGuide(null)
            Action.RECORDINGS -> openRecordings()
        }
    }

    private fun showStatus(text: String, ms: Long = 3500) {
        status.text = text
        status.visibility = View.VISIBLE
        h.removeCallbacks(hideStatus)
        h.postDelayed(hideStatus, ms)
    }

    private fun onDigit(d: Int) {
        numberBuf += d.toString()
        if (numberBuf.length > 4) numberBuf = numberBuf.takeLast(4)
        numberView.text = numberBuf
        numberView.visibility = View.VISIBLE
        h.removeCallbacks(numberClear)
        h.postDelayed(numberClear, 2000)
    }

    private fun commitNumber() {
        h.removeCallbacks(numberClear)
        val n = numberBuf.toIntOrNull()
        numberBuf = ""
        numberView.visibility = View.GONE
        if (n != null) allChannels().firstOrNull { it.number == n }?.let { playChannel(it) }
    }

    // ---- keys ----

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val up = event.action == KeyEvent.ACTION_UP
        val code = event.keyCode

        if (voice.visibility == View.VISIBLE) {
            if (down && code == KeyEvent.KEYCODE_BACK) voice.close()
            if (up && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) okDown = false
            return true
        }
        if (recordings.visibility == View.VISIBLE) {
            if (down && code == KeyEvent.KEYCODE_BACK) { closeRecordings(); return true }
            return super.dispatchKeyEvent(event)
        }
        if (guide.visibility == View.VISIBLE) {
            if (down && code == KeyEvent.KEYCODE_BACK) { closeGuide(); return true }
            if (down && event.repeatCount == 0 && code == KeyEvent.KEYCODE_CHANNEL_UP) { guide.shift(1); return true }
            if (down && event.repeatCount == 0 && code == KeyEvent.KEYCODE_CHANNEL_DOWN) { guide.shift(-1); return true }
            return super.dispatchKeyEvent(event)
        }
        if (options.visibility == View.VISIBLE) {
            if (down && code == KeyEvent.KEYCODE_BACK) { closeOptions(); return true }
            return super.dispatchKeyEvent(event)
        }
        if (grid.visibility == View.VISIBLE) {
            if (down && code == KeyEvent.KEYCODE_BACK) { closeGrid(); return true }
            return super.dispatchKeyEvent(event)
        }

        // OK: short press = channel grid, hold = voice command (when voice is on "Hold OK")
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            val voiceOnHold = prefs.voiceEnabled && prefs.keyFor(Action.VOICE) == KeyMap.LONG_OK
            if (down && event.repeatCount == 0) {
                okDown = true; okLong = false
                if (voiceOnHold && channels.isNotEmpty()) h.postDelayed(voiceHold, 600)
            } else if (up) {
                h.removeCallbacks(voiceHold)
                if (okDown && !okLong) { if (channels.isEmpty()) openSettings() else openGrid() }
                okDown = false
            }
            return true
        }

        // Up/down: one press = switch now; holding = scroll, play where you let go
        val step = when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 1
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
            else -> 0
        }
        if (step != 0) {
            if (down && event.repeatCount == 0) { previewIdx = -1; zap(step) }
            else if (down) previewStep(step)
            else if (up && previewIdx >= 0) {
                val list = allChannels()
                list.getOrNull(previewIdx)?.let { playChannel(it) }
                previewIdx = -1
            }
            return true
        }

        if (!down) return super.dispatchKeyEvent(event)
        if (event.repeatCount > 0) return true

        // digits: channel numbers
        if (code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) { onDigit(code - KeyEvent.KEYCODE_0); return true }

        // buttons the user assigned in Settings > Remote keys
        KeyMap.actionFor(prefs, code)?.let { runAction(it); return true }

        when (code) {
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> {
                if (channels.isEmpty()) openSettings() else openOptions()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ---- voice permission / system voice screen ----

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) voice.start()
            else showStatus("Microphone permission is needed for voice command")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK) {
            voice.handle(data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) ?: arrayListOf())
        }
    }

    override fun onResume() {
        super.onResume()
        h.removeCallbacks(clockTick)
        if (prefs.showClock) { clockView.visibility = View.VISIBLE; clockTick.run() } else clockView.visibility = View.GONE
        if (channels.isNotEmpty()) player.setResize(prefs.resizeMode)
        if (channels.isEmpty() && prefs.m3uUrl.isNotBlank()) loadAndStart()
    }

    override fun onPause() {
        h.removeCallbacks(clockTick)
        voice.close()
        super.onPause()
    }

    override fun onDestroy() {
        Telemetry.stop()
        player.release()
        super.onDestroy()
    }

    companion object {
        const val REQ_MIC = 41
        const val REQ_VOICE = 42
    }
}
