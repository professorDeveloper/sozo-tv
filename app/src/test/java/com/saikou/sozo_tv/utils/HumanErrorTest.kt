package com.saikou.sozo_tv.utils

import com.saikou.sozo_tv.R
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
        assertEquals(R.string.error_generic, answer(500, """{"message":"Internal server error"}"""))
        assertEquals(R.string.error_generic, answer(521, "<html></html>"))
    }

    @Test
    fun `what a source has to say is kept`() {
        assertNull(answer(502, """{"message":"Closed in your country.","code":"SOURCE_REGION_LOCKED"}"""))
        assertNull(errorWords(IllegalStateException("No source selected.")))
        assertNull(errorWords(null))
    }
}
