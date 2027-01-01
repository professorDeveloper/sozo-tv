package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.domain.player.PlayOnReturn
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayOnReturnTest {

    private val turn = PlayOnReturn()

    @Test
    fun `in front of the viewer it plays as asked`() {
        turn.back()
        assertTrue(turn.start(true))
        assertFalse(turn.start(false))
    }

    @Test
    fun `a link that is ready after Home waits for the viewer`() {
        turn.back()
        turn.left(wanted = false)
        assertFalse(turn.start(true))
        assertTrue(turn.waiting)
        assertTrue(turn.back())
        assertTrue(turn.start(true))
    }

    @Test
    fun `what was playing goes on, what was paused stays paused`() {
        turn.back()
        turn.left(wanted = true)
        assertTrue(turn.back())
        turn.left(wanted = false)
        assertFalse(turn.back())
    }

    @Test
    fun `an episode with a question to answer first does not start by itself`() {
        turn.back()
        turn.left(wanted = true)
        assertFalse(turn.start(false))
        assertFalse(turn.back())
    }

    @Test
    fun `a link that is ready before the screen is shown plays once it is`() {
        assertFalse(turn.start(true))
        assertTrue(turn.back())
    }
}
