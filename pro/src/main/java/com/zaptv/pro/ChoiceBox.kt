package com.zaptv.pro

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** One choice in a [ChoiceBox]. */
class Choice(val label: String, val sub: String = "", val danger: Boolean = false, val action: () -> Unit)

/**
 * The app's one pop-up for choices: the record box, "are you sure?" checks and the
 * quick menus of the recordings screens. Up/Down move, OK picks, Back closes.
 * side = true draws it as the tall side panel (quick menu style), otherwise centred.
 */
class ChoiceBox(private val ctx: Context) : FrameLayout(ctx) {
    private val card = ctx.vbox()
    private val head = ctx.label("", 12f, Col.CORAL, true)
    private val title = ctx.label("", 22f, Col.TEXT, true)
    private val sub = ctx.label("", 15f, Col.ACCENT)
    private val list = ctx.vbox()
    private val hint = ctx.label("Up / Down move  ·  OK choose  ·  Back close", 13f, Col.MUTED)
    private var onClose: (() -> Unit)? = null

    init {
        setBackgroundColor(0x99030725.toInt())
        isClickable = true
        card.background = rounded(Col.CARD, dp(20).toFloat(), dp(1), Col.LINE)
        card.setPadding(dp(24), dp(22), dp(24), dp(20))
        card.addView(head, lp(MATCH, WRAP))
        title.maxLines = 2; title.ellipsize = TextUtils.TruncateAt.END
        card.addView(title, lp(MATCH, WRAP).apply { topMargin = dp(6) })
        card.addView(sub, lp(MATCH, WRAP).apply { topMargin = dp(6) })
        card.addView(list, lp(MATCH, WRAP).apply { topMargin = dp(14) })
        card.addView(hint, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        addView(card, LayoutParams(dp(600), WRAP, Gravity.CENTER))
        visibility = View.GONE
    }

    fun show(header: String, heading: String, subline: String, choices: List<Choice>, focus: Int = 0,
             side: Boolean = false, closed: (() -> Unit)? = null) {
        head.text = header.uppercase()
        title.text = heading
        title.visibility = if (heading.isBlank()) View.GONE else View.VISIBLE
        sub.text = subline
        sub.visibility = if (subline.isBlank()) View.GONE else View.VISIBLE
        onClose = closed
        card.layoutParams = if (side)
            LayoutParams(dp(400), MATCH, Gravity.END).apply { setMargins(0, dp(28), dp(28), dp(28)) }
        else LayoutParams(dp(600), WRAP, Gravity.CENTER)
        list.removeAllViews()
        var focusView: View? = null
        choices.forEachIndexed { i, c ->
            val row = ctx.vbox()
            row.isFocusable = true
            row.background = focusBg(ctx, Col.SURF2, 12)
            row.setPadding(dp(16), dp(12), dp(16), dp(12))
            val t = ctx.label(c.label, 17f, if (c.danger) 0xFFFF8A73.toInt() else Col.TEXT, true)
            t.isSingleLine = true; t.ellipsize = TextUtils.TruncateAt.END
            row.addView(t, lp(MATCH, WRAP))
            if (c.sub.isNotBlank()) row.addView(ctx.label(c.sub, 13f, Col.MUTED), lp(MATCH, WRAP).apply { topMargin = dp(3) })
            row.setOnClickListener { hide(); c.action() }
            list.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
            if (i == focus) focusView = row
        }
        visibility = View.VISIBLE
        (focusView ?: list.getChildAt(0))?.requestFocus()
    }

    /** Close without choosing (Back). */
    fun dismiss() { hide(); onClose?.invoke() }

    private fun hide() { visibility = View.GONE }

    val isOpen get() = visibility == View.VISIBLE

    /** For the activity: Back closes this box; everything else moves focus as usual. */
    fun handleKey(e: KeyEvent): Boolean {
        if (!isOpen) return false
        if (e.keyCode == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_DOWN) dismiss(); return true }
        return false
    }
}
