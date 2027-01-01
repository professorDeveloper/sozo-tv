package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.domain.player.SavePace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavePaceTest {

    private val pace = SavePace()

    @Test
    fun `an hour of watching never has more than half a minute unsaved`() {
        val start = 600_000L
        pace.saved(start, 0)
        var saved = start
        var saves = 0
        for (second in 1..3600) {
            val position = start + second * 1000L
            if (pace.due(position, second * 1000L)) {
                pace.saved(position, second * 1000L)
                saved = position
                saves++
            }
            assertTrue(position - saved < 30_000)
        }
        assertEquals(180, saves)
    }

    @Test
    fun `double speed is measured in the film's time`() {
        pace.saved(0, 0)
        assertFalse(pace.due(18_000, 9_000))
        assertTrue(pace.due(20_000, 10_000))
    }

    @Test
    fun `jumps along the time bar are not each written`() {
        pace.saved(0, 0)
        assertTrue(pace.due(600_000, 6_000))
        pace.saved(600_000, 6_000)
        assertFalse(pace.due(1_200_000, 8_000))
        assertTrue(pace.due(1_200_000, 11_000))
    }

    @Test
    fun `a jump back is a new place too`() {
        pace.saved(1_200_000, 0)
        assertTrue(pace.due(300_000, 10_000))
    }
}
