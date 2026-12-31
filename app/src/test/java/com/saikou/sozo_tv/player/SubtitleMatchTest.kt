package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.domain.player.SubtitleMatch
import com.saikou.sozo_tv.domain.player.SubtitleMatch.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleMatchTest {
    private val lions = listOf(
        Entry("tt0110357", "The Lion King", 1994),
        Entry("tt6105098", "The Lion King", 2019),
        Entry("tt13186482", "Mufasa: The Lion King", 2024),
    )

    private fun pick(
        entries: List<Entry>, title: String, year: Int?, season: Int? = null, typed: Boolean = false,
    ) = SubtitleMatch.pick(entries, title, year, season, typed)

    @Test
    fun `a remake gets its own subtitles`() {
        assertEquals("tt6105098", pick(lions, "The Lion King", 2019))
        assertEquals("tt0110357", pick(lions, "The Lion King", 1994))
    }

    @Test
    fun `without a year the first answer stands`() {
        assertEquals("tt0110357", pick(lions, "The Lion King", null))
        assertNull(pick(emptyList(), "The Lion King", null))
    }

    @Test
    fun `a film dated a year apart still counts`() {
        assertEquals("tt6105098", pick(lions, "The Lion King", 2020))
    }

    @Test
    fun `a name the index does not know brings nothing`() {
        assertNull(pick(lions, "Sher qirol", 2008))
    }

    @Test
    fun `a name the viewer typed is trusted over the year`() {
        assertEquals("tt0110357", pick(lions, "lion king", 2008, typed = true))
        assertEquals("tt6105098", pick(lions, "lion king", 2019, typed = true))
    }

    @Test
    fun `a later season dated by itself finds its show`() {
        val shows = listOf(Entry("tt1", "The Bad Guys", 2009), Entry("tt0903747", "Breaking Bad", 2008))
        assertEquals("tt0903747", pick(shows, "Breaking Bad", 2013, season = 5))
        assertEquals("tt0903747", pick(shows, "Breaking Bad Season 5", 2013, season = 5))
        assertNull(pick(shows, "Breaking Bad", 2013))
    }
}
