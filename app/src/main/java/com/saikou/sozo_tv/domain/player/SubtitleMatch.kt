package com.saikou.sozo_tv.domain.player

import kotlin.math.abs

/** Picks the title the subtitles are for out of what a film index answers. */
object SubtitleMatch {

    data class Entry(val id: String, val name: String?, val year: Int?)

    /**
     * The index puts another film of the same name first, and answers a name it does not know with
     * other titles, so the year decides where the source gives one. [typed]: the viewer wrote the
     * name, who then knows better than a year does.
     */
    fun pick(entries: List<Entry>, title: String, year: Int?, season: Int?, typed: Boolean): String? {
        if (year == null) return entries.firstOrNull()?.id
        val fits = entries.filter { entry ->
            val made = entry.year ?: return@filter false
            // Sources give a later season its own year.
            abs(made - year) <= YEAR_GAP || season != null && made < year && sameShow(entry.name, title)
        }
        val exact = fits.firstOrNull { it.year == year }.takeIf { season == null || season <= 1 }
        return (exact ?: fits.firstOrNull() ?: entries.firstOrNull().takeIf { typed })?.id
    }

    private fun sameShow(name: String?, title: String): Boolean {
        val show = plain(name.orEmpty())
        val asked = plain(title)
        return show.isNotEmpty() && (asked == show || SeasonNumber.of(title) != null && asked.startsWith(show))
    }

    private fun plain(name: String) = name.lowercase().filter(Char::isLetterOrDigit)

    private const val YEAR_GAP = 1
}
