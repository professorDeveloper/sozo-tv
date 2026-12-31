package com.saikou.sozo_tv.engine.server

import com.saikou.sozo_tv.data.extensions.ExtParser
import com.saikou.sozo_tv.data.remote.party.PartyIdentity
import com.saikou.sozo_tv.domain.player.HistoryIdentity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FilmReferenceTest {
    private val page = "https://films.test/one"
    private val detail = """{"title":"One","contentUrl":"$page","isSerial":false}"""

    private fun film(token: Int) = """{"isSerial":false,"playerSrc":"https://cdn.test/one.mp4?t=$token",
        "headers":{"Referer":"https://films.test/"},
        "videoSources":[{"quality":"720p","videoUrl":"https://cdn.test/one.mp4?t=$token"}],
        "episodes":[{"episode":1,"label":"Play","mediaRef":"https://cdn.test/one.mp4?t=$token"}]}"""

    private fun server(episodes: () -> String, media: (String) -> String = { error("not asked") }) =
        FakeApisozo { path, query ->
            when (path) {
                "/contents/detail" -> detail
                "/contents/episodes" -> episodes()
                else -> media(query["ref"]!!)
            }
        }

    private suspend fun ServerHost.reference() =
        ExtParser.detail(loadJson("sv:films", page))!!.episodes.single().mediaRef

    @Test fun `a film keeps its reference when its links change`() = runBlocking {
        var token = 0
        val host = server({ film(++token) }).host
        val first = host.reference()
        assertEquals(first, host.reference())
        assertEquals(page, HistoryIdentity.filmUrl(first))
    }

    @Test fun `opening it again brings fresh links`() = runBlocking {
        var token = 0
        val host = server({ film(++token) }).host
        val ref = host.reference()
        val again = ExtParser.media(host.loadLinksJson("sv:films", ref))
        assertEquals("https://cdn.test/one.mp4?t=2", again.sources.single().videoUrl)
        assertEquals("https://films.test/", again.headers["Referer"])
        val retry = ExtParser.media(host.loadLinksJson("sv:films", ref))
        assertEquals("https://cdn.test/one.mp4?t=3", retry.sources.single().videoUrl)
    }

    @Test fun `a film without links in the answer is resolved from the server's own reference`() = runBlocking {
        val host = server(
            { """{"isSerial":false,"videoSources":[],"episodes":[{"episode":1,"label":"Play","mediaRef":"films:movie:1"}]}""" },
            { ref -> """{"videoSources":[{"quality":"1080p","videoUrl":"https://cdn.test/$ref"}]}""" },
        ).host
        val ref = host.reference()
        assertEquals(page, HistoryIdentity.filmUrl(ref))
        assertEquals(
            "https://cdn.test/films:movie:1",
            ExtParser.media(host.loadLinksJson("sv:films", ref)).sources.single().videoUrl,
        )
    }

    @Test fun `a dub is offered even when the film is opened from history`() = runBlocking {
        val client = FakeApisozo { path, query ->
            if (path == "/contents/media") """{"videoSources":[{"quality":"1080p","videoUrl":"https://cdn.test/${query["lang"]}"}]}"""
            else """{"isSerial":false,"videoSources":[{"videoUrl":"https://cdn.test/first"}],
                "episodes":[{"episode":1,"mediaRef":"films:1","availableLangs":["sub","dub"]}]}"""
        }
        val media = ExtParser.media(client.host.loadLinksJson("sv:films", HistoryIdentity.filmReference(page)))
        assertEquals(listOf("Sub", "Dub"), media.sources.map { it.host })
    }

    @Test fun `a film the source took down says so when opened from history`() {
        val host = server({ """{"isSerial":false,"playable":false,"playableReason":"SOURCE_MOVED_TO_APP","episodes":[]}""" }).host
        val e = assertThrows(ApisozoException::class.java) {
            runBlocking { host.loadLinksJson("sv:films", HistoryIdentity.filmReference(page)) }
        }
        assertEquals("SOURCE_MOVED_TO_APP", e.code)
    }

    @Test fun `episodes of a series keep the server's references`() = runBlocking {
        val host = FakeApisozo { path, _ ->
            if (path == "/contents/detail") """{"title":"Show","isSerial":true}"""
            else """{"isSerial":true,"totalPages":1,"episodes":[{"episode":1,"mediaRef":"s1"}]}"""
        }.host
        assertEquals("s1", host.reference())
    }

    @Test fun `a room gets the server's reference or the page, never this TV's own`() = runBlocking {
        val named = server({ """{"isSerial":false,"episodes":[{"episode":1,"mediaRef":"films:movie:1"}]}""" }).host
        assertEquals("films:movie:1", named.serverReference("sv:films", named.reference()))
        val linked = server({ film(1) }).host
        val ref = linked.serverReference("sv:films", linked.reference())
        assertEquals(page, PartyIdentity.reference(ref, page))
        assertThrows(IllegalStateException::class.java) { PartyIdentity.reference(ref, null) }
        Unit
    }

    @Test fun `links saved by an older version are taken out of the row`() {
        val link = "sv:films\u0001$page"
        val film = "sv:films\u0001film::$page"
        assertEquals(film, HistoryIdentity.currentSession("sv:films\u0001direct::eyJ2aWRlbyI6MX0=", link))
        assertEquals(film, HistoryIdentity.currentSession(film, link))
        assertEquals("sv:films\u0001films:1", HistoryIdentity.currentSession("sv:films\u0001films:1", link))
        val lost = "sv:films\u0001direct::eyJ2aWRlbyI6MX0="
        assertEquals(lost, HistoryIdentity.currentSession(lost, null))
        assertEquals(lost, HistoryIdentity.currentSession(lost, "sv:other\u0001$page"))
    }
}
