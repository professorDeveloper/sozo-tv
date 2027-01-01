package com.saikou.sozo_tv.party

import android.view.KeyEvent
import com.saikou.sozo_tv.presentation.activities.WatchPartyActivity.Companion.wakesRows
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartyRowsTest {

    @Test
    fun `any key but the volume brings the rows back`() {
        listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            .forEach { assertTrue(wakesRows(it)) }
        listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)
            .forEach { assertFalse(wakesRows(it)) }
    }
}
