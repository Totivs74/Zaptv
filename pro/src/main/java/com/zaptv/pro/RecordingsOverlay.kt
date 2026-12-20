package com.zaptv.pro

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Recordings screen: "Recorded" and "Scheduled" tabs, a list on the left and the
 * details of the selected item on the right (Play / Delete / Cancel).
 * PREVIEW ONLY: recording is not active yet, the rows are examples and the buttons
 * do nothing. This is here so the layout can be seen and tried on the TV.
 */
class RecordingsOverlay(private val act: MainActivity) : FrameLayout(act) {

    private class Item(val channel: String, val title: String, val time: String, val info: String, val desc: String)

    private val recorded = listOf(
        Item("Kanal D", "Example: evening series", "Yesterday 20:00–22:15", "2 h 15 min  ·  4.1 GB",
            "Example recording. When recording is switched on, finished programmes appear here and play with pause, rewind and fast-forward."),
        Item("BBC One London", "Example: news at six", "Yesterday 18:00–18:30", "30 min  ·  0.9 GB",
            "Example recording."),
        Item("TRT 1", "Example: documentary", "Sat 21:00–22:00", "1 h  ·  2.6 GB", "Example recording.")
    )
    private val scheduled = listOf(
        Item("Show TV", "Example: Saturday film", "Sat 20:00–22:30", "Starts 2 min early, ends 5 min late",
            "Example scheduled recording. Programmes you choose in the TV guide will be listed here until they are recorded."),
        Item("ATV", "Example: every episode of a series", "Weekdays 20:00", "Series recording", "Example series recording.")
    )

    private var tab = 0                      // 0 = Recorded, 1 = Scheduled
    private val tabRec: TextView
    private val tabSch: TextView
    private val list = act.vbox()
    private val dChan = act.label("", 13f, Col.CORAL, true)
    private val dTitle = act.label("", 21f, Col.TEXT, true)
    private val dTime = act.label("", 15f, Col.ACCENT)
    private val dInfo = act.label("", 14f, Col.MUTED)
    private val dDesc = act.label("", 15f, Col.MUTED)
    private val b1: TextView
    private val b2: TextView
    private var firstRow: View? = null

    init {
        setBackgroundColor(Col.DIM)
        isClickable = true
        val root = act.vbox()
        root.setPadding(dp(32), dp(26), dp(32), dp(22))
        addView(root, LayoutParams(MATCH, MATCH))

        val top = act.hbox()
        top.addView(act.label("Recordings", 24f, Col.TEXT, true), lp(WRAP, WRAP).apply { rightMargin = dp(24) })
        tabRec = pill("Recorded") { tab = 0; build(); (firstRow ?: b1).requestFocus() }
        tabSch = pill("Scheduled") { tab = 1; build(); (firstRow ?: b1).requestFocus() }
        top.addView(tabRec, lp(WRAP, WRAP).apply { rightMargin = dp(8) })
        top.addView(tabSch, lp(WRAP, WRAP))
        top.addView(View(act), lp(0, WRAP, 1f))
        top.addView(act.label("Space: 0 of 39 GB used (example)", 13f, Col.MUTED), lp(WRAP, WRAP))
        root.addView(top, lp(MATCH, WRAP).apply { bottomMargin = dp(10) })
        root.addView(act.label("Preview only: recording is not switched on yet. The rows below are examples and the buttons do nothing.",
            13f, Col.SUBTLE), lp(MATCH, WRAP).apply { bottomMargin = dp(16) })

        val body = act.hbox()
        body.gravity = Gravity.TOP
        val scroll = ScrollView(act)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(list, LayoutParams(MATCH, WRAP))
        body.addView(scroll, lp(0, MATCH, 1.15f))

        val card = act.vbox()
        card.background = rounded(Col.CARD, dp(18).toFloat(), dp(1), Col.LINE)
        card.setPadding(dp(22), dp(20), dp(22), dp(20))
        card.addView(dChan, lp(MATCH, WRAP))
        card.addView(dTitle, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        card.addView(dTime, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        card.addView(dInfo, lp(MATCH, WRAP).apply { topMargin = dp(6) })
        dDesc.maxLines = 6; dDesc.ellipsize = TextUtils.TruncateAt.END
        card.addView(dDesc, lp(MATCH, WRAP).apply { topMargin = dp(14) })
        card.addView(View(act), lp(MATCH, 0, 1f))
        b1 = button("")
        b2 = button("")
        card.addView(b1, lp(MATCH, WRAP).apply { bottomMargin = dp(8) })
        card.addView(b2, lp(MATCH, WRAP))
        body.addView(card, lp(0, MATCH, 1f).apply { leftMargin = dp(24) })
        root.addView(body, lp(MATCH, 0, 1f))
        root.addView(act.label("Back: close", 12f, Col.SUBTLE), lp(WRAP, WRAP).apply { topMargin = dp(10) })

        visibility = View.GONE
    }

    private fun pill(text: String, onClick: () -> Unit): TextView {
        val t = act.label(text, 14f, Col.MUTED, true)
        t.setPadding(dp(16), dp(8), dp(16), dp(8))
        t.isFocusable = true
        t.background = pillBg(act)
        t.setTextColor(pillText())
        t.setOnClickListener { onClick() }
        return t
    }

    private fun button(text: String): TextView {
        val t = act.label(text, 15f, Col.TEXT, true)
        t.setPadding(dp(16), dp(12), dp(16), dp(12))
        t.isFocusable = true
        t.background = pillBg(act, Col.SURF2)
        t.setTextColor(pillText(Col.TEXT))
        t.setOnClickListener { /* preview: recording not active yet */ }
        return t
    }

    fun open() {
        build()
        visibility = View.VISIBLE
        (firstRow ?: tabRec).requestFocus()
    }

    fun close() { visibility = View.GONE }

    private fun build() {
        tabRec.isActivated = tab == 0
        tabSch.isActivated = tab == 1
        b1.text = if (tab == 0) "▶  Play" else "✕  Cancel this recording"
        b2.text = if (tab == 0) "✕  Delete" else "Change start / end margin"
        list.removeAllViews()
        firstRow = null
        val items = if (tab == 0) recorded else scheduled
        for (item in items) {
            val row = act.vbox()
            row.isFocusable = true
            row.background = focusBg(act, Col.SURF, 12)
            row.setPadding(dp(16), dp(12), dp(16), dp(12))
            val line1 = act.hbox()
            line1.addView(act.label(item.channel, 13f, Col.CORAL, true), lp(WRAP, WRAP).apply { rightMargin = dp(10) })
            line1.addView(act.label(item.time, 13f, Col.MUTED), lp(WRAP, WRAP))
            row.addView(line1, lp(MATCH, WRAP))
            val t = act.label(item.title, 16f, Col.TEXT, true)
            t.isSingleLine = true; t.ellipsize = TextUtils.TruncateAt.END
            row.addView(t, lp(MATCH, WRAP).apply { topMargin = dp(4) })
            row.addView(act.label(item.info, 12f, Col.SUBTLE), lp(MATCH, WRAP).apply { topMargin = dp(4) })
            row.setOnFocusChangeListener { _, has -> if (has) show(item) }
            row.setOnClickListener { b1.requestFocus() }
            list.addView(row, lp(MATCH, WRAP).apply { bottomMargin = dp(8) })
            if (firstRow == null) firstRow = row
        }
        items.firstOrNull()?.let { show(it) }
    }

    private fun show(item: Item) {
        dChan.text = item.channel.uppercase()
        dTitle.text = item.title
        dTime.text = item.time
        dInfo.text = item.info
        dDesc.text = item.desc
    }
}
