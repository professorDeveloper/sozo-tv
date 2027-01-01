package com.saikou.sozo_tv.player

import android.view.KeyEvent
import androidx.media3.common.Player
import com.saikou.sozo_tv.engine.player.EpisodeKeysPlayer.Companion.stepOfCommand
import com.saikou.sozo_tv.engine.player.EpisodeKeysPlayer.Companion.stepOfKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeKeysTest {

    @Test
    fun `the remote and the media session agree on what next and previous are`() {
        assertEquals(1, stepOfKey(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertEquals(1, stepOfCommand(Player.COMMAND_SEEK_TO_NEXT))
        assertEquals(1, stepOfCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertEquals(-1, stepOfKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        assertEquals(-1, stepOfCommand(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertEquals(-1, stepOfCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
    }

    @Test
    fun `seeking inside the episode is left to the player`() {
        assertNull(stepOfKey(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
        assertNull(stepOfCommand(Player.COMMAND_SEEK_FORWARD))
        assertNull(stepOfCommand(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
    }
}
