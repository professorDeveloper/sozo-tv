package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.data.extensions.ExtEpisode
import com.saikou.sozo_tv.domain.player.EpisodeMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeMatchTest {
    private fun ep(number: Int, label: String = "Episode $number", season: Int? = null) =
        ExtEpisode(number, label, "ref-$season-$number", null, season, null, null, null)

    private val twoSeasons = listOf(
        ep(1, "S1E1", 1), ep(2, "S1E2", 1), ep(3, "S1E3", 1), ep(1, "S2E1", 2), ep(2, "S2E2", 2),
    )

    @Test fun `seasons that start again are counted through, as the phone counts them`() {
        assertEquals(listOf(1, 2, 3, 4, 5), EpisodeMatch.runNumbers(twoSeasons))
        val mixed = listOf(ep(1, season = 2), ep(1, season = 0), ep(1, season = 1), ep(1, season = null))
        assertEquals(listOf(2, 3, 1, 4), EpisodeMatch.runNumbers(mixed))
    }

    @Test fun `the source's own numbers stay when they are already unique`() {
        assertEquals(listOf(12, 13), EpisodeMatch.runNumbers(listOf(ep(12, season = 1), ep(13, season = 2))))
        assertEquals(listOf(0, 2, 5), EpisodeMatch.runNumbers(listOf(ep(0), ep(2), ep(5))))
        assertEquals(listOf(3, 3), EpisodeMatch.runNumbers(listOf(ep(3, season = 1), ep(3, season = 1))))
    }

    @Test fun `labels tell seasons apart and a bare number tells nothing`() {
        assertFalse(EpisodeMatch.sameEpisode("S1E1", "S2E1"))
        assertFalse(EpisodeMatch.sameEpisode("Pilot", "New Beginning"))
        assertTrue(EpisodeMatch.sameEpisode("S2E1", "S2E1 · Pilot"))
        assertTrue(EpisodeMatch.sameEpisode("Episode 5", "The Fall"))
        assertTrue(EpisodeMatch.sameEpisode("5-qism", "Pilot"))
        assertTrue(EpisodeMatch.sameEpisode(null, "Pilot"))
        assertTrue(EpisodeMatch.sameEpisode(" pilot ", "Pilot"))
    }

    @Test fun `a row is found by the number the phone counts to`() {
        assertEquals(3, EpisodeMatch.find(twoSeasons, 4, "S2E1", 3))
        assertEquals(3, EpisodeMatch.find(twoSeasons, 4, null, null))
    }

    @Test fun `an older phone's second season does not open the first`() {
        assertEquals(3, EpisodeMatch.find(twoSeasons, 1, "S2E1", 0))
        val unnamed = twoSeasons.map { it.copy(label = "Episode ${it.episode}") }
        assertEquals(3, EpisodeMatch.find(unnamed, 1, "Episode 1", 3))
        assertEquals(0, EpisodeMatch.find(unnamed, 1, "Episode 1", 0))
    }

    @Test fun `a renamed episode is still found and a missing one is not guessed`() {
        assertEquals(1, EpisodeMatch.find(listOf(ep(1, "Pilot"), ep(2, "The Fall (HD)")), 2, "The Fall", 1))
        assertEquals(2, EpisodeMatch.find(listOf(ep(1, "Pilot"), ep(2, "Recap"), ep(3, "The Fall")), 2, "The Fall", 1))
        assertNull(EpisodeMatch.find(twoSeasons, 2, "S3E2", 1))
        assertNull(EpisodeMatch.find(twoSeasons, 9, "S3E4", 8))
        assertNull(EpisodeMatch.find(emptyList(), 1, null, 0))
    }
}
