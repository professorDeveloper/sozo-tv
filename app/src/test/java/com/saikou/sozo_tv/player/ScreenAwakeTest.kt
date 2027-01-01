package com.saikou.sozo_tv.player

import androidx.media3.common.Player
import com.saikou.sozo_tv.engine.player.ScreenAwake
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenAwakeTest {

    @Test
    fun `a playing or loading video keeps the screen on`() {
        assertTrue(ScreenAwake.needed(true, Player.STATE_READY))
        assertTrue(ScreenAwake.needed(true, Player.STATE_BUFFERING))
    }

    @Test
    fun `a pause, an error and the end let it sleep`() {
        assertFalse(ScreenAwake.needed(false, Player.STATE_READY))
        assertFalse(ScreenAwake.needed(true, Player.STATE_IDLE))
        assertFalse(ScreenAwake.needed(true, Player.STATE_ENDED))
    }
}
