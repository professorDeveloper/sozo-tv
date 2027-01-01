package com.saikou.sozo_tv.history

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.remote.history.WatchHistorySyncClient
import com.saikou.sozo_tv.data.repository.WatchHistorySyncRepository
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class LeavingThePlayerTest {

    private class SlowStore : WatchHistoryRepository {
        private val rows = ConcurrentHashMap<String, WatchHistoryEntity>()
        override suspend fun addHistory(history: WatchHistoryEntity) { delay(150); rows[history.session] = history }
        override suspend fun removeHistory(videoUrl: String) { rows.remove(videoUrl) }
        override suspend fun isWatched(id: String) = rows.containsKey(id)
        override suspend fun getAllHistory() = rows.values.toList()
        override suspend fun getWatchHistoryByVideoUrl(videoUrl: String) = rows[videoUrl]
        override suspend fun getWatchHistoryById(id: String) = rows[id]
        override suspend fun clearAllHistory() { rows.clear() }
    }

    @Test
    fun `the sync on the way out sends the place that is still being written`() = runBlocking {
        val gson = Gson()
        val sent = CopyOnWriteArrayList<Long>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val body = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            JsonParser.parseString(body).asJsonObject.getAsJsonArray("items")
                .forEach { sent += it.asJsonObject["positionMs"].asLong }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"items":[],"serverTime":"2027-01-01T00:00:00.000Z"}""".toResponseBody()).build()
        }.build()
        val store = SlowStore()
        val profiles = ActiveProfileStore(MemoryPreferences.memoryPrefs(), gson)
        val sync = WatchHistorySyncRepository(
            MemoryPreferences.memoryPrefs(),
            WatchHistorySyncClient(http, gson, "https://api.test/api") { "token" }, store, profiles, gson,
        )

        val saving = launch {
            store.addHistory(
                WatchHistoryEntity(
                    "sv:p\u0001ref", "Pilot — Episode 1", "Show", "", "", "sv:p\u0001https://a.test/show", "", "", "",
                    0.0, 1, "", "", 1_440_000, 754_000, imdbID = "", isSeries = true, epIndex = 0,
                    source = "extension", providerId = "sv:p", episodeNumber = 1,
                )
            )
        }
        sync.syncAsync(after = saving).join()

        assertEquals(listOf(754_000L), sent)
    }
}
