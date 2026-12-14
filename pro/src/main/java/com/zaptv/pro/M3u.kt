package com.zaptv.pro

/** Parses an M3U playlist into channels. */
object M3u {
    private val reName = Regex("tvg-name=\"([^\"]*)\"")
    private val reGroup = Regex("group-title=\"([^\"]*)\"")
    private val reLogo = Regex("tvg-logo=\"([^\"]*)\"")
    private val reLive = Regex("/live/([^/]+)/")

    fun parse(text: String): List<Channel> {
        val out = ArrayList<Channel>()
        val lines = text.split("\n")
        var name = ""
        var group = ""
        var logo = ""
        var num = 0
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF")) {
                val comma = line.lastIndexOf(',')
                name = if (comma >= 0) line.substring(comma + 1).trim() else ""
                val tn = reName.find(line)?.groupValues?.get(1)
                if (!tn.isNullOrBlank()) name = tn
                group = reGroup.find(line)?.groupValues?.get(1) ?: ""
                logo = reLogo.find(line)?.groupValues?.get(1) ?: ""
            } else if (!line.startsWith("#")) {
                num += 1
                val id = reLive.find(line)?.groupValues?.get(1) ?: num.toString()
                out.add(Channel(id = id, name = name.ifBlank { "Channel $num" }, url = line, group = group, logo = logo, number = num))
                name = ""; group = ""; logo = ""
            }
        }
        return out
    }
}
