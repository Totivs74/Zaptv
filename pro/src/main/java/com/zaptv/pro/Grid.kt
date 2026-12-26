package com.zaptv.pro

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Big-logo channel grid over the playing video, with group tabs. Navy theme. */
class Grid(private val act: MainActivity) : FrameLayout(act) {

    private val tabRow = act.hbox()
    private val gridView = GridView(act)
    private val adapter = TileAdapter()
    private val clock = act.label("", 15f, Col.MUTED)

    private var tabs: List<String> = listOf(ALL)
    private var tab: String = ALL
    private var shown: List<Channel> = emptyList()

    private val clockTick = object : Runnable {
        override fun run() { clock.text = nowClock(); postDelayed(this, 20_000) }
    }

    init {
        setBackgroundColor(Col.DIM)
        isClickable = true
        val root = act.vbox()
        root.setPadding(dp(28), dp(22), dp(28), dp(16))
        addView(root, LayoutParams(MATCH, MATCH))

        val top = act.hbox()
        val tabScroll = HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false }
        tabScroll.addView(tabRow)
        top.addView(tabScroll, lp(0, WRAP, 1f))
        val guide = pill("TV guide") { act.openGuide(selectedChannel()) }
        top.addView(guide, lp(WRAP, WRAP).apply { leftMargin = dp(10) })
        val recs = pill("Recordings") { act.openRecordings() }
        top.addView(recs, lp(WRAP, WRAP).apply { leftMargin = dp(10) })
        val settings = pill("Settings") { act.openSettings() }
        top.addView(settings, lp(WRAP, WRAP).apply { leftMargin = dp(10) })
        top.addView(clock, lp(WRAP, WRAP).apply { leftMargin = dp(16) })
        root.addView(top, lp(MATCH, WRAP).apply { bottomMargin = dp(16) })

        gridView.numColumns = 5
        gridView.horizontalSpacing = dp(12)
        gridView.verticalSpacing = dp(12)
        gridView.isFocusable = true
        // A clear cyan frame on the selected tile (the old transparent selector made
        // it impossible to see where you were).
        gridView.setSelector(rounded(Col.FOCUS_FILL, dp(12).toFloat(), dp(3), Col.ACCENT))
        gridView.setDrawSelectorOnTop(true)
        gridView.adapter = adapter
        gridView.setOnItemClickListener { _, _, pos, _ ->
            shown.getOrNull(pos)?.let { act.playChannel(it); act.closeGrid() }
        }
        root.addView(gridView, lp(MATCH, MATCH))

        visibility = View.GONE
    }

    private fun pill(text: String, onClick: () -> Unit): TextView {
        val t = act.label(text, 14f, Col.MUTED)
        t.setPadding(dp(16), dp(8), dp(16), dp(8))
        t.isFocusable = true
        t.background = pillBg(act)
        t.setTextColor(pillText())
        t.setOnClickListener { onClick() }
        return t
    }

    fun open() {
        gridView.numColumns = if (act.prefs.gridCols >= 6) 6 else 5
        clock.visibility = if (act.prefs.showClock) View.VISIBLE else View.GONE
        rebuildTabs()
        applyTab()
        visibility = View.VISIBLE
        clockTick.run()
        gridView.requestFocus()
        val cur = act.currentChannel()
        val i = shown.indexOfFirst { it.id == cur?.id }
        gridView.setSelection(if (i >= 0) i else 0)
    }

    fun close() {
        removeCallbacks(clockTick)
        visibility = View.GONE
    }

    private var recChannels: Set<String> = emptySet()

    /** Recording status changed: redraw the ● REC marks. */
    fun refreshMarks() {
        val now = Rec.recordingChannels()
        if (now != recChannels) { recChannels = now; if (visibility == View.VISIBLE) adapter.notifyDataSetChanged() }
    }

    /** The tile you are on (or the playing channel). */
    fun selectedChannel(): Channel? =
        shown.getOrNull(gridView.selectedItemPosition) ?: act.currentChannel()

    private fun rebuildTabs() {
        val groups = act.allChannels().map { it.group }.filter { it.isNotBlank() }.distinct()
        tabs = listOf(ALL, FAV, RECENT) + groups
        if (tab !in tabs) tab = ALL
        tabRow.removeAllViews()
        for (name in tabs) {
            val title = when (name) { FAV -> "★ Favourites"; RECENT -> "Recent"; ALL -> "All"; else -> name }
            val p = pill(title) { tab = name; applyTab(); gridView.requestFocus() }
            p.isActivated = (name == tab)
            tabRow.addView(p, lp(WRAP, WRAP).apply { rightMargin = dp(8) })
        }
    }

    private fun applyTab() {
        val all = act.allChannels()
        shown = when (tab) {
            ALL -> all
            FAV -> all.filter { act.prefs.isFav(it.id) }
            RECENT -> act.prefs.recent.mapNotNull { id -> all.firstOrNull { it.id == id } }
            else -> all.filter { it.group == tab }
        }
        adapter.notifyDataSetChanged()
    }

    private inner class TileAdapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val holder: Tile = (convertView as? LinearLayout)?.tag as? Tile ?: makeTile()
            val ch = shown[position]
            holder.name.text = ch.name
            holder.fallback.text = ch.name
            holder.star.visibility = if (act.prefs.isFav(ch.id)) View.VISIBLE else View.GONE
            holder.rec.visibility = if (ch.id in recChannels) View.VISIBLE else View.GONE
            val now = Epg.now(ch.id)
            holder.prog.text = now?.title ?: ""
            holder.prog.visibility = if (now != null) View.VISIBLE else View.INVISIBLE
            Logos.load(ch.logo, holder.logo, holder.fallback)
            return holder.root
        }

        private fun makeTile(): Tile {
            val col = act.vbox()
            col.background = focusBg(act, Col.SURF, 12)
            col.setPadding(dp(8), dp(8), dp(8), dp(8))

            val logoBox = FrameLayout(act)
            logoBox.background = rounded(Col.SURF2, dp(10).toFloat())
            val logo = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            logoBox.addView(logo, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(dp(10), dp(10), dp(10), dp(10)) })
            val fallback = act.label("", 13f, Col.MUTED, true).apply { gravity = Gravity.CENTER; maxLines = 2 }
            logoBox.addView(fallback, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
            val star = act.label("★", 14f, Col.CORAL).apply { gravity = Gravity.CENTER }
            logoBox.addView(star, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4), dp(6), 0) })
            col.addView(logoBox, lp(MATCH, dp(70)))

            val name = act.label("", 13f, Col.TEXT).apply {
                gravity = Gravity.CENTER; maxLines = 1
            }
            col.addView(name, lp(MATCH, WRAP).apply { topMargin = dp(6) })
            val prog = act.label("", 11f, Col.MUTED).apply {
                gravity = Gravity.CENTER; isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            col.addView(prog, lp(MATCH, WRAP).apply { topMargin = dp(2) })

            val rec = act.label("● REC", 10f, 0xFFFFFFFF.toInt(), true).apply {
                background = rounded(0xFFC2361C.toInt(), dp(4).toFloat()); setPadding(dp(5), dp(1), dp(5), dp(1)); visibility = View.GONE
            }
            logoBox.addView(rec, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START).apply { setMargins(dp(4), dp(4), 0, 0) })
            val holder = Tile(col, logo, fallback, name, star, prog, rec)
            col.tag = holder
            return holder
        }
    }

    private class Tile(
        val root: LinearLayout,
        val logo: ImageView,
        val fallback: TextView,
        val name: TextView,
        val star: TextView,
        val prog: TextView,
        val rec: TextView
    )

    companion object {
        const val ALL = "\u0000ALL"
        const val FAV = "\u0000FAV"
        const val RECENT = "\u0000RECENT"
        private fun nowClock(): String {
            val c = java.util.Calendar.getInstance()
            return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
        }
    }
}
