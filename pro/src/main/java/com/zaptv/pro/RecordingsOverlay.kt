package com.zaptv.pro

import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Recordings library: Recorded / Scheduled / Series tabs, space left, and rows with a
 * still picture, channel, title, time, length, size and badges (NEW, RECORDING NOW,
 * watched-to, KEEP, INCOMPLETE, FAILED). Episodes of a series share a folder.
 * OK = play (or open the folder), Right = quick menu, Back = close (or leave a folder).
 */
class RecordingsOverlay(private val act: MainActivity) : FrameLayout(act) {
    private var tab = 0                     // 0 Recorded, 1 Scheduled, 2 Series
    private var folder: String? = null      // series id of the open folder
    private val tabs = ArrayList<TextView>()
    private val disk = act.label("", 13f, Col.MUTED)
    private val diskBar = act.progressBar(0f, Col.ACCENT)
    private val crumb = act.label("", 15f, Col.ACCENT, true)
    private val list = act.vbox()
    private val scroll = ScrollView(act)
    private val empty = act.label("", 16f, Col.MUTED)
    private val hint = act.label("", 14f, Col.TEXT)
    private var focusIndex = 0

    init {
        setBackgroundColor(Col.BG)
        isClickable = true
        val root = act.vbox()
        root.setPadding(dp(32), dp(24), dp(32), dp(20))
        addView(root, LayoutParams(MATCH, MATCH))

        val top = act.hbox()
        top.addView(act.label("Recordings", 26f, Col.TEXT, true), lp(WRAP, WRAP).apply { rightMargin = dp(18) })
        for ((i, name) in listOf("Recorded", "Scheduled", "Series").withIndex()) {
            val t = act.label(name, 15f, Col.MUTED, true)
            t.setPadding(dp(18), dp(8), dp(18), dp(8))
            t.isFocusable = true
            t.background = pillBg(act)
            t.setTextColor(pillText())
            t.setOnClickListener { selectTab(i, true) }
            t.setOnFocusChangeListener { _, has -> if (has && tab != i) selectTab(i, false) }
            tabs.add(t)
            top.addView(t, lp(WRAP, WRAP).apply { rightMargin = dp(8) })
        }
        top.addView(View(act), lp(0, WRAP, 1f))
        val dbox = act.vbox()
        disk.gravity = Gravity.END
        dbox.addView(disk, lp(MATCH, WRAP))
        dbox.addView(diskBar, lp(MATCH, dp(6)).apply { topMargin = dp(5) })
        top.addView(dbox, lp(dp(300), WRAP))
        root.addView(top, lp(MATCH, WRAP).apply { bottomMargin = dp(12) })
        root.addView(crumb, lp(MATCH, WRAP).apply { bottomMargin = dp(8) })

        scroll.isVerticalScrollBarEnabled = false
        val body = act.vbox()
        body.addView(list, lp(MATCH, WRAP))
        body.addView(empty, lp(MATCH, WRAP).apply { topMargin = dp(20) })
        scroll.addView(body, LayoutParams(MATCH, WRAP))
        root.addView(scroll, lp(MATCH, 0, 1f))
        root.addView(hint, lp(MATCH, WRAP).apply { topMargin = dp(10) })
        visibility = View.GONE
    }

    private fun selectTab(i: Int, focusList: Boolean) {
        tab = i; folder = null; focusIndex = 0
        build()
        if (focusList) focusFirst()
    }

    fun open() {
        tab = 0; folder = null; focusIndex = 0
        build()
        visibility = View.VISIBLE
        focusFirst()
        Rec.refresh()
    }

    fun close() { visibility = View.GONE }

    /** Back inside a folder leaves the folder; returns false when the screen should close. */
    fun back(): Boolean {
        if (folder != null) { folder = null; focusIndex = 0; build(); focusFirst(); return true }
        return false
    }

    /** The list changed on the server: redraw, keeping your place. */
    fun refresh() {
        if (visibility != View.VISIBLE || act.choiceOpen()) return
        val idx = (0 until list.childCount).indexOfFirst { list.getChildAt(it).hasFocus() }
        if (idx >= 0) focusIndex = idx
        val onTab = tabs.indexOfFirst { it.hasFocus() }
        build()
        if (onTab >= 0) tabs[onTab].requestFocus() else if (idx >= 0 || !hasFocus()) focusFirst()
    }

    private fun focusFirst() {
        val v = if (list.childCount > 0) list.getChildAt(focusIndex.coerceIn(0, list.childCount - 1)) else null
        (v ?: tabs[tab]).requestFocus()
    }

    private fun build() {
        for ((i, t) in tabs.withIndex()) t.isActivated = i == tab
        val items = Rec.items
        val done = items.filter { it.finished || it.recording || it.failed }
        val sched = items.filter { it.scheduled }.sortedBy { it.start }
        tabs[0].text = "Recorded · ${done.size}"
        tabs[1].text = "Scheduled · ${sched.size}"
        tabs[2].text = "Series · ${Rec.series.size}"
        if (Rec.diskTotal > 0) {
            disk.text = "${Rec.size(Rec.diskUsed)} used of ${Rec.size(Rec.diskTotal)}  ·  about ${Rec.hoursLeft.toInt()} h left"
            setProgress(diskBar, (Rec.diskUsed.toFloat() / Rec.diskTotal).coerceIn(0f, 1f))
        } else disk.text = if (Rec.available) "" else "Connecting to the server…"
        list.removeAllViews()
        crumb.visibility = View.GONE
        when (tab) {
            0 -> buildRecorded(done)
            1 -> buildScheduled(sched)
            else -> buildSeries()
        }
        hint.text = when (tab) {
            0 -> if (folder != null) "OK play  ·  Right: quick menu  ·  Back: out of the folder"
                 else "OK play  ·  Right: quick menu (Play, Delete, Keep, Info)  ·  Up: tabs  ·  Back close"
            1 -> "OK or Right: cancel  ·  Up: tabs  ·  Back close"
            else -> "OK or Right: stop a series  ·  Up: tabs  ·  Back close"
        }
    }

    // ---------- Recorded ----------
    private fun buildRecorded(done: List<RecItem>) {
        val sorted = done.sortedByDescending { it.start }
        val fid = folder
        if (fid != null) {
            val rule = Rec.series.firstOrNull { it.id == fid }
            val eps = sorted.filter { it.seriesId == fid }
            crumb.text = "‹  ${rule?.title ?: eps.firstOrNull()?.title ?: "Series"}  ·  ${eps.size} episodes"
            crumb.visibility = View.VISIBLE
            for (r in eps) recRow(r)
            empty.text = if (eps.isEmpty()) "No episodes recorded yet." else ""
            return
        }
        // a series with 2 or more recordings becomes one folder row, at its newest episode
        val bySeries = sorted.filter { it.seriesId != null }.groupBy { it.seriesId ?: "" }
        val shownFolders = HashSet<String>()
        for (r in sorted) {
            val sid = r.seriesId
            val eps = if (sid != null) bySeries[sid] else null
            if (sid != null && eps != null && eps.size >= 2) {
                if (shownFolders.add(sid)) folderRow(sid, eps)
            } else recRow(r)
        }
        empty.text = if (sorted.isEmpty()) "Nothing recorded yet. While watching, press Right, then Record." else ""
    }

    private fun rowShell(): LinearLayout {
        val row = act.hbox()
        row.isFocusable = true
        row.background = focusBg(act, Col.SURF, 14)
        row.setPadding(dp(12), dp(10), dp(16), dp(10))
        row.gravity = Gravity.CENTER_VERTICAL
        return row
    }

    private fun thumb(r: RecItem?, label: String): FrameLayout {
        val box = FrameLayout(act)
        box.background = rounded(Col.SURF2, dp(10).toFloat())
        val fb = act.label(label, 13f, Col.MUTED, true)
        fb.gravity = Gravity.CENTER
        box.addView(fb, LayoutParams(MATCH, MATCH))
        if (r != null && r.hasThumb) {
            val iv = ImageView(act)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            box.addView(iv, LayoutParams(MATCH, MATCH))
            Logos.load(Rec.thumbUrl(r.id), iv, fb)
        }
        if (r != null && r.durSec > 0) {
            val d = act.label(Rec.dur(r.durSec), 11f, Col.TEXT, true)
            d.background = rounded(0xCC030725.toInt(), dp(4).toFloat())
            d.setPadding(dp(6), dp(2), dp(6), dp(2))
            box.addView(d, LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(6), 0, 0, dp(6)) })
        }
        val resume = if (r != null) act.prefs.resumeMs(r.id) else 0L
        if (r != null && resume > 0 && r.durSec > 0) {
            val line = View(act)
            line.setBackgroundColor(Col.ACCENT)
            val frac = (resume / 1000.0 / r.durSec).coerceIn(0.0, 1.0)
            box.addView(line, LayoutParams((dp(160) * frac).toInt(), dp(4), Gravity.BOTTOM or Gravity.START))
        }
        return box
    }

    private fun badge(text: String, fg: Int, bg: Int): TextView {
        val b = act.label(text, 11f, fg, true)
        b.background = rounded(bg, dp(5).toFloat())
        b.setPadding(dp(7), dp(2), dp(7), dp(2))
        return b
    }

    private fun recRow(r: RecItem) {
        val row = rowShell()
        row.addView(thumb(r, act.channelName(r.ch)), lp(dp(160), dp(90)).apply { rightMargin = dp(16) })
        val col = act.vbox()
        val l1 = act.hbox()
        l1.gravity = Gravity.CENTER_VERTICAL
        l1.addView(act.label(act.channelName(r.ch).uppercase(), 13f, Col.CORAL, true), lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        when {
            r.recording -> l1.addView(badge("● RECORDING NOW", 0xFFFFFFFF.toInt(), 0xFFC2361C.toInt()), lp(WRAP, WRAP).apply { rightMargin = dp(6) })
            r.failed -> l1.addView(badge("FAILED", 0xFFFFFFFF.toInt(), 0xFF7A2A1E.toInt()), lp(WRAP, WRAP).apply { rightMargin = dp(6) })
            !act.prefs.isWatched(r.id) -> l1.addView(badge("NEW", Col.BG, Col.ACCENT), lp(WRAP, WRAP).apply { rightMargin = dp(6) })
        }
        if (r.status == "incomplete") l1.addView(badge("INCOMPLETE", Col.TEXT, Col.SURF2), lp(WRAP, WRAP).apply { rightMargin = dp(6) })
        if (r.keep) l1.addView(badge("★ KEEP", Col.TEXT, Col.SURF2), lp(WRAP, WRAP))
        col.addView(l1, lp(MATCH, WRAP))
        val t = act.label(r.title, 19f, Col.TEXT, true)
        t.isSingleLine = true; t.ellipsize = TextUtils.TruncateAt.END
        col.addView(t, lp(MATCH, WRAP).apply { topMargin = dp(4) })
        val resume = act.prefs.resumeMs(r.id)
        val info = StringBuilder(Rec.whenText(r.start, r.end))
        if (r.size > 0) info.append("  ·  ").append(Rec.size(r.size))
        if (resume > 0) info.append("  ·  watched to ").append(Rec.dur(resume / 1000.0))
        if (r.recording) info.append("  ·  can be watched from the start")
        if (r.failed && r.note.isNotBlank()) info.append("  ·  ").append(r.note)
        col.addView(act.label(info.toString(), 14f, Col.MUTED), lp(MATCH, WRAP).apply { topMargin = dp(4) })
        row.addView(col, lp(0, WRAP, 1f))
        row.setOnClickListener { if (r.failed) recMenu(r) else play(r) }
        row.setOnKeyListener { _, code, ev ->
            if (ev.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_RIGHT) { recMenu(r); true } else false
        }
        list.addView(row, lp(MATCH, WRAP).apply { bottomMargin = dp(10) })
    }

    private fun folderRow(sid: String, eps: List<RecItem>) {
        val row = rowShell()
        row.addView(thumb(null, "▤  ${eps.size}"), lp(dp(160), dp(90)).apply { rightMargin = dp(16) })
        val col = act.vbox()
        val first = eps.first()
        col.addView(act.label("${act.channelName(first.ch).uppercase()}  ·  SERIES FOLDER", 13f, Col.CORAL, true), lp(MATCH, WRAP))
        val rule = Rec.series.firstOrNull { it.id == sid }
        val t = act.label("${rule?.title ?: first.title}  ·  ${eps.size} episodes", 19f, Col.TEXT, true)
        t.isSingleLine = true; t.ellipsize = TextUtils.TruncateAt.END
        col.addView(t, lp(MATCH, WRAP).apply { topMargin = dp(4) })
        val newCount = eps.count { !act.prefs.isWatched(it.id) && it.finished }
        col.addView(act.label("Newest: ${Epg.day(first.start)}  ·  ${Rec.size(eps.sumOf { it.size })}" +
            (if (newCount > 0) "  ·  $newCount new" else ""), 14f, Col.MUTED), lp(MATCH, WRAP).apply { topMargin = dp(4) })
        row.addView(col, lp(0, WRAP, 1f))
        row.addView(act.label("›", 26f, Col.MUTED, true), lp(WRAP, WRAP))
        row.setOnClickListener { folder = sid; focusIndex = 0; build(); focusFirst() }
        list.addView(row, lp(MATCH, WRAP).apply { bottomMargin = dp(10) })
    }

    private fun play(r: RecItem) {
        val resume = act.prefs.resumeMs(r.id)
        if (resume > 60_000L) {
            act.choice.show("Play recording", r.title, "${act.channelName(r.ch)}  ·  ${Rec.whenText(r.start, r.end)}", listOf(
                Choice("▶  Continue from ${Rec.dur(resume / 1000.0)}") { act.playRecording(r, resume) },
                Choice("↺  Start from the beginning") { act.playRecording(r, 0L) }))
        } else act.playRecording(r, 0L)
    }

    private fun recMenu(r: RecItem) {
        val resume = act.prefs.resumeMs(r.id)
        val choices = ArrayList<Choice>()
        if (!r.failed) {
            if (resume > 60_000L) choices.add(Choice("▶  Continue from ${Rec.dur(resume / 1000.0)}") { act.playRecording(r, resume) })
            choices.add(Choice("↺  Play from the beginning") { act.playRecording(r, 0L) })
        }
        if (r.recording) choices.add(Choice("■  Stop recording now") { act.askStopRecording(r) })
        choices.add(Choice("✕  Delete", danger = true) { askDelete(r) })
        choices.add(Choice(if (r.keep) "★  Stop keeping" else "★  Keep (never delete automatically)") {
            val on = !r.keep
            Rec.keep(r.id, on) { ok, _ -> act.toast(if (!ok) "Could not change it" else if (on) "★ Kept: it won't be deleted automatically" else "Not kept any more") }
        })
        if (r.seriesId == null && Rec.seriesFor(r.ch, r.title) == null)
            choices.add(Choice("◎  Record every episode") {
                Rec.addSeries(r.ch, r.title) { ok, _ -> act.toast(if (ok) "◎ Recording every episode of ${r.title}" else "Could not set it up") }
            })
        choices.add(Choice("i   Info") { info(r) })
        val ch = act.allChannels().firstOrNull { it.id == r.ch }
        if (ch != null) choices.add(Choice("●  Watch ${ch.name} live") { act.closeRecordings(); act.playChannel(ch) })
        act.choice.show("${act.channelName(r.ch)}  ·  ${Rec.whenText(r.start, r.end)}", r.title, "", choices, side = true)
    }

    private fun info(r: RecItem) {
        val line = "${Rec.mins(r.durSec)}  ·  ${Rec.size(r.size)}" +
            (if (r.gaps > 0) "  ·  ${r.gaps} short gap(s) where the source dropped" else "") +
            (if (r.failed) "  ·  failed: ${r.note}" else "")
        act.choice.show("Info", r.title, "${act.channelName(r.ch)}  ·  ${Rec.whenText(r.start, r.end)}",
            listOf(Choice(line, r.desc) {}, Choice("Close") {}))
    }

    private fun askDelete(r: RecItem) {
        act.choice.show("Delete recording", "Delete \"${r.title}\"?",
            (if (r.size > 0) "This frees ${Rec.size(r.size)}. " else "") + "It can't be undone.", listOf(
                Choice("No, keep it") {},
                Choice("Yes, delete", danger = true) {
                    Rec.delete(r.id) { ok, _ ->
                        if (ok) act.prefs.clearResume(r.id)
                        act.toast(if (ok) "Deleted: ${r.title}" else "Could not delete it")
                    }
                }))
    }

    // ---------- Scheduled ----------
    private fun buildScheduled(sched: List<RecItem>) {
        for (r in sched) {
            val row = rowShell()
            val col = act.vbox()
            val l1 = act.hbox()
            l1.gravity = Gravity.CENTER_VERTICAL
            l1.addView(act.label(act.channelName(r.ch).uppercase(), 13f, Col.CORAL, true), lp(WRAP, WRAP).apply { rightMargin = dp(10) })
            l1.addView(act.label(Rec.whenText(r.start, r.end), 13f, Col.MUTED), lp(WRAP, WRAP).apply { rightMargin = dp(10) })
            if (r.seriesId != null) l1.addView(badge("◎ SERIES", Col.TEXT, Col.SURF2), lp(WRAP, WRAP))
            col.addView(l1, lp(MATCH, WRAP))
            val t = act.label(r.title, 18f, Col.TEXT, true)
            t.isSingleLine = true; t.ellipsize = TextUtils.TruncateAt.END
            col.addView(t, lp(MATCH, WRAP).apply { topMargin = dp(4) })
            col.addView(act.label("Records ${Epg.hm(r.start - 120_000L)}–${Epg.hm(r.end + 300_000L)} (2 min early, 5 min late)", 13f, Col.MUTED),
                lp(MATCH, WRAP).apply { topMargin = dp(3) })
            row.addView(col, lp(0, WRAP, 1f))
            row.setOnClickListener { schedMenu(r) }
            row.setOnKeyListener { _, code, ev -> if (ev.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_RIGHT) { schedMenu(r); true } else false }
            list.addView(row, lp(MATCH, WRAP).apply { bottomMargin = dp(8) })
        }
        empty.text = if (sched.isEmpty()) "Nothing planned. In the TV guide (Left while watching), press OK on a programme to record it." else ""
    }

    private fun schedMenu(r: RecItem) {
        val choices = arrayListOf(Choice("✕  Cancel this recording", danger = true) {
            Rec.cancel(r.id) { ok, _ -> act.toast(if (ok) "Cancelled: ${r.title}" else "Could not cancel it") }
        })
        val ch = act.allChannels().firstOrNull { it.id == r.ch }
        if (ch != null) choices.add(Choice("●  Watch ${ch.name} live") { act.closeRecordings(); act.playChannel(ch) })
        choices.add(Choice("Close") {})
        act.choice.show("${act.channelName(r.ch)}  ·  ${Rec.whenText(r.start, r.end)}", r.title, "", choices, side = true)
    }

    // ---------- Series ----------
    private fun buildSeries() {
        for (s in Rec.series) {
            val row = rowShell()
            val col = act.vbox()
            col.addView(act.label(act.channelName(s.ch).uppercase(), 13f, Col.CORAL, true), lp(MATCH, WRAP))
            val t = act.label("◎  ${s.title}", 18f, Col.TEXT, true)
            t.isSingleLine = true; t.ellipsize = TextUtils.TruncateAt.END
            col.addView(t, lp(MATCH, WRAP).apply { topMargin = dp(4) })
            col.addView(act.label("${s.count} recorded  ·  ${s.upcoming} coming up", 13f, Col.MUTED), lp(MATCH, WRAP).apply { topMargin = dp(3) })
            row.addView(col, lp(0, WRAP, 1f))
            row.setOnClickListener { seriesMenu(s) }
            row.setOnKeyListener { _, code, ev -> if (ev.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_RIGHT) { seriesMenu(s); true } else false }
            list.addView(row, lp(MATCH, WRAP).apply { bottomMargin = dp(8) })
        }
        empty.text = if (Rec.series.isEmpty()) "No series yet. Choose \"Record every episode\" on a programme." else ""
    }

    private fun seriesMenu(s: SeriesRule) {
        act.choice.show("Series", s.title, act.channelName(s.ch), listOf(
            Choice("Stop this series", "Keeps the episodes already recorded") {
                Rec.delSeries(s.id, false) { ok, _ -> act.toast(if (ok) "Series stopped: ${s.title}" else "Could not stop it") }
            },
            Choice("Stop and delete its recordings", danger = true) {
                act.choice.show("Delete series", "Delete all recorded episodes of \"${s.title}\"?", "It can't be undone.", listOf(
                    Choice("No, keep them") {},
                    Choice("Yes, delete them", danger = true) {
                        Rec.delSeries(s.id, true) { ok, _ -> act.toast(if (ok) "Series and its recordings deleted" else "Could not delete") }
                    }))
            },
            Choice("Close") {}), side = true)
    }
}
