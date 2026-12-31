package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.domain.player.EpisodePlace
import com.saikou.sozo_tv.parser.models.Data
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodePlaceTest {

    private fun ep(number: Int?, title: String? = null, season: Int = 0) =
        Data(episode = number, title = title, season = season)

    private fun places(vararg data: Data) =
        EpisodePlace.of(data.toList()).map { it.season to it.episode }

    @Test
    fun `the label wins over a number that runs through the whole show`() {
        assertEquals(
            listOf(1 to 8, 2 to 1),
            places(ep(8, "S1E8 · Finale", 1), ep(9, "S2E1 · Again", 2)),
        )
    }

    @Test
    fun `numbers that start again each season stay as they are`() {
        assertEquals(
            listOf(1 to 1, 1 to 2, 2 to 1, 2 to 2),
            places(ep(1, season = 1), ep(2, season = 1), ep(1, season = 2), ep(2, season = 2)),
        )
    }

    @Test
    fun `running numbers without a label are counted from their season`() {
        assertEquals(
            listOf(1 to 1, 1 to 2, 2 to 1, 3 to 1),
            places(ep(1, season = 1), ep(2, season = 1), ep(3, season = 2), ep(4, season = 3)),
        )
    }

    @Test
    fun `a page that opens in a later season is not renumbered`() {
        assertEquals(listOf(4 to 12, 4 to 13), places(ep(12, season = 4), ep(13, season = 4)))
    }

    @Test
    fun `an unknown season stays unknown`() {
        assertEquals(listOf(null to 5, null to null), places(ep(5, "Episode 5"), ep(null, "Movie")))
    }

    @Test
    fun `one season is not worth naming`() {
        assertFalse(EpisodePlace.hasSeasons(EpisodePlace.of(listOf(ep(1, season = 1), ep(2, season = 1)))))
        assertTrue(EpisodePlace.hasSeasons(EpisodePlace.of(listOf(ep(1, season = 1), ep(1, season = 2)))))
    }
}
