package com.saikou.sozo_tv.player

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.saikou.sozo_tv.components.stepDown
import com.saikou.sozo_tv.components.stepUp
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import com.saikou.sozo_tv.data.local.pref.PreferenceManager.SubtitleStyle
import com.saikou.sozo_tv.domain.player.SubtitleSize
import com.saikou.sozo_tv.history.MemoryPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleSizeTest {

    private val saved = MemoryPreferences.memoryPrefs()
    private val prefs = PreferenceManager(object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = saved
    }, profileStore = null)

    @Test
    fun `another colour leaves the size alone`() {
        prefs.saveSubtitleStyle(prefs.getSubtitleStyle().copy(color = -256))
        val style = prefs.getSubtitleStyle()
        assertEquals(SubtitleSize.DEFAULT, style.scale)
        assertNull(style.oldSizeSp)
        assertFalse(style.isDefault())
    }

    @Test
    fun `a size from before stays what it was until another is picked`() {
        saved.edit().putBoolean("subtitle_custom", true).putInt("subtitle_size", 20).apply()
        assertEquals(20, prefs.getSubtitleStyle().oldSizeSp)

        prefs.saveSubtitleStyle(prefs.getSubtitleStyle().copy(background = true))
        assertEquals(20, prefs.getSubtitleStyle().oldSizeSp)

        prefs.saveSubtitleStyle(prefs.getSubtitleStyle().copy(scale = 120, oldSizeSp = null))
        assertEquals(SubtitleStyle(scale = 120, background = true), prefs.getSubtitleStyle())
    }

    @Test
    fun `an untouched style is the player's own, whatever size was written beside it`() {
        saved.edit().putBoolean("subtitle_custom", false).putInt("subtitle_size", 16).apply()
        assertTrue(prefs.getSubtitleStyle().isDefault())
    }

    @Test
    fun `old sizes are shown as percentages`() {
        val full = 1080 * 0.0533f
        assertEquals(listOf(42, 56, 97), listOf(12, 16, 28).map { SubtitleSize.percentOf(it * 2f, full) })
    }

    @Test
    fun `a value between two steps joins the row`() {
        assertEquals(60, stepUp(56, 10))
        assertEquals(50, stepDown(56, 10))
        assertEquals(110, stepUp(100, 10))
        assertEquals(90, stepDown(100, 10))
    }

    @Test
    fun `steps below zero go the same way`() {
        assertEquals(0, stepUp(-250, 250))
        assertEquals(-500, stepDown(-250, 250))
        assertEquals(-250, stepDown(0, 250))
    }
}
