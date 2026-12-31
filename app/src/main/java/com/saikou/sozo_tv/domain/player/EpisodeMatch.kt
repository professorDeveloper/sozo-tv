package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.data.extensions.ExtEpisode

/** Which episode of a title a saved row is about, when the row comes from the phone or an older list. */
object EpisodeMatch {

    /** "Episode 5", "5-qism", "12": a label that says no more than the number does. */
    private val ONLY_NUMBER = Regex(
        """(?:(?:episode|ep|e|qism|seriya|серия|эпизод|выпуск|bölüm|folge|aflevering|épisode|episodio|episódio|cap[ií]tulo|chapter)?""" +
            """[\s.:#№-]*\d+[\s.:-]*(?:qism|seriya|серия|эпизод|выпуск|bölüm|folge)?)?""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The number the phone files each episode under: the source's own, or its place in season order
     * once two seasons use the same one. The server's key has no season, so the two apps meet only
     * if they count alike. Mirrors EpisodeSeasons.number in the phone app.
     */
    fun runNumbers(episodes: List<ExtEpisode>): List<Int> {
        val own = episodes.map { it.episode }
        if (episodes.mapNotNull { it.season }.distinct().size < 2 || own.distinct().size == own.size) return own
        val numbers = own.toMutableList()
        episodes.indices
            .sortedWith(compareBy({ seasonRank(episodes[it].season) }, { episodes[it].episode }, { it }))
            .forEachIndexed { place, index -> numbers[index] = place + 1 }
        return numbers
    }

    /** Specials after the last season, and what has no season after everything. */
    private fun seasonRank(season: Int?): Int = when (season) {
        null -> Int.MAX_VALUE
        0 -> Int.MAX_VALUE - 1
        else -> season
    }

    /** Whether two labels under one number can be one episode: seasons may share the number. */
    fun sameEpisode(a: String?, b: String?): Boolean {
        val x = telling(a) ?: return true
        val y = telling(b) ?: return true
        if (x == y) return true
        val season = SeasonNumber.of(a) ?: return false
        return season == SeasonNumber.of(b)
    }

    fun allSame(labels: List<String?>): Boolean {
        val first = labels.firstOrNull { telling(it) != null } ?: return true
        return labels.all { sameEpisode(first, it) }
    }

    /** The index in [episodes] of what was saved as [number], [label], at [position] in its list. */
    fun find(episodes: List<ExtEpisode>, number: Int?, label: String?, position: Int?): Int? {
        val run = runNumbers(episodes)
        fun fits(i: Int) = sameEpisode(episodes[i].label, label)
        // An older phone starts every season at 1 again; its position tells which 1 it was.
        if (position in episodes.indices && fits(position!!) &&
            (run[position] == number || episodes[position].episode == number)
        ) return position
        val numbered = run.indices.filter { run[it] == number }
        numbered.firstOrNull(::fits)?.let { return it }
        val wanted = telling(label)
        val named = episodes.indices.filter { wanted != null && telling(episodes[it].label) == wanted }
        (named.singleOrNull() ?: named.firstOrNull { episodes[it].episode == number })?.let { return it }
        // Renamed since, unless the names say these are two seasons.
        val season = SeasonNumber.of(label)
        return numbered.firstOrNull {
            val its = SeasonNumber.of(episodes[it].label) ?: episodes[it].season
            season == null || its == null || season == its
        }
    }

    private fun telling(label: String?): String? =
        label?.trim()?.lowercase()?.takeUnless(ONLY_NUMBER::matches)
}
