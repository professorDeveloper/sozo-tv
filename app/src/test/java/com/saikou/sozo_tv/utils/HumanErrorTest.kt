package com.saikou.sozo_tv.utils

import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.domain.player.SourceReason
import com.saikou.sozo_tv.engine.server.ApisozoException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class HumanErrorTest {

    private fun answer(status: Int, body: String?) = errorWords(ApisozoException.of(status, body))

    @Test
    fun `a source that is down is said in the viewer's language`() {
        assertEquals(R.string.error_source_down, answer(502, """{"message":"x","code":"UPSTREAM_DNS"}"""))
        assertEquals(R.string.error_timeout, answer(504, """{"message":"x","code":"UPSTREAM_TIMEOUT"}"""))
    }

    @Test
    fun `no answer at all is told by its cause`() {
        assertEquals(R.string.error_no_internet, errorWords(ApisozoException.unreachable(UnknownHostException("api"))))
        assertEquals(R.string.error_timeout, errorWords(ApisozoException.unreachable(SocketTimeoutException())))
        assertEquals(R.string.error_network, errorWords(ApisozoException.unreachable(RuntimeException("odd"))))
    }

    @Test
    fun `our server's own trouble is not shown in English`() {
        assertNull(answer(500, """{"message":"Internal server error"}"""))
        assertNull(SourceReason.of(ApisozoException.of(500, """{"message":"Internal server error"}""")))
        assertNull(answer(521, "<html></html>"))
    }

    @Test
    fun `a reason we know has our words, one we do not is left to be quoted`() {
        assertEquals(R.string.reason_country, answer(502, """{"message":"x","code":"SOURCE_REGION_LOCKED"}"""))
        assertEquals(
            R.string.reason_no_title,
            errorWords(RuntimeException("This title is not on this source yet. Try another source.")),
        )
        assertNull(errorWords(IllegalStateException("This archive sleeps until the evening.")))
        assertNull(errorWords(null))
    }

    @Test
    fun `every known reason has words of its own`() {
        assertEquals(SourceReason.Known.entries.size, SourceReason.Known.entries.map { it.words }.toSet().size)
    }

    @Test
    fun `a failure the app words itself keeps them`() {
        assertEquals(R.string.empty_no_source, errorWords(AppFailure(R.string.empty_no_source, "no source selected")))
    }
}
