package com.saikou.sozo_tv.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.saikou.sozo_tv.engine.player.LiveEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class LiveEdgeTest {

    private var state = Player.STATE_IDLE
    private var live = true
    private val asked = mutableListOf<String>()
    private val edge = LiveEdge(
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "getPlaybackState" -> state
                "isCurrentMediaItemLive" -> live
                else -> null.also { asked += method.name }
            }
        } as Player
    )
    private val behind = PlaybackException("", null, PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)

    @Test
    fun `back from Home the channel plays what is on now`() {
        edge.play()
        assertEquals(listOf("seekToDefaultPosition", "prepare", "play"), asked)
    }

    @Test
    fun `a stream with an end goes on where it stopped`() {
        live = false
        edge.play()
        assertEquals(listOf("prepare", "play"), asked)
    }

    @Test
    fun `a short pause keeps its place`() {
        state = Player.STATE_READY
        edge.play()
        assertEquals(listOf("play"), asked)
    }

    @Test
    fun `a pause longer than the channel keeps is not an error`() {
        assertTrue(edge.rejoin(behind))
        assertEquals(listOf("seekToDefaultPosition", "prepare"), asked)
    }

    @Test
    fun `a channel that cannot be joined again says so instead of trying forever`() {
        assertTrue(edge.rejoin(behind))
        assertFalse(edge.rejoin(behind))
        edge.onReady()
        assertTrue(edge.rejoin(behind))
    }

    @Test
    fun `any other error is for the error page`() {
        assertFalse(edge.rejoin(PlaybackException("", null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)))
        assertTrue(asked.isEmpty())
    }
}
