package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.data.extensions.ExtEpisode
import com.saikou.sozo_tv.parser.models.Data

/**
 * Where an episode stands: its season, and its number inside that season.
 *
 * Sources disagree on [Data.episode]. Some start again at 1 every season, some
 * count through the whole show and name the season only in the label ("S2E1"
 * numbered 9). Anything shown to a viewer or sent to a subtitle search needs
 * the pair, never the raw number.
 */
data class EpisodePlace(val season: Int?, val episode: Int?) {

    companion object {
        private val LABEL = Regex("""\bS\s*(\d{1,3})\s*[.\-_ ]?\s*E\s*(\d{1,4})\b""", RegexOption.IGNORE_CASE)

        fun of(episodes: List<Data>): List<EpisodePlace> {
            val offsets = seasonOffsets(episodes)
            return episodes.map { it.place ?: place(it, offsets) }
        }

        /**
         * The places of a whole show, or null when it has a single season. One page of it cannot
         * tell how many seasons there are, or where the season it opens in began.
         */
        fun ofShow(episodes: List<ExtEpisode>): List<EpisodePlace>? =
            of(episodes.map { Data(episode = it.episode, title = it.label, season = it.season ?: 0) })
                .takeIf(::hasSeasons)

        /** More than one season in the list, so a bare number is ambiguous. */
        fun hasSeasons(places: List<EpisodePlace>): Boolean =
            places.mapNotNull { it.season }.distinct().size > 1

        private fun place(data: Data, offsets: Map<Int, Int>): EpisodePlace {
            named(data)?.let { return it }
            val season = seasonOf(data)
            val number = data.episode?.takeIf { it > 0 }
            return EpisodePlace(season, number?.minus(offsets[season] ?: 0))
        }

        private fun named(data: Data): EpisodePlace? {
            val match = data.title?.let(LABEL::find) ?: return null
            val season = match.groupValues[1].toInt().takeIf { it > 0 } ?: return null
            return EpisodePlace(season, match.groupValues[2].toInt())
        }

        private fun seasonOf(data: Data): Int? =
            data.season.takeIf { it > 0 } ?: SeasonNumber.of(data.title)

        /** What to take off a number that runs on from the season before it. */
        private fun seasonOffsets(episodes: List<Data>): Map<Int, Int> {
            val bySeason = episodes.filter { named(it) == null }
                .mapNotNull { data -> seasonOf(data)?.let { s -> data.episode?.takeIf { it > 0 }?.let { s to it } } }
                .groupBy({ it.first }, { it.second })
                .toSortedMap()
            var last = 0
            return buildMap {
                bySeason.forEach { (season, numbers) ->
                    if (last > 0 && numbers.min() == last + 1) put(season, last)
                    last = numbers.max()
                }
            }
        }
    }
}
