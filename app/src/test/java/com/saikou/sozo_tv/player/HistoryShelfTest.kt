package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.domain.player.EpisodePlace
import com.saikou.sozo_tv.domain.player.HistoryShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryShelfTest {

    private val show = "sv:vidapi\u0001https://v.test/tv/1"

    private fun row(
        session: String,
        title: String = "Pilot — Episode 1",
        link: String? = show,
        index: Int = 0,
        page: Int = 1,
        at: Long = 0,
        series: Boolean = true,
        provider: String = "sv:vidapi",
        name: String = "Show",
    ) = WatchHistoryEntity(
        session = session, title = title, mediaName = name, image = "", categoryProperty = "", categoryid = link,
        country = "", description = "", language = "", rating = 0.0, page = page, release_year = "", videoUrl = "",
        totalDuration = 1000, lastPosition = 10, watchedAt = at, epIndex = index, isSeries = series,
        providerId = provider,
    )

    private fun placeOf(row: WatchHistoryEntity) = HistoryShelf.all(listOf(row)).single().place

    @Test
    fun `a show is one card with the episode watched last`() {
        val cards = HistoryShelf.titles(
            listOf(
                row("e1", at = 1), row("e3", at = 5), row("e2", at = 3),
                row("other", link = "sv:vidapi\u0001https://v.test/tv/2", at = 4),
            )
        )
        assertEquals(listOf("e3", "other"), cards.map { it.row.session })
    }

    @Test
    fun `films stay apart from each other`() {
        val films = listOf(
            row("a", link = "sv:p\u0001/a", series = false, at = 1),
            row("b", link = "sv:p\u0001/b", series = false, at = 2),
        )
        assertEquals(listOf("b", "a"), HistoryShelf.titles(films).map { it.row.session })
    }

    @Test
    fun `films and anime are one history`() {
        val rows = listOf(
            row("film", link = "sv:p\u0001/a", series = false, at = 1).copy(isAnime = false),
            row("anime", link = "an:1\u0001/b", at = 2).copy(isAnime = true),
        )
        assertEquals(listOf("anime", "film"), HistoryShelf.titles(rows).map { it.row.session })
    }

    @Test
    fun `rows without a title link are never merged`() {
        val rows = listOf(row("a", link = null, at = 1), row("b", link = "", at = 2))
        assertEquals(2, HistoryShelf.titles(rows).size)
    }

    @Test
    fun `a row synced from another device belongs to the same show`() {
        val rows = listOf(row("here", at = 1), row("phone", link = "https://v.test/tv/1", provider = "vidapi", at = 2))
        assertEquals(listOf("phone"), HistoryShelf.titles(rows).map { it.row.session })
    }

    @Test
    fun `the full list keeps every episode, newest first`() {
        val rows = listOf(row("e1", at = 1), row("e2", at = 2), row("e3", at = 3))
        assertEquals(listOf("e3", "e2", "e1"), HistoryShelf.all(rows).map { it.row.session })
    }

    @Test
    fun `episode 101 is not episode 1`() {
        assertEquals(EpisodePlace(null, 101), placeOf(row("x", "Pilot — Episode 101", index = 0, page = 2)))
        assertEquals(EpisodePlace(null, 101), placeOf(row("x", "Pilot", index = 0, page = 2)))
    }

    @Test
    fun `the card shows the number of the episode, not its position`() {
        assertEquals(EpisodePlace(null, 12), placeOf(row("x", "Pilot — Episode 12", index = 3)))
        listOf("Pilot — 12-qism", "Pilot — серия 12", "Pilot — 12. bölüm", "Pilot — épisode 12").forEach {
            assertEquals(it, EpisodePlace(null, 12), placeOf(row("x", it, index = 3)))
        }
    }

    @Test
    fun `a number in the name of the show is not an episode`() {
        assertEquals(EpisodePlace(null, 4), placeOf(row("x", "Blade Runner — Part 2", index = 3, name = "Blade Runner — Part 2")))
        assertEquals(EpisodePlace(null, 4), placeOf(row("x", "Runner — 2049", index = 3)))
    }

    @Test
    fun `a later season is named, with the number inside it`() {
        assertEquals(EpisodePlace(2, 1), placeOf(row("x", "S2E1 · Again — Episode 9", index = 8)))
        assertEquals(EpisodePlace(null, 8), placeOf(row("x", "S1E8 · Finale — Episode 8", index = 7)))
    }

    @Test
    fun `season one is named once another season of the show is in the list`() {
        val cards = HistoryShelf.all(
            listOf(
                row("s1", "S1E8 · Finale — Episode 8", index = 7, at = 1),
                row("s2", "S2E1 · Again — Episode 9", index = 8, at = 2),
            )
        )
        assertEquals(listOf(EpisodePlace(2, 1), EpisodePlace(1, 8)), cards.map { it.place })
    }

    @Test
    fun `a film has no episode number`() {
        assertNull(placeOf(row("x", "Movie — Episode 1", series = false)))
    }

    @Test
    fun `a source saved as a bare id is not shown as its name`() {
        assertEquals("AnimePahe", HistoryShelf.sourceName(row("x").copy(currentSourceName = "AnimePahe")))
        assertNull(HistoryShelf.sourceName(row("x").copy(currentSourceName = "5823472389473")))
        assertNull(HistoryShelf.sourceName(row("x").copy(currentSourceName = " ")))
    }

    @Test
    fun `the last watched row is found for this title only`() {
        val rows = listOf(row("e1", at = 1), row("e2", at = 2), row("o", link = "sv:vidapi\u0001/x", at = 9))
        assertEquals("e2", HistoryShelf.lastWatched(rows, show)?.session)
        assertNull(HistoryShelf.lastWatched(rows, "sv:vidapi\u0001/none"))
    }
}
