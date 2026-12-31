package com.saikou.sozo_tv.link

import com.saikou.sozo_tv.engine.link.ExtensionLinkServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionLinkPageTest {

    private val keys = listOf(
        "title", "intro", "code", "link", "engine", "detect", "send", "sending", "installing",
        "added", "empty", "failed", "badUrl", "badEngine", "busy", "badCode", "unreachable",
    )

    @Test
    fun `the phone page only says what the app hands it`() {
        val page = ExtensionLinkServer.page(keys.associateWith { "<$it>" }, chips = "")
        val asked = Regex("""data-t="(\w+)"|\bT\.(\w+)""").findAll(page)
            .map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }.toSet()
        assertEquals(keys.toSet(), asked)
        assertFalse(page.contains("%%"))
        assertTrue("a text cannot end the script", page.contains("\\u003ctitle>"))
    }
}
