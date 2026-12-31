package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.domain.player.EpisodeSpot
import com.saikou.sozo_tv.parser.models.Data
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeSpotTest {

    private val episodes = listOf("a", "b", "c").map { Data(session = it) }

    private fun watched(session: String, page: Int?, index: Int, at: Long) = WatchHistoryEntity(
        session, "", "", "", null, null, null, null, null, null, page, null, "", 100, 10,
        watchedAt = at, epIndex = index,
    )

    @Test
    fun `the viewer lands on the episode the player ended on, in its part`() {
        val opened = EpisodeSpot(0, "a", 98)
        assertEquals(EpisodeSpot(1, "c", 2), EpisodeSpot.of(watched("c", 2, 2, at = 20), opened, openedAt = 10))
    }

    @Test
    fun `an episode that never played is still where the viewer was`() {
        val opened = EpisodeSpot(0, "b", 1)
        assertEquals(opened, EpisodeSpot.of(watched("a", 1, 0, at = 5), opened, openedAt = 10))
        assertEquals(opened, EpisodeSpot.of(null, opened, openedAt = 10))
    }

    @Test
    fun `a first visit goes to the episode watched last, or nowhere`() {
        assertEquals(EpisodeSpot(0, "b", 1), EpisodeSpot.of(watched("b", null, 1, at = 5), null, 0))
        assertEquals(0, EpisodeSpot.of(watched("b", -1, 1, at = 5), null, 0)?.part)
        assertNull(EpisodeSpot.of(null, null, 0))
    }

    @Test
    fun `the reference finds the episode after the list changed`() {
        assertEquals(2, EpisodeSpot(0, "c", 0).indexIn(episodes))
        assertEquals(1, EpisodeSpot(0, "gone", 1).indexIn(episodes))
        assertEquals(0, EpisodeSpot(0, "gone", 7).indexIn(episodes))
        assertEquals(0, EpisodeSpot(0, null, -1).indexIn(episodes))
    }
}
