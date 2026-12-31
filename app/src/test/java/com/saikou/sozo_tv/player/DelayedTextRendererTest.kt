package com.saikou.sozo_tv.player

import androidx.media3.exoplayer.Renderer
import com.saikou.sozo_tv.engine.player.DelayedTextRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class DelayedTextRendererTest {

    private var drawnAtUs = 0L
    private var ended = false
    private var readToEnd = false

    private val text = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(Renderer::class.java)
    ) { _, method, args ->
        when (method.name) {
            "render" -> { drawnAtUs = args[0] as Long; null }
            "isEnded" -> ended
            "hasReadStreamToEnd" -> readToEnd
            else -> error("unexpected ${method.name}")
        }
    } as Renderer

    @Test
    fun `later subtitles are drawn from an earlier moment of the stream, and a change needs no reload`() {
        var delayMs = 1_500L
        val renderer = DelayedTextRenderer(text) { delayMs }
        renderer.render(10_000_000, 0)
        assertEquals(8_500_000, drawnAtUs)
        delayMs = -250
        renderer.render(10_000_000, 0)
        assertEquals(10_250_000, drawnAtUs)
    }

    @Test
    fun `subtitles longer than the video do not keep it from ending`() {
        val renderer = DelayedTextRenderer(text) { 0 }
        assertFalse(renderer.isEnded)
        readToEnd = true
        assertTrue(renderer.isEnded)
    }
}
