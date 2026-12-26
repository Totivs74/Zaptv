package com.zaptv.pro

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Quick menu (Right while watching): Record / Stop recording first, then previous
 * channel, favourite, TV guide, recordings, picture size, hide, settings.
 * Up/Down move, OK picks, Back closes.
 */
class Options(private val act: MainActivity) : FrameLayout(act) {
    private val panel = act.vbox()
    private val head = act.label("", 12f, Col.CORAL, true)
    private val rows = act.vbox()

    init {
        isClickable = true
        panel.background = rounded(Col.CARD, dp(20).toFloat(), dp(1), Col.LINE)
        panel.setPadding(dp(18), dp(18), dp(18), dp(16))
        panel.addView(head, lp(MATCH, WRAP).apply { bottomMargin = dp(10) })
        panel.addView(rows, lp(MATCH, WRAP))
        panel.addView(act.label("Up / Down move  ·  OK choose  ·  Back close", 12f, Col.MUTED), lp(WRAP, WRAP).apply { topMargin = dp(8) })
        addView(panel, LayoutParams(dp(380), WRAP, Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(28) })
        visibility = View.GONE
    }

    private fun row(icon: String, title: String, value: String = "", accent: Boolean = false, onClick: () -> Unit): View {
        val r = act.hbox()
        r.isFocusable = true
        r.background = focusBg(act, Col.SURF, 12)
        r.setPadding(dp(14), dp(11), dp(14), dp(11))
        val ic = act.label(icon, 15f, if (accent) Col.CORAL else Col.MUTED, true)
        r.addView(ic, lp(dp(26), WRAP))
        r.addView(act.label(title, 16f, Col.TEXT, accent), lp(0, WRAP, 1f))
        if (value.isNotBlank()) {
            val v: TextView = act.label(value, 14f, Col.MUTED)
            r.addView(v, lp(WRAP, WRAP))
            r.setOnFocusChangeListener { _, has -> v.setTextColor(if (has) Col.ACCENT else Col.MUTED) }
        }
        r.setOnClickListener { onClick() }
        rows.addView(r, lp(MATCH, WRAP).apply { bottomMargin = dp(6) })
        return r
    }

    fun open() {
        build()
        visibility = View.VISIBLE
        rows.getChildAt(0)?.requestFocus()
    }

    fun close() { visibility = View.GONE }

    private fun build() {
        rows.removeAllViews()
        val ch = act.currentChannel()
        head.text = ((ch?.name ?: "ZapTV") + "  ·  QUICK MENU").uppercase()
        if (ch != null) {
            val active = Rec.activeFor(ch.id)
            if (active != null) row("■", "Stop recording", Epg.hm(active.end + 300_000L), accent = true) { act.closeOptions(); act.askStopRecording(active) }
            else row("●", "Record", "", accent = true) { act.closeOptions(); act.openRecordBox(ch, null) }
        }
        val prev = act.allChannels().firstOrNull { it.id == act.prefs.prevChannelId && it.id != ch?.id }
        row("↺", "Previous channel", prev?.name ?: "-") { act.closeOptions(); act.goPrevious() }
        if (ch != null) row("★", if (act.prefs.isFav(ch.id)) "Remove from favourites" else "Add to favourites") {
            act.prefs.toggleFav(ch.id); act.closeOptions()
            act.toast(if (act.prefs.isFav(ch.id)) "★ Added to favourites: ${ch.name}" else "Removed from favourites: ${ch.name}")
        }
        row("≡", "TV guide") { act.closeOptions(); act.openGuide(null) }
        row("▤", "Recordings") { act.closeOptions(); act.openRecordings() }
        row("⛶", "Picture size", listOf("Fit", "Fill", "Zoom")[act.prefs.resizeMode.coerceIn(0, 2)]) {
            val next = (act.prefs.resizeMode + 1) % 3
            act.prefs.resizeMode = next
            act.player.setResize(next)
            build(); rows.getChildAt(5)?.requestFocus()
        }
        if (ch != null) row("⊘", "Hide this channel") {
            act.prefs.toggleHidden(ch.id); act.closeOptions()
            act.toast(if (act.prefs.isHidden(ch.id)) "Hidden: ${ch.name} (Settings › Channels to show again)" else "Showing again: ${ch.name}")
        }
        row("⚙", "Settings") { act.closeOptions(); act.openSettings() }
    }
}
