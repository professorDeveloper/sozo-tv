package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.parser.models.Data

/** An episode in the list: its [part] from 0, and its reference and [index] inside that part. */
data class EpisodeSpot(val part: Int, val session: String?, val index: Int) {

    /** The reference decides; the index only stands in when the source has issued a new one. */
    fun indexIn(episodes: List<Data>): Int {
        val found = episodes.indexOfFirst { session != null && it.session == session }
        return if (found >= 0) found else index.takeIf { it in episodes.indices } ?: 0
    }

    companion object {
        /**
         * Where a viewer of this title belongs: on the episode [watched] last. The one [opened]
         * from this screen counts instead when nothing was saved since, as when it never played.
         */
        fun of(watched: WatchHistoryEntity?, opened: EpisodeSpot?, openedAt: Long): EpisodeSpot? {
            if (watched == null || (opened != null && watched.watchedAt < openedAt)) return opened
            val part = (watched.page ?: 1).coerceAtLeast(1) - 1
            return EpisodeSpot(part, watched.session, watched.epIndex)
        }
    }
}
