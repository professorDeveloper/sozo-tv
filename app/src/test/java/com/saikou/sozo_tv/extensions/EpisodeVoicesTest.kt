package com.saikou.sozo_tv.extensions

import com.lagradost.cloudstream3.DubStatus
import com.saikou.sozo_tv.data.extensions.EpisodeVoices
import com.saikou.sozo_tv.data.extensions.ExtDetail
import com.saikou.sozo_tv.data.extensions.ExtParser
import com.saikou.sozo_tv.engine.cloudstream.VoiceLists
import com.saikou.sozo_tv.history.MemoryPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeVoicesTest {

    private val prefs = MemoryPreferences.memoryPrefs()
    private val voices = EpisodeVoices(prefs)

    private fun episodes(vararg refs: String) =
        refs.mapIndexed { i, ref -> """{"episode":${i + 1},"label":"","mediaRef":"$ref"}""" }.joinToString(",", "[", "]")

    private val anime: ExtDetail = ExtParser.detail(
        """{"provider":"cs:A","contentUrl":"one","title":"T","isSerial":true,"episodes":${episodes("s1", "s2", "s3")},
            "voice":"sub","voices":[{"key":"sub","episodes":${episodes("s1", "s2", "s3")}},
            {"key":"dub","episodes":${episodes("d1", "d2")}}]}""",
    )!!

    private fun shown(with: EpisodeVoices = voices, url: String = "one") = with.applyTo(anime, "cs:A", url)

    @Test fun `the longest list is shown until the viewer chooses`() {
        assertEquals("sub" to listOf("s1", "s2", "s3"), shown().let { it.voice to it.episodes.map { e -> e.mediaRef } })
    }

    @Test fun `the chosen list is shown, for that title only, and the next time too`() {
        voices.choose("cs:A", "one", "dub")
        assertEquals("dub" to listOf("d1", "d2"), shown(EpisodeVoices(prefs)).let { it.voice to it.episodes.map { e -> e.mediaRef } })
        assertEquals("sub", shown(url = "two").voice)
    }

    @Test fun `a saved episode brings the list it is from`() {
        voices.follow("cs:A", "one", "d2")
        assertEquals("dub", shown().voice)
        assertEquals("dub", shown(EpisodeVoices(prefs)).voice)
        voices.choose("cs:A", "one", "sub")
        assertEquals("sub", shown().voice)
    }

    @Test fun `a saved episode nobody has any more changes nothing`() {
        voices.follow("cs:A", "one", "gone")
        assertEquals("sub", shown().voice)
    }

    @Test fun `a list the source dropped gives way to the longest`() {
        voices.choose("cs:A", "one", "other")
        assertEquals("sub", shown().voice)
    }

    @Test fun `a plugin's lists are named, empty ones left out, and the longest plays by default`() {
        val both = VoiceLists(mapOf(DubStatus.Dubbed to listOf("d1"), DubStatus.Subbed to listOf("s1", "s2")))
        assertEquals(listOf("sub", "dub"), both.lists.map { it.first })
        assertEquals("sub", both.default?.first)
        val one = VoiceLists(mapOf(DubStatus.Dubbed to listOf("d1"), DubStatus.Subbed to emptyList()))
        assertEquals(listOf("dub"), one.lists.map { it.first })
        assertNull(VoiceLists(emptyMap<DubStatus, List<String>>()).default)
    }
}
