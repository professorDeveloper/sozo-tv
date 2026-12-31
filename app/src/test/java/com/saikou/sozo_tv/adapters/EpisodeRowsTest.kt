package com.saikou.sozo_tv.adapters

import com.saikou.sozo_tv.domain.player.EpisodePlace
import com.saikou.sozo_tv.parser.models.Data
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeRowsTest {
    private fun ep(number: Int, season: Int = 1) =
        Data(session = "s$season-$number", episode = number, season = season, place = EpisodePlace(season, number))

    @Test fun `the same list again changes no row`() {
        val list = listOf(ep(1), ep(2), ep(1, 2))
        episodeRows(list).zip(episodeRows(list)).forEach { (old, new) ->
            assertTrue(EpisodeRowDiff.areItemsTheSame(old, new) && EpisodeRowDiff.areContentsTheSame(old, new))
        }
    }

    @Test fun `episode one of two seasons are two rows`() {
        val (first, second) = episodeRows(listOf(ep(1, 1), ep(1, 2)))
        assertFalse(EpisodeRowDiff.areItemsTheSame(first, second))
    }

    @Test fun `a row whose name changed is drawn again`() {
        val old = episodeRows(listOf(Data(session = "a", episode = 1))).single()
        val new = episodeRows(listOf(Data(session = "a", episode = 1, place = EpisodePlace(2, 1)))).single()
        assertTrue(EpisodeRowDiff.areItemsTheSame(old, new))
        assertFalse(EpisodeRowDiff.areContentsTheSame(old, new))
    }
}
