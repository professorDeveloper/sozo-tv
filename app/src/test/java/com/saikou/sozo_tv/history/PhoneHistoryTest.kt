package com.saikou.sozo_tv.history

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.saikou.sozo_tv.data.extensions.ExtDetail
import com.saikou.sozo_tv.data.extensions.ExtEpisode
import com.saikou.sozo_tv.data.extensions.ExtProvider
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.remote.history.WatchHistorySyncClient
import com.saikou.sozo_tv.data.repository.HistoryEpisodes
import com.saikou.sozo_tv.data.repository.WatchHistorySyncRepository
import com.saikou.sozo_tv.domain.model.HouseholdProfile
import com.saikou.sozo_tv.domain.player.HistoryIdentity
import com.saikou.sozo_tv.domain.player.HistoryShelf
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneHistoryTest {
    private val gson = Gson()
    private val url = "https://anime.test/show"
    private val link = "sv:p\u0001$url"

    private class Store(vararg saved: WatchHistoryEntity) : WatchHistoryRepository {
        val rows = saved.toMutableList()
        override suspend fun addHistory(history: WatchHistoryEntity) {
            rows.removeAll { it.session == history.session }
            rows.add(history)
        }
        override suspend fun removeHistory(videoUrl: String) { rows.removeAll { it.session == videoUrl } }
        override suspend fun isWatched(id: String) = rows.any { it.session == id }
        override suspend fun getAllHistory() = rows.toList()
        override suspend fun getWatchHistoryByVideoUrl(videoUrl: String) = rows.find { it.session == videoUrl }
        override suspend fun getWatchHistoryById(id: String) = rows.find { it.session == id }
        override suspend fun clearAllHistory() { rows.clear() }
    }

    /** One TV talking to a server that answers call N with [replies] N, and nothing after the last. */
    private inner class Tv(
        val store: Store,
        vararg replies: List<Map<String, Any?>>,
        sources: suspend () -> List<ExtProvider>? = {
            listOf(ExtProvider(id = "sv:p", name = "Provider", group = "server", category = "anime"))
        },
    ) {
        val requests = mutableListOf<JsonObject>()
        var answer: (JsonObject) -> List<Map<String, Any?>> = { replies.getOrNull(requests.size - 1).orEmpty() }
        private val profiles = ActiveProfileStore(MemoryPreferences.memoryPrefs(), gson).apply { set(HouseholdProfile("a", "A")) }
        private val http = OkHttpClient.Builder().addInterceptor { chain ->
            val body = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            requests += JsonParser.parseString(body).asJsonObject
            val items = answer(requests.last())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(
                gson.toJson(mapOf("items" to items, "serverTime" to "2026-10-06T00:00:00.000Z")).toResponseBody()
            ).build()
        }.build()
        private val repository = WatchHistorySyncRepository(
            MemoryPreferences.memoryPrefs(), WatchHistorySyncClient(http, gson, "https://api.test/api") { "token" },
            store, profiles, gson, sources,
        )

        fun sync() = runBlocking { assertTrue(repository.sync()) }
        fun delete(row: WatchHistoryEntity) = runBlocking {
            repository.rememberDeleted(row)
            store.removeHistory(row.session)
        }
        fun sent(call: Int) = requests[call].getAsJsonArray("items").map { it.asJsonObject }
    }

    private fun at(second: Int) = "1970-01-01T00:00:%02d.000Z".format(second)

    private fun phone(number: Int, label: String, index: Int = number - 1, second: Int = 5) = mapOf(
        "provider" to "p", "key" to "p|$url|e$number", "contentUrl" to url, "title" to "Show",
        "thumbnail" to "poster.jpg", "isSerial" to true, "episodeNumber" to number, "episodeIndex" to index,
        "episodeLabel" to label, "positionMs" to 5000, "durationMs" to 100000, "watchedAt" to at(second),
    )

    private val phoneFilm = mapOf(
        "provider" to "p", "key" to "p|$url", "contentUrl" to url, "title" to "Film", "thumbnail" to "poster.jpg",
        "isSerial" to false, "positionMs" to 5000, "durationMs" to 100000, "watchedAt" to at(5),
    )

    private fun row(ref: String, number: Int, label: String, watchedAt: Long = 1000) = WatchHistoryEntity(
        "sv:p\u0001$ref", "$label — Episode $number", "Show", "still.jpg", "", link, "", "", "", 0.0, 1, "",
        "https://cdn.test/expiring.mp4", 100000, 1000, watchedAt = watchedAt, imdbID = link, isSeries = true,
        epIndex = number - 1, source = "extension", providerId = "sv:p", episodeNumber = number, episodeLabel = label,
    )

    private fun detail(vararg episodes: Pair<Int, String>, isSerial: Boolean = true) = ExtDetail(
        "sv:p", url, "Show", "", null, null, null, null, null, emptyList(), null, isSerial, emptyList(), emptyList(),
        episodes.map { (number, label) ->
            ExtEpisode(number, label, "ref-$label", null, label.drop(1).take(1).toIntOrNull(), null, null, null)
        },
    )

    private val seasons = detail(1 to "S1E1", 2 to "S1E2", 1 to "S2E1", 2 to "S2E2")

    @Test fun `an episode watched on the phone is a row with everything a card shows`() {
        val tv = Tv(Store(), listOf(phone(3, "S2E1")))
        tv.sync()
        val row = tv.store.rows.single()
        assertEquals(listOf("Show", "S2E1", "poster.jpg", "Provider"),
            listOf(row.mediaName, row.title, row.image, row.currentSourceName))
        assertEquals(listOf(5000L, 100000L, 5000L), listOf(row.lastPosition, row.totalDuration, row.watchedAt))
        assertEquals(link, row.categoryid)
        assertEquals("sv:p", row.providerId)
        assertTrue(row.isSeries && row.isAnime)
        assertTrue(HistoryIdentity.needsLookup(row.session, row.isSeries))
        assertTrue(tv.sent(1).isEmpty())
    }

    @Test fun `opening that row finds the episode and keeps its position in one row`() = runBlocking {
        val tv = Tv(Store(row("ref-S2E1", 3, "S2E1")), listOf(phone(4, "S2E2")))
        tv.sync()
        val row = tv.store.rows.single { it.title == "S2E2" }
        val opened = HistoryEpisodes(tv.store) { _, _ -> seasons }.open(row.session, link)!!
        assertEquals(HistoryEpisodes.Opening("sv:p\u0001ref-S2E2", 1, 3), opened)
        assertEquals(2, tv.store.rows.size)
        val played = tv.store.rows.single { it.session == opened.session }
        assertEquals(5000L, played.lastPosition)
        assertEquals(3, played.epIndex)
        // The list on screen still has the old session after this; it opens the same episode.
        assertEquals(opened, HistoryEpisodes(tv.store) { _, _ -> seasons }.open(row.session, link))
        assertEquals(2, tv.store.rows.size)
    }

    @Test fun `an episode the title no longer has is not swapped for another`() = runBlocking {
        val tv = Tv(Store(), listOf(phone(9, "S3E1")))
        tv.sync()
        assertNull(HistoryEpisodes(tv.store) { _, _ -> seasons }.open(tv.store.rows.single().session, link))
        assertNull(HistoryEpisodes(tv.store) { _, _ -> null }.open(tv.store.rows.single().session, link))
        assertEquals(1, tv.store.rows.size)
    }

    @Test fun `the episode after a finished one is found in the title, in the order of its seasons`() = runBlocking {
        val episodes = HistoryEpisodes(Store()) { _, _ -> seasons }
        assertEquals(HistoryEpisodes.Opening("sv:p\u0001ref-S2E1", 1, 2), episodes.next(link, 3))
        assertNull(episodes.next(link, 5))
        assertNull(episodes.next("$url/without-a-source", 2))
    }

    @Test fun `a plugin's episodes are counted by their place in the list`() = runBlocking {
        val episodes = HistoryEpisodes(Store()) { provider, page ->
            seasons.takeIf { provider == "cs:Plugin" && page == url }
        }
        assertEquals(
            HistoryEpisodes.Opening("cs:Plugin\u0001ref-S1E2", 1, 1), episodes.next("cs:Plugin\u0001$url", 2),
        )
    }

    @Test fun `a series finished on the phone leaves Continue watching here, an episode offers the next`() {
        val last = phone(4, "S2E2") + mapOf("positionMs" to 99000, "extra" to mapOf("finale" to true))
        val finished = Tv(Store(), listOf(last))
        finished.sync()
        assertTrue(finished.store.rows.single().isFinale)
        assertTrue(HistoryShelf.continueWatching(finished.store.rows).isEmpty())

        val going = Tv(Store(), listOf(phone(3, "S2E1") + ("positionMs" to 99000)))
        going.sync()
        assertEquals(4, HistoryShelf.continueWatching(going.store.rows).single().next)
    }

    @Test fun `a series this TV and then the phone finished stays finished`() {
        val tv = Tv(Store(row("ref-S2E2", 4, "S2E2")), listOf(phone(4, "S2E2") + mapOf(
            "positionMs" to 99000, "extra" to mapOf("finale" to true),
        )))
        tv.sync()
        assertTrue(tv.store.rows.single().isFinale)
    }

    @Test fun `a row of the phone joins the TV's row of that episode, whichever was watched last`() = runBlocking {
        val waiting = HistoryIdentity.awaitedSession("sv:p", url, 1, "S1E1")
        val older = row("ref-S1E1", 1, "S1E1", watchedAt = 1000)
        val phoneRow = older.copy(session = waiting, watchedAt = 9000, lastPosition = 7000, totalDuration = 0)
        val store = Store(older, phoneRow)
        HistoryEpisodes(store) { _, _ -> seasons }.settle(link, seasons)
        assertEquals(listOf(7000L, 100000L, 9000L), store.rows.single().run { listOf(lastPosition, totalDuration, watchedAt) })

        val later = Store(older.copy(watchedAt = 20000), phoneRow)
        HistoryEpisodes(later) { _, _ -> seasons }.settle(link, seasons)
        assertEquals(1000L, later.rows.single().lastPosition)
    }

    @Test fun `changing profile while an episode is looked up leaves the other profile alone`() = runBlocking {
        val waiting = row("", 4, "S2E2").copy(session = HistoryIdentity.awaitedSession("sv:p", url, 4, "S2E2"))
        val stores = mapOf("a" to Store(waiting), "b" to Store())
        val all = object : WatchHistoryRepository by stores.getValue("b") {
            override fun snapshot(namespace: String?): WatchHistoryRepository = stores.getValue(namespace!!)
        }
        var profile = "a"
        HistoryEpisodes(all, { profile }) { _, _ -> profile = "b"; seasons }.open(waiting.session, link)
        assertEquals("sv:p\u0001ref-S2E2", stores.getValue("a").rows.single().session)
        assertTrue(stores.getValue("b").rows.isEmpty())
    }

    @Test fun `a film watched on the phone opens without being looked up`() {
        val tv = Tv(Store(), listOf(phoneFilm))
        tv.sync()
        val row = tv.store.rows.single()
        assertEquals("sv:p\u0001" + HistoryIdentity.filmReference(url), row.session)
        assertFalse(HistoryIdentity.needsLookup(row.session, row.isSeries))
    }

    @Test fun `a film saved here under an old reference becomes the film's one row when opened`() = runBlocking {
        val old = row("films:movie:1", 1, "Play").copy(isSeries = false, episodeNumber = null, episodeLabel = null)
        assertTrue(HistoryIdentity.needsLookup(old.session, old.isSeries))
        val film = detail(1 to "Play", isSerial = false).let { d ->
            d.copy(episodes = d.episodes.map { it.copy(mediaRef = HistoryIdentity.filmReference(url)) })
        }
        val store = Store(old, old.copy(session = "sv:p\u0001https://cdn.test/old.mp4", watchedAt = 3000, lastPosition = 9000))
        val opened = HistoryEpisodes(store) { _, _ -> film }.open(old.session, link)!!
        assertEquals("sv:p\u0001film::$url", opened.session)
        assertEquals(9000L, store.rows.single().lastPosition)
        assertEquals(opened.session, store.rows.single().session)
    }

    @Test fun `episodes older versions saved as films are not folded into one`() = runBlocking {
        val first = row("ref-S1E1", 1, "S1E1").copy(isSeries = false, episodeNumber = null, episodeLabel = null)
        val second = row("ref-S1E2", 2, "S1E2").copy(isSeries = false, episodeNumber = null, episodeLabel = null)
        val store = Store(first, second)
        assertEquals("sv:p\u0001ref-S1E2", HistoryEpisodes(store) { _, _ -> seasons }.open(second.session, link)!!.session)
        assertEquals(2, store.rows.size)
    }

    @Test fun `what was read on the phone and what this TV has no source for is not shown`() {
        val tv = Tv(
            Store(),
            listOf(
                phone(1, "Chapter 1") + ("extra" to mapOf("mediaType" to "manga")),
                phone(2, "S1E2") + mapOf("provider" to "gone", "key" to "gone|$url|e2"),
                phone(3, "S1E3") + mapOf("provider" to "cs:Plugin", "key" to "cs:Plugin|$url|e3"),
            ),
        )
        tv.sync()
        assertTrue(tv.store.rows.isEmpty())
    }

    @Test fun `the phone's mark on a last episode does not hide the row`() {
        val tv = Tv(Store(), listOf(phone(2, "S1E2") + ("extra" to mapOf("finale" to true))))
        tv.sync()
        assertEquals("S1E2", tv.store.rows.single().title)
    }

    @Test fun `rows are asked for again when the sources could not be listed`() {
        var up = false
        val tv = Tv(Store(), listOf(phone(1, "S1E1")), emptyList(), listOf(phone(1, "S1E1")), sources = {
            if (up) listOf(ExtProvider(id = "sv:p", name = "Provider", group = "server")) else null
        })
        tv.sync()
        assertTrue(tv.store.rows.isEmpty())
        up = true
        tv.sync()
        assertEquals("1970-01-01T00:00:00.000Z", tv.requests[2]["since"].asString)
        assertEquals(1, tv.store.rows.size)
    }

    @Test fun `a row written here is one the phone can open`() {
        val tv = Tv(Store(row("ref-S2E1", 3, "S2E1")))
        tv.sync()
        val sent = tv.sent(1).single()
        assertNull(sent["extra"])
        assertEquals("p", sent["provider"].asString)
        assertEquals(url, sent["contentUrl"].asString)
        assertEquals("Show", sent["title"].asString)
        assertEquals("S2E1", sent["episodeLabel"].asString)
        assertEquals(listOf(3, 2), listOf(sent["episodeNumber"].asInt, sent["episodeIndex"].asInt))
    }

    @Test fun `a plugin's row still travels whole`() {
        val plugin = row("data", 1, "Pilot").copy(
            session = "cs:X\u0001data", categoryid = "cs:X\u0001$url", providerId = "cs:X", episodeNumber = null,
        )
        val tv = Tv(Store(plugin))
        tv.sync()
        assertEquals("cs:X\u0001data", tv.sent(1).single().getAsJsonObject("extra")["session"].asString)
    }

    @Test fun `of two seasons' first episodes the one watched last is sent, and neither is lost`() {
        val first = row("ref-S1E1", 1, "S1E1", watchedAt = 2000)
        val second = row("ref-S2E1", 1, "S2E1", watchedAt = 3000)
        val tv = Tv(Store(first, second))
        tv.sync()
        assertEquals("S2E1", tv.sent(1).single()["episodeLabel"].asString)
        assertEquals(listOf(first, second), tv.store.rows)
    }

    @Test fun `the other season's row is neither moved nor deleted`() {
        val first = row("ref-S1E1", 1, "S1E1")
        val moved = Tv(Store(first), listOf(phone(1, "S2E1", index = 2)))
        moved.sync()
        assertEquals(first, moved.store.rows.single { it.session == first.session })
        assertEquals("S2E1", moved.store.rows.single { it.session != first.session }.title)

        val deleted = Tv(Store(first), listOf(phone(1, "S2E1") + ("deletedAt" to at(9))))
        deleted.sync()
        assertEquals(listOf(first), deleted.store.rows)
    }

    @Test fun `deleting one season's episode here leaves the other's when the delete comes back`() {
        val first = row("ref-S1E1", 1, "S1E1")
        val second = row("ref-S2E1", 1, "S2E1")
        val tv = Tv(Store(first, second))
        tv.answer = { request ->
            request.getAsJsonArray("items").map { it.asJsonObject }
                .filter { it.has("deletedAt") && it["key"].asString == "p|$url|e1" }
                .map { mapOf("provider" to "p", "key" to it["key"].asString, "deletedAt" to it["deletedAt"].asString) }
        }
        tv.delete(second)
        tv.sync()
        assertEquals(listOf(first), tv.store.rows)
        assertTrue(tv.sent(1).any { it.has("deletedAt") })
    }
}
