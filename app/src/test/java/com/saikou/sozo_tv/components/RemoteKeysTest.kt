package com.saikou.sozo_tv.components

import android.view.KeyEvent
import com.saikou.sozo_tv.data.remote.remote.RemoteCommand
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteKeysTest {

    private val pressed = mutableListOf<Pair<String, Int>>()
    private var front: String? = "title page"
    private val keys = RemoteKeys({ front }) { window: String, code -> pressed += window to code }

    private fun dpad(direction: String) = RemoteCommand("dpad", direction = direction)

    @Test fun `every press reaches the window in front, once`() = runBlocking {
        keys.follow(flow {
            emit(dpad("down"))
            front = "dialog"
            emit(dpad("center"))
            emit(RemoteCommand("back"))
        })
        assertEquals(
            listOf(
                "title page" to KeyEvent.KEYCODE_DPAD_DOWN,
                "dialog" to KeyEvent.KEYCODE_DPAD_CENTER,
                "dialog" to KeyEvent.KEYCODE_BACK,
            ),
            pressed,
        )
    }

    @Test fun `with another app in front nothing is pressed`() = runBlocking {
        front = null
        keys.follow(flowOf(dpad("down"), RemoteCommand("back")))
        assertEquals(emptyList<Pair<String, Int>>(), pressed)
    }

    @Test fun `what the player and the menu listen for is not a key`() {
        listOf("play", "stop", "seek", "next", "home", "text", "open")
            .forEach { assertNull(it, RemoteKeys.keyCode(RemoteCommand(it))) }
        assertNull(RemoteKeys.keyCode(dpad("sideways")))
    }
}
