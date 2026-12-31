package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.parser.models.Data

/** Finds and names an episode in a freshly loaded list, whose order may have changed since. */
object EpisodeLookup {

    /** Between the episode's own label and its number in a saved title, in every language. */
    private const val TITLE_SEPARATOR = " — "

    private val NUMBER = Regex("""\d+""")

    /**
     * Where the episode [reference] stands in [episodes], or -1 when it is not there. [savedTitle]
     * is the title of its history row. Without a row, or without a reference to look for, the
     * position is all there is.
     */
    fun indexOf(episodes: List<Data>, savedIndex: Int, reference: String, savedTitle: String?): Int {
        if (episodes.getOrNull(savedIndex)?.session == reference) return savedIndex
        episodes.indexOfFirst { it.session == reference }.let { if (it >= 0) return it }
        val position = if (savedIndex in episodes.indices) savedIndex else -1
        if (savedTitle == null || reference.isBlank()) return position
        val matches = episodeOf(savedTitle)?.let { matching(episodes, it) }.orEmpty()
        return matches.singleOrNull() ?: position.takeIf { it in matches } ?: -1
    }

    /** The number a history row was saved with, for an episode its list no longer has. */
    fun savedNumber(title: String?): Int? = title?.let(::episodeOf)?.episode

    /** Season and number, when the show has seasons and the plain number would not say which. */
    fun seasonPlace(episodes: List<Data>, index: Int): EpisodePlace? {
        val places = EpisodePlace.of(episodes)
        val place = places.getOrNull(index)?.takeIf { it.season != null && it.episode != null } ?: return null
        // One 100-episode part can lie inside a single season; a later one still tells.
        return place.takeIf { EpisodePlace.hasSeasons(places) || (it.season ?: 1) > 1 }
    }

    /** The label a history row keeps: with the season, when there are several and it is missing. */
    fun savedLabel(episodes: List<Data>, index: Int): String? {
        val title = episodes.getOrNull(index)?.title
        val place = seasonPlace(episodes, index) ?: return title
        if (SeasonNumber.of(title) != null) return title
        return listOfNotNull("S${place.season}E${place.episode}", title).joinToString(" · ")
    }

    /**
     * What an online subtitle search or a watch party is told. [number] is the plain number shown
     * for the episode, for lists that say nothing better.
     */
    fun searchPlace(episodes: List<Data>, index: Int, showName: String, number: Int): EpisodePlace {
        val place = EpisodePlace.of(episodes).getOrNull(index)
        return EpisodePlace(place?.season ?: SeasonNumber.of(showName), place?.episode ?: number)
    }

    private fun episodeOf(title: String): Data? {
        val number = title.substringAfterLast(TITLE_SEPARATOR, "").let(NUMBER::find)?.value?.toIntOrNull()
        return number?.let { Data(title = title.substringBeforeLast(TITLE_SEPARATOR), episode = it) }
    }

    private fun matching(episodes: List<Data>, saved: Data): List<Int> {
        val want = EpisodePlace.of(listOf(saved)).single()
        val places = EpisodePlace.of(episodes)
        val byPlace = if (want.season == null) emptyList() else episodes.indices.filter { places[it] == want }
        // The plain number may name another season's episode, so it only speaks where no season does.
        return byPlace.ifEmpty {
            episodes.indices.filter {
                episodes[it].episode == saved.episode && (want.season == null || places[it].season == null)
            }
        }
    }
}
