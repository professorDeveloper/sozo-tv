package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.domain.player.SourceReason
import com.saikou.sozo_tv.domain.player.SourceReason.Known
import com.saikou.sozo_tv.domain.player.SourceReason.Said
import com.saikou.sozo_tv.engine.server.ApisozoException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SourceReasonTest {

    private class ServerAnswer(message: String) : Exception(message)

    private fun said(message: String) =
        (SourceReason.of(RuntimeException(message)) as? Said)?.text

    private fun known(message: String) = SourceReason.of(RuntimeException(message))

    @Test
    fun `what the resolvers say today is told in the viewer's language`() {
        listOf(
            "VixSrc refused this device or network. Try another source." to Known.REFUSED,
            "This title is not on this source yet. Try another source." to Known.NO_TITLE,
            "VixSrc link expired while loading. Try again." to Known.LINK_EXPIRED,
            "VixSrc is rate-limiting this device. Wait a moment and try again." to Known.BUSY,
            "SOURCE_REFUSED: vidsrcbuzz refused this network (playlist, HTTP 403). Try again or use another source." to Known.REFUSED,
            "SOURCE_EXPIRED: vidsrcbuzz link expired (playlist). Reopen the title." to Known.LINK_EXPIRED,
            "SOURCE_DOWN: vidsrcbuzz is down (HTTP 502). Try another source." to Known.SITE_DOWN,
            "SOURCE_UNAVAILABLE: every vidsrcbuzz server reported unavailable. Try another source." to Known.NO_VIDEO,
            "vidsrcbuzz: no playable playlist" to Known.NO_VIDEO,
            "SOURCE_REGION_LOCKED: this film is only for Uzbekistan" to Known.COUNTRY,
            "SOURCE_AGE_GATE" to Known.AGE_CHECK,
            "SOURCE_IS_SERIES: ask for an episode" to Known.IS_SERIES,
            "SOURCE_NO_PLAYER: vidapi has no player for tt1" to Known.NO_VIDEO,
            "Error: SOURCE_MOVED_TO_APP" to Known.MOVED_TO_APP,
            "SOURCE_REMOVED: this source was removed" to Known.SWITCHED_OFF,
            "SOURCE_NO_PLAYER: asilmedia protects the link to this title on its site; try another source" to Known.PROTECTED,
            "rutube: the title is protected" to Known.PROTECTED,
            "KKPhim: the video CDN refuses this network (it serves Vietnam, Uzbekistan and some other countries only)" to Known.COUNTRY,
            "the channel shows this series in Turkey only" to Known.COUNTRY,
            "Coflix: no server on the site has this title" to Known.NO_TITLE,
            "this title is no longer on the site" to Known.NO_TITLE,
            "Dramacool: no stream for this episode" to Known.NO_VIDEO,
            "none of the servers for this title still has the file" to Known.NO_VIDEO,
            "the file host uqload is not answering; try another source" to Known.SITE_DOWN,
        ).forEach { (message, reason) -> assertEquals(message, reason, known(message)) }
    }

    @Test
    fun `a sentence nobody has seen before is shown as it is`() {
        val text = "This archive sleeps until the evening. Try another source."
        assertEquals(text, said(text))
        assertEquals(text, said("Error: $text"))
        assertEquals(Said(text), SourceReason.of(ServerAnswer(text)))
        assertEquals(Said(text), SourceReason.of(IllegalStateException(text)))
    }

    @Test
    fun `codes and HTTP details are taken off`() {
        assertEquals(
            "Vidsrcbuzz sleeps now. Try again or use another source.",
            said("SOURCE_ASLEEP: vidsrcbuzz sleeps now (playlist, HTTP 403). Try again or use another source."),
        )
    }

    @Test
    fun `our server's code decides, not the English that came with it`() {
        fun answer(status: Int, code: String?, message: String) =
            SourceReason.of(ApisozoException(status, code, message))
        assertEquals(Known.NO_VIDEO, answer(422, "SOURCE_NO_PLAYER", "This title has no player anywhere."))
        assertEquals(Known.NO_VIDEO, answer(200, "SOURCE_UNAVAILABLE", "This source has nothing to play here."))
        assertEquals(Known.NO_VIDEO, answer(200, "SOURCE_NEW_CODE", "Come back tomorrow for this one."))
        assertEquals(Known.NO_VIDEO, answer(200, null, "tioanime: every mirror is gone"))
        assertEquals(Said("Come back tomorrow for this one."), answer(200, null, "Come back tomorrow for this one."))
        assertEquals(Known.SWITCHED_OFF, answer(410, "SOURCE_REMOVED", "x"))
        assertEquals(Known.NOT_ON_TV, answer(409, "SOURCE_RUNS_ON_DEVICE", "x"))
        assertEquals(
            Known.NOT_ON_TV,
            answer(426, "APP_UPDATE_REQUIRED", "VSMOV cần Sozo 3.2.1 trở lên. This source needs Sozo 3.2.1 or newer."),
        )
        assertEquals(Known.COUNTRY, answer(451, "GEO_BLOCKED", "x"))
        assertEquals(Known.BUSY, answer(503, "PROVIDER_BUSY", "too many requests to this source"))
        assertEquals(Known.BUSY, answer(429, null, "Juda ko'p so'rov yuborildi"))
        assertEquals(Known.REFUSED, answer(503, "UPSTREAM_BLOCKED", "x"))
        assertEquals(Known.SITE_DOWN, answer(503, "UPSTREAM_DNS", "x"))
        assertEquals(
            Known.TIMED_OUT,
            SourceReason.of(ApisozoException.of(504, """{"message":"slow","code":"UPSTREAM_TIMEOUT"}""")),
        )
    }

    @Test
    fun `our own server's sentences are never shown as the source's`() {
        fun answer(body: String?) = SourceReason.of(ApisozoException.of(503, body))
        assertNull(answer(null))
        assertNull(answer("""{"message":"Server hozir band. Birozdan keyin urinib ko'ring."}"""))
        assertNull(answer("""{"message":"Internal server error happened here"}"""))
    }

    @Test
    fun `machine talk is not a reason`() {
        listOf(
            "vidapi: invalid mediaRef",
            "Request failed with status code 403",
            "Cannot read properties of undefined",
            "Provider.resolveMedia is not implemented",
            "Extractor vidapi is empty",
            "TypeError: x is not a function",
            "HTTP error 503 received",
            "Failed to open https://cdn.test/a.m3u8",
            "timeout",
            "",
        ).forEach { assertNull(it, said(it)) }
    }

    @Test
    fun `trouble with our own server is left to the app's words`() {
        assertNull(said("Server unreachable — check your connection"))
        assertNull(said("The server could not answer (503). Try again in a moment."))
    }

    @Test
    fun `a crash is not a reason`() {
        assertNull(SourceReason.of(IOException("Unable to resolve this host today")))
        assertNull(SourceReason.of(IndexOutOfBoundsException("Index 3 out of bounds")))
        assertNull(SourceReason.of(null))
    }

    @Test
    fun `a long reason stays within two lines`() {
        val long = "This archive is closed for repairs today. " + "It may open again later on. ".repeat(8)
        val text = said(long)!!
        assertTrue(text, text.length <= 121 && text.endsWith("."))
        assertTrue(said("Word ".repeat(60).trim())!!.endsWith("…"))
    }
}
