package com.saikou.sozo_tv.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import com.saikou.sozo_tv.data.model.SubTitle
import com.saikou.sozo_tv.domain.player.NativeTracks
import com.saikou.sozo_tv.domain.player.SubtitleMenu
import com.saikou.sozo_tv.domain.player.SubtitleMenu.Focus
import com.saikou.sozo_tv.domain.player.SubtitleRow
import com.saikou.sozo_tv.domain.player.SubtitleRow.Origin
import com.saikou.sozo_tv.engine.player.SubtitleSideloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class SubtitleMenuTest {

    private fun track(label: String, language: String? = null, detail: String = "Embedded") =
        NativeTracks.Option(label, detail, group(format(label, "0")), 0, language.orEmpty())

    private fun format(label: String, id: String) = Format.Builder()
        .setId(id).setLabel(label).setSampleMimeType(MimeTypes.TEXT_VTT).build()

    private fun group(format: Format) = Tracks.Group(
        TrackGroup(format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)
    )

    private val files = listOf(
        SubTitle("https://s/en.vtt", "English", headers = mapOf("Referer" to "https://s/")),
        SubTitle("https://o/ru.srt", "Russian"),
        SubTitle("https://t/uz.vtt", "Uzbek (AI)"),
        SubTitle("https://t/ru.vtt", "русский (ИИ)"),
    )

    @Test
    fun `files and tracks inside the video share one list`() {
        val rows = SubtitleMenu.rows(files, listOf(track("Deutsch", detail = "CC")))
        assertEquals(
            listOf(Origin.SOURCE, Origin.DOWNLOADED, Origin.TRANSLATED, Origin.TRANSLATED, Origin.BUILT_IN),
            rows.map { it.origin },
        )
        assertEquals(SubtitleRow("Deutsch", Origin.BUILT_IN, "CC"), rows.last())
    }

    @Test
    fun `a file without a name is told from one that has it`() {
        listOf("", " ", "Subtitle", "Subtitle 2").forEach { assertFalse(SubtitleMenu.isNamed(it)) }
        listOf("English", "Subtitle (English)", "Türkçe 2").forEach { assertTrue(SubtitleMenu.isNamed(it)) }
    }

    @Test
    fun `the row on screen is marked, whichever kind it is`() {
        assertEquals(1, SubtitleMenu.current(true, fileCount = 3, file = 1, builtIn = -1))
        assertEquals(5, SubtitleMenu.current(true, fileCount = 3, file = 1, builtIn = 2))
        assertEquals(SubtitleMenu.OFF, SubtitleMenu.current(false, fileCount = 3, file = 1, builtIn = 2))
        assertEquals(SubtitleMenu.OFF, SubtitleMenu.current(true, fileCount = 0, file = 0, builtIn = -1))
    }

    @Test
    fun `the D-pad always lands on something that can be pressed`() {
        assertEquals(Focus.Row(2), SubtitleMenu.focus(4, 2, canSearch = true))
        assertEquals(Focus.Row(0), SubtitleMenu.focus(4, SubtitleMenu.OFF, canSearch = true))
        assertEquals(Focus.Search, SubtitleMenu.focus(0, SubtitleMenu.OFF, canSearch = true))
        assertEquals(Focus.OffSwitch, SubtitleMenu.focus(0, SubtitleMenu.OFF, canSearch = false))
    }

    @Test
    fun `a subtitle file is told from the tracks of the video it was merged into`() {
        assertTrue(SubtitleSideloader.isSideloaded("1:" + SubtitleSideloader.TRACK_ID))
        assertFalse(SubtitleSideloader.isSideloaded("0:subs"))
        assertFalse(SubtitleSideloader.isSideloaded(null))

        val tracks = Tracks(
            listOf(
                group(format("English", "0:7")),
                group(format("English", "1:" + SubtitleSideloader.TRACK_ID)),
            )
        )
        val builtIn = NativeTracks.text(tracks) { !SubtitleSideloader.isSideloaded(it.id) }
        assertEquals(listOf("English"), builtIn.map { it.label })
        assertEquals("0:7", builtIn.single().id)
    }

    @Test
    fun `a track without a name is described in the words it is given`() {
        val words = NativeTracks.Words(unknown = "Noma'lum til", forced = "Majburiy", locale = Locale.forLanguageTag("ru"))
        val nameless = Format.Builder().setSampleMimeType("text/vtt").setSelectionFlags(C.SELECTION_FLAG_FORCED).build()
        val german = Format.Builder().setSampleMimeType("text/vtt").setLanguage("de").build()
        val options = NativeTracks.text(Tracks(listOf(group(nameless), group(german))), words)
        assertEquals(listOf("Noma'lum til" to "Majburiy", "Немецкий" to ""), options.map { it.label to it.detail })
    }

    @Test
    fun `a chosen track is found again on another link`() {
        val offered = listOf(track("Deutsch", "de"), track("English", "en"), track("English", "en", "CC"))
        assertEquals(offered[2], NativeTracks.same(offered, track("English", "en", "CC")))
        assertEquals(offered[1], NativeTracks.same(offered, track("English", "en", "Forced")))
        assertEquals(offered[0], NativeTracks.same(offered, track("German", "de")))
        assertNull(NativeTracks.same(offered, track("Unknown")))
    }
}
