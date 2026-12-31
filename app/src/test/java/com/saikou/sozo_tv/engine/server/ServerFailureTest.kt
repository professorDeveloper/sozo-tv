package com.saikou.sozo_tv.engine.server

import com.saikou.sozo_tv.data.extensions.ExtParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class ServerFailureTest {
    private val page = "https://films.test/one"
    private val detail = """{"title":"One","contentUrl":"$page","isSerial":false}"""

    private fun failing(e: ApisozoException) = FakeApisozo { _, _ -> throw e }

    @Test fun `the status, the code and the message are kept`() {
        val e = ApisozoException.of(422, """{"message":"This title has no player","code":"SOURCE_NO_PLAYER"}""")
        assertEquals(422, e.status)
        assertEquals("SOURCE_NO_PLAYER", e.code)
        assertEquals("This title has no player", e.message)
        assertFalse(e.sourceDown)
    }

    @Test fun `a source that is down does not speak in socket errors`() {
        val e = ApisozoException.of(503, """{"message":"getaddrinfo ENOTFOUND films.test","code":"UPSTREAM_DNS"}""")
        assertTrue(e.sourceDown)
        assertFalse(e.message!!.contains("ENOTFOUND"))
    }

    @Test fun `a page from a proxy still leaves the status`() {
        val e = ApisozoException.of(521, "<html>Web server is down</html>")
        assertEquals(521, e.status)
        assertNull(e.code)
        assertTrue(e.message!!.contains("521"))
    }

    @Test fun `a failed search, home, page or link says why instead of being empty`() {
        val host = failing(ApisozoException.of(503, """{"message":"Busy"}""")).host
        val calls = listOf<suspend () -> String>(
            { host.searchJson("sv:films", "one") },
            { host.getMainPageJson("sv:films", 1) },
            { host.getSectionJson("sv:films", "popular", 1) },
            { host.loadJson("sv:films", page) },
            { host.loadLinksJson("sv:films", "ref") },
        )
        for (call in calls) {
            val e = assertThrows(ApisozoException::class.java) { runBlocking { call() } }
            assertEquals("Busy", e.message)
        }
    }

    @Test fun `genres and get stay empty when the server fails`() = runBlocking {
        val client = failing(ApisozoException.unreachable(SocketTimeoutException()))
        assertEquals("[]", client.host.getGenresJson("sv:films"))
        assertNull(client.get("/anything"))
    }

    @Test fun `a title whose episodes failed keeps its page and the reason`() = runBlocking {
        val host = FakeApisozo { path, _ ->
            if (path == "/contents/detail") detail else throw ApisozoException.of(503, """{"message":"Busy"}""")
        }.host
        val got = ExtParser.detail(host.loadJson("sv:films", page))!!
        assertEquals("One", got.title)
        assertTrue(got.episodes.isEmpty())
        assertTrue(got.playable)
        assertEquals("Busy", got.episodesError?.message)
        assertEquals(503, (got.episodesError as ApisozoException).status)
    }

    @Test fun `a refusal by the source is not a broken call`() = runBlocking {
        val host = FakeApisozo { path, _ ->
            if (path == "/contents/detail") detail
            else throw ApisozoException.of(422, """{"message":"In its own app","code":"SOURCE_MOVED_TO_APP"}""")
        }.host
        val got = ExtParser.detail(host.loadJson("sv:films", page))!!
        assertFalse(got.playable)
        assertEquals("SOURCE_MOVED_TO_APP", got.playableReason)
        assertNull(got.episodesError)
    }

    @Test fun `media the source refuses to give carries its reason`() {
        val host = FakeApisozo { _, _ -> """{"videoSources":[],"playable":false,"playableReason":"SOURCE_AGE_GATE"}""" }.host
        val e = assertThrows(ApisozoException::class.java) { runBlocking { host.loadLinksJson("sv:films", "ref") } }
        assertEquals("SOURCE_AGE_GATE", e.code)
    }

    @Test fun `a refusal without a reason is still known as one`() {
        val host = FakeApisozo { _, _ -> """{"videoSources":[],"playable":false}""" }.host
        val e = assertThrows(ApisozoException::class.java) { runBlocking { host.loadLinksJson("sv:films", "ref") } }
        assertEquals("SOURCE_NO_PLAYER", e.code)
    }

    @Test fun `a title that only answers with a slash still loads`() = runBlocking {
        val host = FakeApisozo { path, query ->
            if (!query["url"]!!.endsWith("/")) throw ApisozoException.of(404, null)
            if (path == "/contents/detail") detail
            else """{"isSerial":true,"totalPages":1,"episodes":[{"episode":1,"mediaRef":"m1"}]}"""
        }.host
        assertEquals("m1", ExtParser.detail(host.loadJson("sv:films", page))!!.episodes.single().mediaRef)
    }
}
