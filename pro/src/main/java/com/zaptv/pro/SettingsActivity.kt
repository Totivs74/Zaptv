package com.zaptv.pro

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/**
 * ZapTV Pro settings: server, channels, startup, remote keys, voice, display, about.
 * One scrolling list; OK changes the focused row. Player tuning (buffer, preloading)
 * lives on the relay now, so it is not here.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private val refreshers = mutableListOf<() -> Unit>()
    private var capturing: Action? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = (application as App).prefs

        val scroll = ScrollView(this).apply { setBackgroundColor(Col.BG); isFillViewport = true }
        list = vbox().apply { setPadding(dp(64), dp(40), dp(64), dp(48)) }
        scroll.addView(list)
        setContentView(scroll)

        list.addView(label("ZapTV Pro — Settings", 26f, Col.TEXT, true), lp(MATCH, WRAP).apply { bottomMargin = dp(6) })
        list.addView(label("OK changes the highlighted row. Back closes.", 13f, Col.MUTED), lp(MATCH, WRAP).apply { bottomMargin = dp(12) })

        // ---- Server ----
        header("Server")
        val urlField = field(prefs.m3uUrl)
        list.addView(label("Playlist URL (from your relay)", 14f, Col.MUTED), lp(MATCH, WRAP).apply { topMargin = dp(4) })
        list.addView(urlField, lp(MATCH, WRAP))
        val devField = field(prefs.device)
        list.addView(label("Device name (for server logs)", 14f, Col.MUTED), lp(MATCH, WRAP).apply { topMargin = dp(10) })
        list.addView(devField, lp(MATCH, WRAP))
        val save = Button(this).apply { text = "Save server settings" }
        save.setOnClickListener {
            val changed = urlField.text.toString().trim() != prefs.m3uUrl
            prefs.m3uUrl = urlField.text.toString()
            prefs.device = devField.text.toString().ifBlank { "thomson" }
            toast(if (changed) "Saved. Close and reopen ZapTV Pro to load the new server." else "Saved.")
        }
        list.addView(save, lp(WRAP, WRAP).apply { topMargin = dp(12) })

        // ---- Channels ----
        header("Channels")
        row("Favourites", { "${prefs.favIds().size} channels" }, "Add while watching with the Favourite button. OK clears all.") {
            prefs.clearFavs(); toast("Favourites cleared")
        }
        row("Hidden channels", { "${prefs.hiddenIds().size} hidden" }, "Hide from the Options panel while watching. OK shows them all again.") {
            prefs.clearHidden(); toast("All channels visible again")
        }
        row("Recently watched", { "${prefs.recent.size} channels" }, "Shown as the Recent tab in the channel grid. OK clears it.") {
            prefs.clearRecent(); toast("Recent list cleared")
        }

        // ---- Startup ----
        header("Startup")
        row("Auto-start when the TV turns on", { onOff(prefs.autoBoot) }, "Needs \"Display over other apps\" below") {
            prefs.autoBoot = !prefs.autoBoot
            if (prefs.autoBoot && !AutoStart.allowed(this)) toast("Also allow \"Display over other apps\" below")
        }
        row("Auto-start when waking from standby", { onOff(prefs.autoWake) }, "Keeps a tiny listener running in the background") {
            prefs.autoWake = !prefs.autoWake
            AutoStart.sync(this)
            if (prefs.autoWake && !AutoStart.allowed(this)) toast("Also allow \"Display over other apps\" below")
        }
        row("Open with", { if (prefs.openWithLast) "Last channel" else "Channel grid" }) {
            prefs.openWithLast = !prefs.openWithLast
        }
        row("Display over other apps", { if (AutoStart.allowed(this)) "Allowed" else "Not allowed" },
            "Android needs this so ZapTV Pro can open by itself. OK opens the permission screen.") {
            if (Build.VERSION.SDK_INT >= 23) runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }.onFailure { toast("Open Android Settings > Apps > Special access to allow it") }
        }

        // ---- Remote keys ----
        header("Remote keys")
        for (a in Action.values()) {
            row(a.label, { if (capturing == a) "Press a button…" else KeyMap.name(prefs.keyFor(a)) },
                if (a == Action.VOICE) "OK, then press a coloured button, or press OK for \"Hold OK\"" else "OK, then press the button to use") {
                capturing = a
                refreshAll()
            }
        }
        row("Reset keys to defaults", { "Reset" }) { prefs.resetKeys(); toast("Keys reset") }

        // ---- Voice ----
        header("Voice command")
        row("Voice command", { onOff(prefs.voiceEnabled) }, "Turkish speech recognition, needs internet") {
            prefs.voiceEnabled = !prefs.voiceEnabled
        }
        row("How to use", { KeyMap.name(prefs.keyFor(Action.VOICE)) }, "Then say e.g. \"Kanal D aç\", \"TRT bir\", \"Show TV\"")

        // ---- Display ----
        header("Display")
        row("Channel banner", { if (prefs.bannerSec <= 0) "Off" else "${prefs.bannerSec} sec" }, "Shown after switching channel") {
            val steps = listOf(0, 2, 4, 6, 8)
            prefs.bannerSec = steps[(steps.indexOf(prefs.bannerSec).coerceAtLeast(0) + 1) % steps.size]
        }
        row("Show clock", { onOff(prefs.showClock) }, "Top right, while watching and in the channel grid") {
            prefs.showClock = !prefs.showClock
        }
        row("Grid size", { if (prefs.gridCols >= 6) "6 per row" else "5 per row" }, "5 per row shows bigger logos") {
            prefs.gridCols = if (prefs.gridCols >= 6) 5 else 6
        }
        row("Picture", { listOf("Fit", "Fill", "Zoom")[prefs.resizeMode.coerceIn(0, 2)] }) {
            prefs.resizeMode = (prefs.resizeMode + 1) % 3
        }

        // ---- About ----
        header("About")
        row("Version", { versionName() })
        row("Created by", { "Bulent Cansever" })
        row("Clear cache", { "Clear" }, "Logos and temporary files. Fixes most display glitches.") {
            runCatching { cacheDir.deleteRecursively() }
            toast("Cache cleared")
        }

        refreshAll()
        urlField.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        refreshAll()    // e.g. coming back from the overlay permission screen
    }

    // ---- remote key capture ----
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val a = capturing ?: return super.dispatchKeyEvent(event)
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return true
        val code = event.keyCode
        when {
            code == KeyEvent.KEYCODE_BACK -> toast("Not changed")
            a == Action.VOICE && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) -> {
                prefs.setKeyFor(a, KeyMap.LONG_OK); toast("${a.label}: Hold OK")
            }
            code in KeyMap.protected -> { toast("That button is reserved, try another"); return true }
            else -> { prefs.setKeyFor(a, code); toast("${a.label}: ${KeyMap.name(code)}") }
        }
        capturing = null
        refreshAll()
        return true
    }

    // ---- building blocks ----
    private fun header(title: String) {
        list.addView(label(title.uppercase(), 13f, Col.ACCENT, true), lp(MATCH, WRAP).apply { topMargin = dp(26); bottomMargin = dp(8) })
    }

    private fun row(title: String, value: () -> String, hint: String? = null, onClick: (() -> Unit)? = null) {
        val r = vbox()
        r.isFocusable = true
        r.background = focusBg(this, Col.SURF, 12)
        r.setPadding(dp(16), dp(12), dp(16), dp(12))
        val top = hbox()
        top.addView(label(title, 16f, Col.TEXT, true), lp(0, WRAP, 1f))
        val v = label("", 16f, Col.MUTED)
        top.addView(v, lp(WRAP, WRAP))
        r.addView(top, lp(MATCH, WRAP))
        if (hint != null) r.addView(label(hint, 12f, Col.SUBTLE), lp(MATCH, WRAP).apply { topMargin = dp(4) })
        r.setOnFocusChangeListener { _, has -> v.setTextColor(if (has) Col.ACCENT else Col.MUTED) }
        r.setOnClickListener { onClick?.invoke(); refreshAll() }
        refreshers += { v.text = value() }
        list.addView(r, lp(MATCH, WRAP).apply { bottomMargin = dp(6) })
    }

    private fun field(v: String): EditText = EditText(this).apply {
        setText(v); setTextColor(Col.TEXT); textSize = 15f; setSingleLine()
        background = focusBg(this@SettingsActivity, Col.SURF2, 10)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun refreshAll() { for (f in refreshers) f() }
    private fun onOff(b: Boolean) = if (b) "On" else "Off"
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    private fun versionName(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName ?: "?" }.getOrDefault("?")
}
