package com.saikou.sozo_tv.update

import com.saikou.sozo_tv.domain.update.ReleaseNote
import com.saikou.sozo_tv.domain.update.ReleaseNote.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseNoteTest {

    @Test
    fun `a tagline and its points are told apart`() {
        val note = ReleaseNote.parse(
            """
            Snow on the screen, and fewer dead ends.

            - **Winter theme** The app dresses up until February.
            - **Sources** say why they have no video, in your language.
            - Small fixes
            """.trimIndent()
        )
        assertEquals("Snow on the screen, and fewer dead ends.", note?.tagline)
        assertEquals(
            listOf(
                Point("Winter theme", "The app dresses up until February."),
                Point("Sources", "say why they have no video, in your language."),
                Point("", "Small fixes"),
            ),
            note?.points,
        )
    }

    @Test
    fun `windows line ends, other bullets and a wrapped point are read the same`() {
        val note = ReleaseNote.parse("Tagline\r\n\r\n• **Player** starts sooner\r\n  on slow boxes\r\n* **Search** is faster")
        assertEquals(listOf(Point("Player", "starts sooner on slow boxes"), Point("Search", "is faster")), note?.points)
    }

    @Test
    fun `a note cut off at the limit shows no stray marks`() {
        val note = ReleaseNote.parse("Tagline\n\n- **Player** starts sooner\n- **Sear")
        assertEquals(Point("", "Sear"), note?.points?.last())
    }

    @Test
    fun `a note without a tagline is still a note`() {
        assertEquals("", ReleaseNote.parse("- **Player** starts sooner")?.tagline)
    }

    @Test
    fun `anything else is left to the markdown renderer`() {
        listOf(null, "", "Bug fixes", "# Version 2\n- one", "- see [the site](https://x.test)", "- <b>bold</b>", "1. one\n- two")
            .forEach { assertNull(it, ReleaseNote.parse(it)) }
    }
}
