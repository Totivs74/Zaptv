package com.zaptv.pro

import android.app.Activity
import android.content.Intent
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
    private lateinit var status: TextView
    private lateinit var numberView: TextView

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
        root.addView(numberView, FrameLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.TOP or Gravity.END; setMargins(0, dp(28), dp(28), 0) })

        osd = Osd(this)
        root.addView(osd, FrameLayout.LayoutParams(MATCH, MATCH))
        grid = Grid(this)
        root.addView(grid, FrameLayout.LayoutParams(MATCH, MATCH))
        options = Options(this)
        root.addView(options, FrameLayout.LayoutParams(MATCH, MATCH))

        setContentView(root)

        player = RelayPlayer(this, playerView, RelayConfig())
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
                player.updateConfig(cfg)
                player.init()
                player.setResize(prefs.resizeMode)
                val list = allChannels()
                val start = list.firstOrNull { it.id == prefs.lastChannelId } ?: list.firstOrNull()
                if (start != null) playChannel(start)
            }
        }.start()
    }

    fun playChannel(ch: Channel) {
        current = ch
        prefs.lastChannelId = ch.id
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

    private fun showStatus(text: String) {
        status.text = text
        status.visibility = View.VISIBLE
        h.removeCallbacks(hideStatus)
        h.postDelayed(hideStatus, 3500)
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

        if (options.visibility == View.VISIBLE) {
            if (down && event.keyCode == KeyEvent.KEYCODE_BACK) { closeOptions(); return true }
            return super.dispatchKeyEvent(event)
        }
        if (grid.visibility == View.VISIBLE) {
            if (down && event.keyCode == KeyEvent.KEYCODE_BACK) { closeGrid(); return true }
            return super.dispatchKeyEvent(event)
        }

        if (!down) return super.dispatchKeyEvent(event)
        when (event.keyCode) {
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3,
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_7,
            KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_9 -> { onDigit(event.keyCode - KeyEvent.KEYCODE_0); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> { zap(1); return true }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(-1); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (channels.isEmpty()) openSettings() else openGrid()
                return true
            }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> {
                if (channels.isEmpty()) openSettings() else openOptions()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        if (channels.isEmpty() && prefs.m3uUrl.isNotBlank()) loadAndStart()
    }

    override fun onDestroy() {
        Telemetry.stop()
        player.release()
        super.onDestroy()
    }
}
