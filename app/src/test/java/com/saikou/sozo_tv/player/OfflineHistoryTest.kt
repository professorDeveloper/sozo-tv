package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.domain.player.OfflineHistory
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineHistoryTest {

    private class Store : WatchHistoryRepository {
        val rows = mutableMapOf<String, WatchHistoryEntity>()
        override suspend fun addHistory(history: WatchHistoryEntity) { rows[history.session] = history }
        override suspend fun removeHistory(videoUrl: String) { rows.remove(videoUrl) }
        override suspend fun isWatched(id: String) = id in rows
        override suspend fun getAllHistory() = rows.values.toList()
        override suspend fun getWatchHistoryByVideoUrl(videoUrl: String) = rows[videoUrl]
        override suspend fun getWatchHistoryById(id: String) = rows[id]
        override suspend fun clearAllHistory() { rows.clear() }
    }

    private val episode = WatchHistoryEntity(
        "ref", "Pilot — Episode 1", "Show", "", "", "show", "", "", "", 0.0, 1, "", "", 0, 0, 0,
        isSeries = true, epIndex = 0, providerId = "sv:p", episodeNumber = 1,
    )
    private val store = Store()
    private val offline = OfflineHistory(store, episode)

    @Test
    fun `it goes on where the episode was left online`() = runBlocking {
        assertEquals(0L, offline.startAt())
        store.addHistory(episode.copy(lastPosition = 754_000, totalDuration = 1_440_000, watchedAt = 5))
        assertEquals(754_000L, offline.startAt())
    }

    @Test
    fun `what is watched offline is the same row online`() = runBlocking {
        store.addHistory(episode.copy(title = "Newer title", lastPosition = 1_000, totalDuration = 1_440_000, watchedAt = 5))
        offline.save(60_000, -1, 9)
        assertEquals(
            listOf(episode.copy(title = "Newer title", lastPosition = 60_000, totalDuration = 1_440_000, watchedAt = 9)),
            store.getAllHistory(),
        )
    }

    @Test
    fun `a finished or forgotten episode starts from the beginning`() = runBlocking {
        offline.save(1_430_000, 1_440_000, 9)
        assertEquals(0L, offline.startAt())
        offline.save(60_000, 1_440_000, 10)
        store.clearAllHistory()
        assertEquals(0L, offline.startAt())
    }
}
