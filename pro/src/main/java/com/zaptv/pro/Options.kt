package com.zaptv.pro

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/** Right-side options panel: Picture, Favourite, Hide. OK changes each. Navy theme. */
class Options(private val act: MainActivity) : FrameLayout(act) {
    private val panel = act.vbox()
    private val picVal = act.label("", 15f)
    private val favVal = act.label("", 15f)
    private val hideVal = act.label("", 15f)
    private var firstRow: View? = null

    init {
        isClickable = true
        panel.background = rounded(Col.CARD, dp(22).toFloat(), dp(1), Col.LINE)
        panel.setPadding(dp(18), dp(18), dp(18), dp(18))
        panel.addView(act.label("Options", 20f, Col.TEXT, true), lp(MATCH, WRAP).apply { bottomMargin = dp(12) })
        firstRow = row("Picture", picVal) { cyclePicture() }
        row("Favourite", favVal) { toggleFav() }
        row("Hide channel", hideVal) { toggleHide() }
        row("TV guide", act.label("›", 15f)) { act.closeOptions(); act.openGuide(null) }
        row("Recordings", act.label("›", 15f)) { act.closeOptions(); act.openRecordings() }
        panel.addView(act.label("OK: change     Back: close", 12f, Col.MUTED), lp(WRAP, WRAP).apply { topMargin = dp(10) })
        addView(panel, LayoutParams(dp(380), WRAP, Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(28) })
        visibility = View.GONE
    }

    private fun row(title: String, value: TextView, onClick: () -> Unit): View {
        val r = act.hbox()
        r.isFocusable = true
        r.background = focusBg(act, Col.SURF, 12)
        r.setPadding(dp(14), dp(12), dp(14), dp(12))
        r.addView(act.label(title, 15f, Col.TEXT, true), lp(0, WRAP, 1f))
        r.addView(value, lp(WRAP, WRAP))
        value.setTextColor(Col.MUTED)
        r.setOnFocusChangeListener { _, has -> value.setTextColor(if (has) Col.ACCENT else Col.MUTED) }
        r.setOnClickListener { onClick(); postDelayed({ refresh() }, 150) }
        panel.addView(r, lp(MATCH, WRAP).apply { bottomMargin = dp(8) })
        return r
    }

    fun open() {
        refresh()
        visibility = View.VISIBLE
        firstRow?.requestFocus()
    }

    fun close() { visibility = View.GONE }

    private fun refresh() {
        picVal.text = listOf("Fit", "Fill", "Zoom")[act.prefs.resizeMode.coerceIn(0, 2)]
        val ch = act.currentChannel()
        favVal.text = ch?.let { if (act.prefs.isFav(it.id)) "Yes ★" else "No" } ?: "-"
        hideVal.text = ch?.let { if (act.prefs.isHidden(it.id)) "Yes" else "No" } ?: "-"
    }

    private fun cyclePicture() {
        val next = (act.prefs.resizeMode + 1) % 3
        act.prefs.resizeMode = next
        act.player.setResize(next)
    }

    private fun toggleFav() {
        act.currentChannel()?.let { act.prefs.toggleFav(it.id) }
    }

    private fun toggleHide() {
        act.currentChannel()?.let { act.prefs.toggleHidden(it.id) }
    }
}
