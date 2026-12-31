package com.saikou.sozo_tv.lists

import com.saikou.sozo_tv.data.extensions.ExtensionContentRegistry.Entry
import com.saikou.sozo_tv.data.local.entity.AnimeBookmark
import com.saikou.sozo_tv.data.repository.OldBookmarks
import org.junit.Assert.*
import org.junit.Test

class OldBookmarksTest {
    private val pages = listOf(
        Entry(1001, "sv:uzmovi", "https://u/dune", false, "dune.jpg", "Dune"),
        Entry(1002, "cs:Plugin", "https://p/naruto", true, "naruto.jpg", "Naruto (2002)"),
        Entry(1535, "sv:kisskh", "https://k/goblin", false, "goblin.jpg", "Goblin"),
    ).associateBy { it.id }

    private fun split(vararg rows: AnimeBookmark) = OldBookmarks.split(rows.toList(), "404.jpg") { pages[it] }

    @Test fun `a bookmark becomes the page the phone can open`() {
        val item = split(AnimeBookmark(1001, "Dune", image = "dune.jpg")).portable.single()
        assertEquals("uzmovi", item.provider)
        assertEquals("https://u/dune", item.contentUrl)
        assertEquals("Dune", item.title)
        assertEquals("dune.jpg", item.thumbnail)
    }

    @Test fun `the newest bookmark comes first`() {
        val rows = split(AnimeBookmark(1001, "Dune", image = ""), AnimeBookmark(1002, "Naruto", image = ""))
        assertEquals(listOf("Naruto", "Dune"), rows.portable.map { it.title })
    }

    @Test fun `an AniList number is not mistaken for another title's page`() {
        val deathNote = AnimeBookmark(1535, "Death Note", image = "death-note.jpg")
        val rows = split(deathNote)
        assertTrue(rows.portable.isEmpty())
        assertEquals(listOf(deathNote), rows.orphans)
    }

    @Test fun `a page is recognised by its poster when the title was translated`() {
        assertEquals(1, split(AnimeBookmark(1535, "Гоблин", image = "goblin.jpg")).portable.size)
    }

    @Test fun `the stand-in poster is never saved or matched on`() {
        val item = split(AnimeBookmark(1001, "Dune", image = "404.jpg")).portable.single()
        assertEquals("dune.jpg", item.thumbnail)
        assertEquals(1, split(AnimeBookmark(1001, "Other", image = "404.jpg")).orphans.size)
    }

    @Test fun `a page nobody remembers is kept to be searched by name`() {
        assertEquals(1, split(AnimeBookmark(42, "Old show", image = "")).orphans.size)
    }
}
