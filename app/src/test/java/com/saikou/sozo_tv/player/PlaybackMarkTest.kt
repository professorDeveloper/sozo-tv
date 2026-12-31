package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.domain.player.PlaybackMark
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackMarkTest {

    private val mark = PlaybackMark()

    @Test
    fun `an emptied player does not lose the viewer's place`() {
        mark.moveTo(0)
        mark.seen(754_000, 1_440_000)
        mark.seen(0, -9_223_372_036_854_775_807)
        assertEquals(754_000, mark.positionMs)
        assertEquals(1_440_000, mark.durationMs)
    }

    @Test
    fun `starting over is a place too`() {
        mark.seen(754_000, 1_440_000)
        mark.moveTo(0)
        assertEquals(0, mark.positionMs)
    }

    @Test
    fun `another episode starts from nothing`() {
        mark.seen(754_000, 1_440_000)
        mark.clear()
        assertEquals(0, mark.positionMs)
        assertEquals(0, mark.durationMs)
    }
}
