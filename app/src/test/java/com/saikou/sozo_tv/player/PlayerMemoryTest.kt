package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.engine.player.PlayerMemory
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerMemoryTest {

    private fun mb(memoryClass: Int) = PlayerMemory.bufferBytes(memoryClass) / (1024 * 1024)

    @Test
    fun `the video buffer leaves most of the heap to the app`() {
        assertEquals("1 GB box", 32, mb(96))
        assertEquals("2 GB box", 64, mb(192))
    }

    @Test
    fun `a tiny heap still buffers and a large one does not hoard`() {
        assertEquals(24, mb(48))
        assertEquals(128, mb(512))
    }
}
