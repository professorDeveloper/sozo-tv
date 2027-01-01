package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.data.extensions.ExtEpisode
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import java.util.TreeMap

/**
 * What comes after an episode, worked out from the whole list of its title: the [number] it is
 * counted under and where it stands, or that there is nothing after the [last].
 */
data class Following(val number: Int? = null, val place: EpisodePlace? = null, val last: Boolean = false) {

    companion object {
        /**
         * The number each episode is counted under. Server sources share the phone's; any other is
         * counted by its place in the list, which is what the account is told about it.
         */
        fun numbers(provider: String, episodes: List<ExtEpisode>): List<Int> =
            if (provider.startsWith("sv:")) EpisodeMatch.runNumbers(episodes) else episodes.indices.map { it + 1 }

        /** For each episode the one with the next higher number, whichever way the list is sorted. */
        fun ofShow(
            numbers: List<Int>, episodes: List<ExtEpisode>, places: List<EpisodePlace>?, isSerial: Boolean,
        ): List<Following> {
            val byNumber = TreeMap<Int, Int>()
            numbers.forEachIndexed { index, number -> byNumber.putIfAbsent(number, index) }
            return numbers.map { number ->
                val next = byNumber.higherEntry(number)
                    ?: return@map Following(last = isSerial && numbers.size > 1)
                val place = places?.get(next.value)
                    ?: EpisodePlace(null, episodes[next.value].episode.takeIf { it > 0 } ?: next.key)
                Following(next.key, place)
            }
        }
    }
}

fun WatchHistoryEntity.followedBy(following: Following?): WatchHistoryEntity =
    if (following == null) this else copy(
        nextEpisode = following.number,
        nextSeason = following.place?.season,
        nextInSeason = following.place?.episode,
        isFinale = following.last,
    )
