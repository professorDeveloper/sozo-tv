package com.saikou.sozo_tv.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RememberedAgentTest {
    private val agent = "Mozilla/5.0 (Linux; Android 11; Box; wv) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36"

    @Test fun `the last answer is used for the same engine on the same system`() =
        assertEquals(agent, rememberedAgent("webview|120|1|box:11", agent, "webview|120|1|box:11"))

    @Test fun `an updated engine or system is asked again`() =
        assertNull(rememberedAgent("webview|120|1|box:11", agent, "webview|121|2|box:11"))

    @Test fun `an engine that cannot be named is asked again`() {
        assertNull(rememberedAgent(null, agent, null))
        assertNull(rememberedAgent("webview|120|1|box:11", null, "webview|120|1|box:11"))
    }

    @Test fun `a saved value that is no agent is not used`() =
        assertNull(rememberedAgent("webview", "curl/8", "webview"))
}
