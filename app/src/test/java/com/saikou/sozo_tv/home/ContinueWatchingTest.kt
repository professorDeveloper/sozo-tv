package com.saikou.sozo_tv.home

import com.saikou.sozo_tv.presentation.viewmodel.continueWatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ContinueWatchingTest {

    private val shown = MutableStateFlow(false)
    private val seen = mutableListOf<String?>()

    private fun follow(read: () -> kotlinx.coroutines.flow.Flow<String?>, steps: () -> Unit) = runBlocking {
        val job = launch(Dispatchers.Unconfined) { continueWatching(shown, read).collect { seen += it } }
        steps()
        job.cancel()
    }

    @Test
    fun `an episode saved after Home came back still reaches the row`() {
        val rows = MutableStateFlow("episode 1")
        follow({ rows.map { it } }) {
            shown.value = true
            rows.value = "episode 2"
        }
        assertEquals(listOf("episode 1", "episode 2"), seen)
    }

    @Test
    fun `what was watched while Home was hidden is there when it returns`() {
        val rows = MutableStateFlow("episode 1")
        follow({ rows.map { it } }) {
            shown.value = true
            shown.value = false
            rows.value = "episode 2"
            assertEquals(listOf("episode 1"), seen)
            shown.value = true
        }
        assertEquals(listOf("episode 1", "episode 2"), seen)
    }

    @Test
    fun `settings are read again on every return`() {
        var enabled = true
        follow({ flowOf(if (enabled) "row" else null) }) {
            shown.value = true
            shown.value = false
            enabled = false
            shown.value = true
        }
        assertEquals(listOf("row", null), seen)
    }

    @Test
    fun `a history that cannot be read hides the row instead of taking Home down`() {
        follow({ flow { error("closed") } }) { shown.value = true }
        assertEquals(listOf<String?>(null), seen)
    }
}
