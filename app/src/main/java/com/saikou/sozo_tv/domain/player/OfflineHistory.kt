package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository

/** A downloaded [episode] is the one that plays online, so both keep one history row. */
class OfflineHistory(private val store: WatchHistoryRepository, private val episode: WatchHistoryEntity) {

    /** The viewer may have gone on online, or on the phone, since the download was last open. */
    suspend fun startAt(): Long = row().let { AutoAdvance.resumePosition(it.lastPosition, it.totalDuration) }

    suspend fun save(positionMs: Long, durationMs: Long, nowMs: Long) {
        val row = row()
        store.addHistory(
            row.copy(
                lastPosition = positionMs,
                totalDuration = durationMs.takeIf { it > 0 } ?: row.totalDuration,
                watchedAt = nowMs,
            )
        )
    }

    private suspend fun row() = store.getWatchHistoryById(episode.session) ?: episode
}
