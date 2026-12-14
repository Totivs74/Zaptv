package com.zaptv.pro

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.TextView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView

@UnstableApi
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var playerView: PlayerView
    private lateinit var list: ListView
    private lateinit var status: TextView
    private lateinit var numberView: TextView

    private var player: RelayPlayer? = null
    private var channels: List<Channel> = emptyList()
    private var idx = 0

    private val h = Handler(Looper.getMainLooper())
    private var numberBuf = ""
    private val numberClear = Runnable { commitNumber() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = (application as App).prefs

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        playerView = PlayerView(this).apply {
            setUseController(false)
            setBackgroundColor(Color.BLACK)
        }
        root.addView(playerView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(140, 0, 0, 0))
            setPadding(24, 12, 24, 12)
            textSize = 16f
            visibility = View.GONE
        }
        root.addView(status, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.TOP or Gravity.START; setMargins(32, 32, 0, 0) })

        numberView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(160, 0, 0, 0))
            setPadding(32, 16, 32, 16)
            textSize = 40f
            visibility = View.GONE
        }
        root.addView(numberView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.TOP or Gravity.END; setMargins(0, 32, 32, 0) })

        list = ListView(this).apply {
            setBackgroundColor(Color.argb(220, 10, 10, 10))
            visibility = View.GONE
            setOnItemClickListener { _, _, position, _ ->
                idx = position
                playCurrent()
                hideList()
            }
        }
        root.addView(list, FrameLayout.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.42f).toInt(),
            ViewGroup.LayoutParams.MATCH_PARENT
        ).apply { gravity = Gravity.START })

        setContentView(root)

        player = RelayPlayer(this, playerView, RelayConfig())
        loadAndStart()
    }

    @Volatile private var loading = false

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
                val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1,
                    chans.map { "${it.number}. ${it.name}" })
                list.adapter = adapter
                Telemetry.start(prefs.device, cfg.logEveryMs, cfg.telemetry)
                player?.updateConfig(cfg)
                player?.init()
                idx = channels.indexOfFirst { it.id == prefs.lastChannelId }.let { if (it >= 0) it else 0 }
                playCurrent()
            }
        }.start()
    }

    private fun playCurrent() {
        val ch = channels.getOrNull(idx) ?: return
        prefs.lastChannelId = ch.id
        player?.play(ch)
        showStatus("${ch.number}. ${ch.name}")
    }

    private fun zap(delta: Int) {
        if (channels.isEmpty()) return
        idx = ((idx + delta) % channels.size + channels.size) % channels.size
        playCurrent()
    }

    private fun showStatus(text: String) {
        status.text = text
        status.visibility = View.VISIBLE
        h.removeCallbacks(hideStatus)
        h.postDelayed(hideStatus, 3000)
    }
    private val hideStatus = Runnable { status.visibility = View.GONE }

    private fun toggleList() {
        if (list.visibility == View.VISIBLE) hideList() else showList()
    }
    private fun showList() {
        list.visibility = View.VISIBLE
        list.requestFocus()
        list.setSelection(idx)
    }
    private fun hideList() {
        list.visibility = View.GONE
        playerView.requestFocus()
    }
    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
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
        if (n != null) {
            val pos = channels.indexOfFirst { it.number == n }
            if (pos >= 0) { idx = pos; playCurrent() }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        val listOpen = list.visibility == View.VISIBLE
        when (event.keyCode) {
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3,
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_7,
            KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_9 -> {
                onDigit(event.keyCode - KeyEvent.KEYCODE_0); return true
            }
            KeyEvent.KEYCODE_CHANNEL_UP -> { zap(1); return true }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(-1); return true }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> { openSettings(); return true }
        }
        if (!listOpen) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> { zap(1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { zap(-1); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    // No channels yet (fresh install) -> go straight to Settings so the
                    // playlist URL can be entered even on a remote with no Menu key.
                    if (channels.isEmpty()) openSettings() else showList()
                    return true
                }
            }
        } else {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) { hideList(); return true }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        // Returning from Settings with a URL now set: load without a full restart.
        if (channels.isEmpty() && prefs.m3uUrl.isNotBlank()) loadAndStart()
    }

    override fun onDestroy() {
        Telemetry.stop()
        player?.release()
        super.onDestroy()
    }
}
