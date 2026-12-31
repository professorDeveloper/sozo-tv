package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.domain.player.SourceReason
import com.saikou.sozo_tv.domain.player.SourceReason.Reason
import com.saikou.sozo_tv.engine.server.ApisozoException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SourceReasonTest {

    private class ServerAnswer(message: String) : Exception(message)

    private fun said(message: String) =
        (SourceReason.of(RuntimeException(message)) as? Reason.Said)?.text

    @Test
    fun `a sentence a viewer can read is shown as it is`() {
        val text = "VixSrc refused this device or network. Try another source."
        assertEquals(text, said(text))
        assertEquals(text, said("Error: $text"))
        assertEquals(Reason.Said(text), SourceReason.of(ServerAnswer(text)))
        assertEquals(Reason.Said(text), SourceReason.of(IllegalStateException(text)))
    }

    @Test
    fun `codes and HTTP details are taken off`() {
        assertEquals(
            "Vidsrcbuzz refused this network. Try again or use another source.",
            said("SOURCE_REFUSED: vidsrcbuzz refused this network (playlist, HTTP 403). Try again or use another source."),
        )
    }

    @Test
    fun `no video has its own words`() {
        assertEquals(Reason.NoVideo, SourceReason.of(RuntimeException("SOURCE_NO_PLAYER: vidapi has no player for tt1")))
        assertEquals(Reason.NoVideo, SourceReason.of(RuntimeException("Error: SOURCE_MOVED_TO_APP")))
    }

    @Test
    fun `our server's code decides, not the English that came with it`() {
        fun answer(status: Int, code: String?, message: String) =
            SourceReason.of(ApisozoException(status, code, message))
        assertEquals(Reason.NoVideo, answer(422, "SOURCE_NO_PLAYER", "This title has no player anywhere."))
        assertEquals(Reason.NoVideo, answer(200, "SOURCE_UNAVAILABLE", "This source has nothing to play here."))
        assertEquals(Reason.NoVideo, answer(200, null, "tioanime: every mirror is gone"))
        assertEquals(Reason.Said("Every mirror is gone."), answer(200, null, "Every mirror is gone."))
        assertEquals(
            Reason.SiteDown,
            SourceReason.of(ApisozoException.of(504, """{"message":"slow","code":"UPSTREAM_TIMEOUT"}""")),
        )
        assertNull(SourceReason.of(ApisozoException.of(503, null)))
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
        val long = "This source is closed in your country today. " + "It may open again later on. ".repeat(8)
        val text = said(long)!!
        assertTrue(text, text.length <= 121 && text.endsWith("."))
        assertTrue(said("Word ".repeat(60).trim())!!.endsWith("…"))
    }
}
