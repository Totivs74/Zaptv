package com.zaptv.pro

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView

/** Channel info band shown for a few seconds after switching (navy OSD). */
class Osd(private val act: MainActivity) : FrameLayout(act) {
    private val card = act.hbox()
    private val logo = ImageView(act)
    private val fallback = act.label("", 15f, Col.TEXT, true)
    private val title = act.label("", 22f, Col.TEXT, true)
    private val sub = act.label("", 15f, Col.MUTED)
    private val live = act.label("● LIVE", 12f, Col.CORAL, true)
    private val rec = act.label("● REC", 12f, 0xFFFFFFFF.toInt(), true)
    private val nowLine = act.label("", 15f, Col.TEXT)
    private val bar = act.progressBar(0f)
    private val nextLine = act.label("", 14f, Col.MUTED)
    private val hide = Runnable { visibility = View.GONE }

    init {
        card.background = rounded(Col.CARD, dp(16).toFloat(), dp(1), Col.LINE)
        card.setPadding(dp(18), dp(14), dp(22), dp(14))

        val logoBox = FrameLayout(act)
        logoBox.background = rounded(Col.SURF2, dp(12).toFloat())
        logo.scaleType = ImageView.ScaleType.FIT_CENTER
        logoBox.addView(logo, LayoutParams(MATCH, MATCH).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })
        fallback.gravity = Gravity.CENTER
        logoBox.addView(fallback, LayoutParams(MATCH, MATCH))
        card.addView(logoBox, lp(dp(96), dp(60)).apply { rightMargin = dp(18) })

        val info = act.vbox()
        info.addView(title, lp(MATCH, WRAP))
        val row = act.hbox()
        row.addView(sub, lp(0, WRAP, 1f))
        row.addView(live, lp(WRAP, WRAP).apply { leftMargin = dp(12) })
        rec.background = rounded(0xFFC2361C.toInt(), dp(5).toFloat())
        rec.setPadding(dp(7), dp(1), dp(7), dp(1))
        row.addView(rec, lp(WRAP, WRAP).apply { leftMargin = dp(10) })
        info.addView(row, lp(MATCH, WRAP).apply { topMargin = dp(6) })
        // TV guide: what is on now (with a progress bar) and next
        for (t in listOf(nowLine, nextLine)) { t.isSingleLine = true; t.ellipsize = android.text.TextUtils.TruncateAt.END }
        info.addView(nowLine, lp(MATCH, WRAP).apply { topMargin = dp(10) })
        info.addView(bar, lp(MATCH, dp(4)).apply { topMargin = dp(6) })
        info.addView(nextLine, lp(MATCH, WRAP).apply { topMargin = dp(6) })
        card.addView(info, lp(0, WRAP, 1f))

        addView(card, LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(28), 0, dp(28), dp(24)) })
        visibility = View.GONE
    }

    /** Banner after a switch. [force] shows it even when the banner is off in
     *  Settings (used while scrolling with a held button, to see where you are). */
    fun show(ch: Channel, force: Boolean = false) {
        val sec = act.prefs.bannerSec
        if (sec <= 0 && !force) { hideNow(); return }
        title.text = "${ch.number}  ${ch.name}"
        fallback.text = ch.name
        Logos.load(ch.logo, logo, fallback)
        sub.text = ch.group.ifBlank { "Live TV" }
        rec.visibility = if (Rec.activeFor(ch.id) != null) View.VISIBLE else View.GONE
        val now = Epg.now(ch.id)
        val next = Epg.next(ch.id)
        if (now != null) {
            nowLine.text = "Now   ${Epg.hm(now.start)}–${Epg.hm(now.end)}   ${now.title}"
            setProgress(bar, Epg.progress(now))
            nowLine.visibility = View.VISIBLE; bar.visibility = View.VISIBLE
        } else {
            nowLine.visibility = View.GONE; bar.visibility = View.GONE
        }
        if (next != null) {
            nextLine.text = "Next  ${Epg.hm(next.start)}   ${next.title}"
            nextLine.visibility = View.VISIBLE
        } else nextLine.visibility = View.GONE
        visibility = View.VISIBLE
        removeCallbacks(hide)
        postDelayed(hide, (if (sec > 0) sec else 2) * 1000L)
    }

    fun hideNow() { removeCallbacks(hide); visibility = View.GONE }
}
