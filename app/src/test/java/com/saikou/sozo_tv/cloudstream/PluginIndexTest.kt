package com.saikou.sozo_tv.cloudstream

import com.saikou.sozo_tv.engine.cloudstream.PluginIndex
import com.saikou.sozo_tv.engine.cloudstream.PluginIndex.Provider
import com.saikou.sozo_tv.history.MemoryPreferences.memoryPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PluginIndexTest {
    private val prefs = memoryPrefs()

    @Test
    fun `an interrupted install finds what it already learned`() {
        PluginIndex(prefs).put("Anichi@37.cs3", listOf(Provider("Anichi", "en", false)))
        assertEquals(listOf(Provider("Anichi", "en", false)), PluginIndex(prefs).providers("Anichi@37.cs3"))
    }

    @Test
    fun `a plugin without providers is known, not unknown`() {
        PluginIndex(prefs).put("StreamBoost@7.cs3", emptyList())
        assertEquals(emptyList<Provider>(), PluginIndex(prefs).providers("StreamBoost@7.cs3"))
        assertNull(PluginIndex(prefs).providers("SubMaster@21.cs3"))
    }

    @Test
    fun `a new version is looked into again and the old one forgotten`() {
        val index = PluginIndex(prefs)
        index.put("Anichi@37.cs3", listOf(Provider("Anichi", "en", false)))
        assertNull(index.providers("Anichi@38.cs3"))
        index.put("Anichi@38.cs3", emptyList())
        assertNull(index.providers("Anichi@37.cs3"))
    }
}
