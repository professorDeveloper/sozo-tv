package com.saikou.sozo_tv.components

import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import com.saikou.sozo_tv.components.navigation.RailBack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A main screen with a rail and a stack of pages, as its Back sees them. */
class RailBackTest {

    private val pages = mutableListOf("home")
    private var railShown = true
    private var railFocused = false
    private var closed = false

    private val dispatcher = OnBackPressedDispatcher { closed = true }
    private val popPage = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            pages.removeAt(pages.lastIndex)
            isEnabled = pages.size > 1
            railShown = true
        }
    }

    init {
        dispatcher.addCallback(popPage)
        dispatcher.addCallback(RailBack(dispatcher) {
            val leavesPage = railShown && !railFocused
            if (leavesPage) railFocused = true
            leavesPage
        })
    }

    private fun open(page: String, withRail: Boolean) {
        pages += page
        popPage.isEnabled = true
        railShown = withRail
        railFocused = false
    }

    private fun back() = dispatcher.onBackPressed()

    @Test
    fun `back on home goes to the rail, then out`() {
        back()
        assertTrue(railFocused)
        assertEquals(false, closed)
        back()
        assertTrue(closed)
    }

    @Test
    fun `back on home still goes to the rail after a page without one was left`() {
        open("view all", withRail = false)
        back()
        assertEquals(listOf("home"), pages)

        back()
        assertTrue(railFocused)
        assertEquals(false, closed)
    }

    @Test
    fun `search goes to the rail, then home`() {
        open("search", withRail = true)
        back()
        assertEquals(listOf("home", "search"), pages)
        back()
        assertEquals(listOf("home"), pages)
        assertEquals(false, closed)
    }

    @Test
    fun `back closes the screen when the results are all it holds`() {
        pages[0] = "search"
        back()
        back()
        assertTrue(closed)
    }
}
