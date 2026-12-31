package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.domain.player.EpisodeLookup
import com.saikou.sozo_tv.domain.player.EpisodePlace
import com.saikou.sozo_tv.parser.models.Data
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeLookupTest {

    private fun ep(ref: String, number: Int, title: String = "Episode $number", season: Int = 0) =
        Data(session = ref, episode = number, title = title, season = season)

    private val plain = listOf(ep("r1", 1), ep("r2", 2), ep("r3", 3))

    /** Eight episodes, then a second season that starts its numbers over. */
    private val seasons = (1..8).map { ep("a$it", it, "Part $it", 1) } +
        (1..8).map { ep("b$it", it, "Part $it", 2) }

    @Test
    fun `the position is right while it still holds the reference`() {
        assertEquals(1, EpisodeLookup.indexOf(plain, 1, "r2", "Episode 2 — Episode 2"))
    }

    @Test
    fun `a list that grew at the front is searched by reference`() {
        val grown = listOf(ep("r0", 0, "Prologue")) + plain
        assertEquals(2, EpisodeLookup.indexOf(grown, 1, "r2", "Episode 2 — Episode 2"))
    }

    @Test
    fun `a reissued reference is found by the saved number, in any language`() {
        val reissued = listOf(ep("n1", 1), ep("n2", 2), ep("n3", 3))
        assertEquals(2, EpisodeLookup.indexOf(reissued, 0, "r3", "Finale — серия 3"))
        assertEquals(2, EpisodeLookup.indexOf(reissued, 0, "r3", "Finale — 3. bölüm"))
    }

    @Test
    fun `a saved season decides between two episodes with one number`() {
        assertEquals(8, EpisodeLookup.indexOf(seasons, 0, "old", "S2E1 · Part 1 — Episode 1"))
    }

    @Test
    fun `without a season the position decides, and nothing is guessed`() {
        assertEquals(8, EpisodeLookup.indexOf(seasons, 8, "old", "Part 1 — Episode 1"))
        assertEquals(-1, EpisodeLookup.indexOf(seasons, 3, "old", "Part 1 — Episode 1"))
    }

    @Test
    fun `another season's episode is no stand-in for one that is gone`() {
        val first = seasons.take(8)
        assertEquals(-1, EpisodeLookup.indexOf(first, 0, "old", "S2E1 · Part 1 — Episode 1"))
    }

    @Test
    fun `an episode the source dropped is not replaced by its neighbour`() {
        assertEquals(-1, EpisodeLookup.indexOf(plain, 1, "old", "Episode 9 — Episode 9"))
    }

    @Test
    fun `a position just picked from the list needs no history row`() {
        assertEquals(1, EpisodeLookup.indexOf(plain, 1, "volatile", null))
        assertEquals(1, EpisodeLookup.indexOf(plain, 1, "", "Some show"))
        assertEquals(-1, EpisodeLookup.indexOf(plain, 7, "volatile", null))
    }

    @Test
    fun `a dropped episode still knows its number`() {
        assertEquals(9, EpisodeLookup.savedNumber("Pilot 2 — 9-qism"))
        assertNull(EpisodeLookup.savedNumber("Some film"))
    }

    @Test
    fun `S2E1 is searched as S2E1`() {
        assertEquals(EpisodePlace(2, 1), EpisodeLookup.searchPlace(seasons, 8, "Show", 1))
        val running = (1..8).map { ep("a$it", it, "S1E$it") } + (9..16).map { ep("b$it", it, "S2E${it - 8}") }
        assertEquals(EpisodePlace(2, 1), EpisodeLookup.searchPlace(running, 8, "Show", 9))
    }

    @Test
    fun `a season named only in the show's title is still used`() {
        assertEquals(EpisodePlace(3, 2), EpisodeLookup.searchPlace(plain, 1, "Show Season 3", 2))
        assertEquals(EpisodePlace(null, 2), EpisodeLookup.searchPlace(plain, 1, "Show", 2))
    }

    @Test
    fun `the season is shown only when it says something`() {
        assertEquals(EpisodePlace(2, 1), EpisodeLookup.seasonPlace(seasons, 8))
        assertNull(EpisodeLookup.seasonPlace(plain, 1))
        assertNull(EpisodeLookup.seasonPlace(seasons.take(8), 1))
        assertEquals("a part inside season 2", EpisodePlace(2, 3), EpisodeLookup.seasonPlace(seasons.drop(8), 2))
        assertNull(EpisodeLookup.seasonPlace(seasons, -1))
    }

    @Test
    fun `a history row keeps the season its label lacks`() {
        assertEquals("S2E1 · Part 1", EpisodeLookup.savedLabel(seasons, 8))
        assertEquals("Episode 2", EpisodeLookup.savedLabel(plain, 1))
        val named = listOf(ep("a", 1, "S1E1 Pilot"), ep("b", 1, "S2E1 Return"))
        assertEquals("S2E1 Return", EpisodeLookup.savedLabel(named, 1))
    }

    @Test
    fun `what a row saves is what finds it again`() {
        val title = EpisodeLookup.savedLabel(seasons, 11) + " — Episode 4"
        val reissued = seasons.map { it.copy(session = "new-" + it.session) }
        assertEquals(11, EpisodeLookup.indexOf(reissued, 0, "b4", title))
    }
}
