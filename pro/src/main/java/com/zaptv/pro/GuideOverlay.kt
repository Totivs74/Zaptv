package com.zaptv.pro

import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView

/**
 * TV guide for one channel: programmes from now on, on the left; details of the
 * programme you are on, on the right, with Record buttons. Left / CH- / the ◀ pill =
 * previous channel, CH+ / the ▶ pill = next channel, OK on "Watch" plays the channel.
 * The Record buttons are a preview only for now: pressing them does nothing.
 */
class GuideOverlay(private val act: MainActivity) : FrameLayout(act) {
    private var ch: Channel? = null

    private val logo = ImageView(act)
    private val logoFallback = act.label("", 13f, Col.MUTED, true)
    private val chTitle = act.label("", 22f, Col.TEXT, true)
    private val chSub = act.label("", 13f, Col.MUTED)
    private val list = act.vbox()
    private val scroll = ScrollView(act)
    private val dTitle = act.label("", 21f, Col.TEXT, true)
    private val dTime = act.label("", 15f, Col.ACCENT)
    private val dDesc = act.label("", 15f, Col.MUTED)
    private val dBar = act.progressBar(0f)
    private val prevPill: TextView
    private var firstRow: View? = null
    private val dState = act.label("", 14f, Col.CORAL, true)

    init {
        setBackgroundColor(Col.DIM)
        isClickable = true
        val root = act.hbox()
        root.gravity = Gravity.TOP
        root.setPadding(dp(32), dp(26), dp(32), dp(22))
        addView(root, LayoutParams(MATCH, MATCH))

        // ---- left: channel header + programme list ----
        val left = act.vbox()
        val head = act.hbox()
        val logoBox = FrameLayout(act)
        logoBox.background = rounded(Col.SURF2, dp(10).toFloat())
        logo.scaleType = ImageView.ScaleType.FIT_CENTER
        logoBox.addView(logo, LayoutParams(MATCH, MATCH).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
        logoFallback.gravity = Gravity.CENTER
        logoBox.addView(logoFallback, LayoutParams(MATCH, MATCH))
        head.addView(logoBox, lp(dp(84), dp(52)).apply { rightMargin = dp(14) })
        val names = act.vbox()
        names.addView(chTitle, lp(WRAP, WRAP))
        names.addView(chSub, lp(WRAP, WRAP).apply { topMargin = dp(4) })
        head.addView(names, lp(0, WRAP, 1f))
        prevPill = pill("◀") { shift(-1) }
        head.addView(prevPill, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
        head.addView(pill("▶") { shift(1) }, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
        left.addView(head, lp(MATCH, WRAP).apply { bottomMargin = dp(14) })

        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(list, LayoutParams(MATCH, WRAP))
        left.addView(scroll, lp(MATCH, 0, 1f))
        left.addView(act.label("Left / Right: other channel  ·  OK: record choices  ·  Back: close   (● will be recorded, ◎ every episode)", 13f, Col.MUTED),
            lp(WRAP, WRAP).apply { topMargin = dp(10) })
        root.addView(left, lp(0, MATCH, 1.15f))

        // ---- right: details card ----
        val card = act.vbox()
        card.background = rounded(Col.CARD, dp(18).toFloat(), dp(1), Col.LINE)
        card.setPadding(dp(22), dp(20), dp(22), dp(20))
        card.addView(act.label("TV GUIDE", 12f, Col.CORAL, true), lp(WRAP, WRAP).apply { bottomMargin = dp(10) })
        card.addView(dTitle, lp(MATCH, WRAP))
        card.addView(dTime, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        card.addView(dBar, lp(MATCH, dp(4)).apply { topMargin = dp(8) })
        dDesc.maxLines = 8
        dDesc.ellipsize = TextUtils.TruncateAt.END
        dDesc.setLineSpacing(0f, 1.15f)
        card.addView(dDesc, lp(MATCH, WRAP).apply { topMargin = dp(14) })
        card.addView(View(act), lp(MATCH, 0, 1f))
        card.addView(dState, lp(MATCH, WRAP).apply { bottomMargin = dp(8) })
        card.addView(act.label("OK on a programme: Record this · Record every episode · Watch now", 13f, Col.MUTED), lp(MATCH, WRAP))
        root.addView(card, lp(0, MATCH, 1f).apply { leftMargin = dp(24) })

        visibility = View.GONE
    }

    private fun pill(text: String, onClick: () -> Unit): TextView {
        val t = act.label(text, 15f, Col.MUTED, true)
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

    fun open(c: Channel) {
        ch = c
        build()
        visibility = View.VISIBLE
        (firstRow ?: prevPill).requestFocus()
    }

    fun close() { visibility = View.GONE }

    /** Recordings changed: redraw the marks, keeping the programme you are on. */
    fun refreshIfOpen() {
        if (visibility != View.VISIBLE || act.choiceOpen()) return
        val idx = (0 until list.childCount).indexOfFirst { list.getChildAt(it).hasFocus() }
        build()
        if (idx >= 0) list.getChildAt(idx.coerceAtMost(list.childCount - 1))?.requestFocus()
    }

    /** Previous / next channel in the guide (does not change what is playing). */
    fun shift(delta: Int) {
        val all = act.allChannels()
        if (all.isEmpty()) return
        val i = all.indexOfFirst { it.id == ch?.id }.coerceAtLeast(0)
        ch = all[((i + delta) % all.size + all.size) % all.size]
        build()
        (firstRow ?: prevPill).requestFocus()
    }

    private fun build() {
        val c = ch ?: return
        chTitle.text = "${c.number}  ${c.name}"
        logoFallback.text = c.name
        Logos.load(c.logo, logo, logoFallback)
        list.removeAllViews()
        firstRow = null
        val progs = Epg.upcoming(c.id)
        chSub.text = if (progs.isEmpty()) c.group.ifBlank { "Live TV" } else "${c.group}  ·  ${progs.size} programmes"
        if (progs.isEmpty()) {
            list.addView(act.label("No TV guide for this channel.", 16f, Col.MUTED), lp(WRAP, WRAP).apply { topMargin = dp(12) })
            showDetails(null)
            return
        }
        var lastDay = ""
        val now = System.currentTimeMillis()
        for (p in progs) {
            val day = Epg.day(p.start)
            if (day != lastDay) {
                list.addView(act.label(day.uppercase(), 12f, Col.SUBTLE, true), lp(WRAP, WRAP).apply { topMargin = dp(10); bottomMargin = dp(6) })
                lastDay = day
            }
            val row = act.hbox()
            row.isFocusable = true
            row.background = focusBg(act, Col.SURF, 10)
            row.setPadding(dp(14), dp(11), dp(14), dp(11))
            row.addView(act.label(Epg.hm(p.start), 15f, Col.MUTED, true), lp(dp(64), WRAP))
            val t = act.label(p.title, 15f, Col.TEXT)
            t.isSingleLine = true; t.ellipsize = TextUtils.TruncateAt.END
            row.addView(t, lp(0, WRAP, 1f))
            if (p.start <= now && now < p.end) {
                row.addView(act.label("NOW", 11f, Col.CORAL, true), lp(WRAP, WRAP).apply { leftMargin = dp(10) })
            }
            val planned = Rec.plannedAt(c.id, p.start)
            val rule = Rec.seriesFor(c.id, p.title)
            if (planned != null) row.addView(act.label(if (planned.recording) "● REC" else "●", 13f, Col.CORAL, true), lp(WRAP, WRAP).apply { leftMargin = dp(10) })
            if (rule != null) row.addView(act.label("◎", 14f, Col.CORAL, true), lp(WRAP, WRAP).apply { leftMargin = dp(8) })
            row.setOnFocusChangeListener { v, has -> if (has) { showDetails(p); keepVisible(v) } }
            row.setOnKeyListener { _, code, ev ->
                if (ev.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_LEFT) { shift(-1); true }
                else if (ev.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_RIGHT) { shift(1); true }
                else false
            }
            row.setOnClickListener { act.openRecordBox(c, p, fromGuide = true) }
            list.addView(row, lp(MATCH, WRAP).apply { bottomMargin = dp(6) })
            if (firstRow == null) firstRow = row
        }
        showDetails(progs.first())
    }

    private fun keepVisible(v: View) {
        scroll.post {
            val top = v.top - dp(40)
            val bottom = v.bottom + dp(40)
            if (top < scroll.scrollY) scroll.smoothScrollTo(0, top.coerceAtLeast(0))
            else if (bottom > scroll.scrollY + scroll.height) scroll.smoothScrollTo(0, bottom - scroll.height)
        }
    }

    private fun showDetails(p: Prog?) {
        if (p == null) {
            dTitle.text = ch?.name ?: ""
            dTime.text = "No programme information"
            dDesc.text = ""
            dBar.visibility = View.GONE
            dState.text = ""
            return
        }
        val c = ch
        val planned = if (c != null) Rec.plannedAt(c.id, p.start) else null
        val rule = if (c != null) Rec.seriesFor(c.id, p.title) else null
        dState.text = when {
            planned?.recording == true -> "● Recording now"
            planned != null -> "● Will be recorded"
            else -> ""
        } + (if (rule != null) (if (planned != null) "  ·  " else "") + "◎ Every episode" else "")
        dTitle.text = p.title
        val mins = ((p.end - p.start) / 60000L).toInt()
        dTime.text = "${Epg.day(p.start)}  ${Epg.hm(p.start)}–${Epg.hm(p.end)}   ·   $mins min"
        dDesc.text = p.desc.ifBlank { "No description." }
        val now = System.currentTimeMillis()
        if (p.start <= now && now < p.end) {
            setProgress(dBar, Epg.progress(p)); dBar.visibility = View.VISIBLE
        } else dBar.visibility = View.GONE
    }
}
