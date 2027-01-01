package com.saikou.sozo_tv.utils

import com.saikou.sozo_tv.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GivenWordsTest {

    @Test fun `a name the engines gave has a word, with what was added to it kept`() {
        assertEquals(R.string.source to "", givenNameWord("Source"))
        assertEquals(R.string.source to " · 1080p", givenNameWord("Source · 1080p"))
        assertEquals(R.string.subtitle_unknown_language to " 2", givenNameWord("Subtitle 2"))
        assertEquals(R.string.subtitle_unknown_language to " (AI)", givenNameWord("Subtitle (AI)"))
    }

    @Test fun `a name of the source's own stays as it is`() {
        listOf("English", "Source Film Maker", "Subtitles", "1080p", "VidSource · 720p", "")
            .forEach { assertNull(it, givenNameWord(it)) }
    }

    @Test fun `only the states the engine writes are known`() {
        assertEquals(R.string.state_hiatus, givenState("On hiatus"))
        assertNull(givenState("A boy finds a notebook."))
    }
}
