package com.saikou.sozo_tv.domain.update

/** The note of a release: a line on what it is about, then one point for each change. */
data class ReleaseNote(val tagline: String, val points: List<Point>) {

    data class Point(val lead: String, val rest: String)

    companion object {
        private val BULLET = Regex("""^\s*[-*•]\s+(.*)$""")
        private val LEAD = Regex("""^\*\*(.+?)\*\*\s*(.*)$""")
        private val OTHER_MARKUP = Regex("""^\s*(?:#|>|\||```|\d+[.)]\s)|<[a-zA-Z/][^>]*>|!?\[[^]]*]\(|\|\|""")

        /** Null when [text] is written some other way; a note may be cut off in its last point. */
        fun parse(text: String?): ReleaseNote? {
            val lines = text.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.any { OTHER_MARKUP.containsMatchIn(it) }) return null
            val first = lines.indexOfFirst { BULLET.matches(it) }
            if (first < 0) return null
            val points = mutableListOf<Point>()
            for (line in lines.drop(first)) {
                val bullet = BULLET.find(line)?.groupValues?.get(1)
                if (bullet != null) points += point(bullet)
                else points += points.removeAt(points.lastIndex).let { it.copy(rest = "${it.rest} ${plain(line)}".trim()) }
            }
            return ReleaseNote(lines.take(first).joinToString(" ") { plain(it) }, points.filter { it.lead.isNotEmpty() || it.rest.isNotEmpty() })
        }

        private fun point(text: String): Point {
            val (lead, rest) = LEAD.find(text)?.destructured ?: return Point("", plain(text))
            return Point(plain(lead), plain(rest))
        }

        private fun plain(text: String): String = text.replace("**", "").replace("`", "").trim()
    }
}
