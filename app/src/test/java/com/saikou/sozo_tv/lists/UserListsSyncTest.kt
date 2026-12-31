package com.saikou.sozo_tv.lists

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.data.remote.lists.UserListKind
import com.saikou.sozo_tv.data.remote.lists.UserListKind.*
import com.saikou.sozo_tv.data.remote.lists.UserListsClient
import com.saikou.sozo_tv.data.remote.profiles.ProfileRequestScope
import com.saikou.sozo_tv.data.repository.UserListsRepository
import com.saikou.sozo_tv.domain.model.HouseholdProfile
import com.saikou.sozo_tv.history.MemoryPreferences
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class UserListsSyncTest {
    /** The account as the server keeps it: exact urls, one status per title, a list per profile. */
    private class Account : Interceptor {
        val gson = Gson()
        val lists = mutableMapOf<Pair<String?, UserListKind>, List<UserListItem>>()
        val writes = mutableListOf<String>()
        var down = false
        var refusesWrites = false
        var refuse: String? = null

        fun list(kind: UserListKind, profile: String? = null) = lists[profile to kind].orEmpty()
        fun urls(kind: UserListKind, profile: String? = null) = list(kind, profile).map { it.contentUrl }

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            if (down) throw IOException("offline")
            val profile = request.tag(ProfileRequestScope::class.java)?.id
            val kind = UserListKind.entries.first { request.url.encodedPath.endsWith(it.path) }
            val body = request.body?.let { Buffer().apply(it::writeTo).readUtf8() }
            var code = if (refusesWrites && request.method != "GET") 503 else 200
            var answer = "{}"
            if (request.method == "GET") {
                answer = gson.toJson(mapOf("items" to list(kind, profile)))
            } else if (code == 200) {
                val item = gson.fromJson(JsonParser.parseString(body), UserListItem::class.java)
                writes += "${request.method} ${kind.slug} ${item.contentUrl}"
                when {
                    item.contentUrl == refuse -> code = 400
                    request.method == "DELETE" -> drop(kind, item, profile)
                    else -> {
                        kind.replaces.forEach { drop(it, item, profile) }
                        drop(kind, item, profile)
                        lists[profile to kind] = (listOf(item) + list(kind, profile)).take(kind.limit)
                    }
                }
            }
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
                .message("-").body(answer.toResponseBody()).build()
        }

        private fun drop(kind: UserListKind, item: UserListItem, profile: String?) {
            lists[profile to kind] = list(kind, profile).filterNot { it.contentUrl == item.contentUrl }
        }
    }

    private val server = Account()
    private val prefs = MemoryPreferences.memoryPrefs()
    private val profiles = ActiveProfileStore(MemoryPreferences.memoryPrefs(), Gson())
    private var user: String? = null
    private var bookmarks = emptyList<UserListItem>()

    private fun open() = UserListsRepository(
        prefs,
        UserListsClient(
            OkHttpClient.Builder().addInterceptor(server).build(), Gson(), "https://example.test/api",
        ) { user?.let { "token" } },
        profiles, Gson(), { user }, { bookmarks },
    )

    private fun item(url: String) = UserListItem("p", url, "Title $url")
    private fun UserListsRepository.urls(kind: UserListKind) = cached(kind).map { it.contentUrl }

    @Test fun `titles saved on the phone show here`() = runBlocking {
        user = "me"
        server.lists[null to FAVORITES] = listOf(item("a"))
        server.lists[null to DROPPED] = listOf(item("b"))
        val lists = open()
        assertTrue(lists.sync())
        assertEquals(listOf("a"), lists.urls(FAVORITES))
        assertEquals(setOf(DROPPED), lists.holding(listOf("b/")))
    }

    @Test fun `a title saved here reaches the account`() = runBlocking {
        user = "me"
        val lists = open()
        lists.add(FAVORITES, item("a"))
        lists.add(WATCH_LATER, item("a"))
        lists.add(WATCHING, item("a"))
        assertEquals(listOf("a"), server.urls(FAVORITES))
        assertEquals(listOf("a"), server.urls(WATCHING))
        assertTrue(server.urls(WATCH_LATER).isEmpty())
        assertTrue(lists.urls(WATCH_LATER).isEmpty())
        lists.remove(FAVORITES, "a/")
        assertTrue(server.urls(FAVORITES).isEmpty())
    }

    @Test fun `an edit made with no network is sent when it is back, even after a restart`() = runBlocking {
        user = "me"
        server.lists[null to FAVORITES] = listOf(item("old"))
        val before = open()
        before.sync()
        server.down = true
        before.add(FAVORITES, item("new"))
        before.remove(FAVORITES, "old")
        assertFalse(before.sync())
        assertEquals(listOf("new"), before.urls(FAVORITES))

        server.down = false
        val after = open()
        assertTrue(after.sync())
        assertEquals(listOf("new"), server.urls(FAVORITES))
        assertEquals(listOf("new"), after.urls(FAVORITES))
    }

    @Test fun `reading the account does not undo an edit it has not accepted`() = runBlocking {
        user = "me"
        server.lists[null to FAVORITES] = listOf(item("old"))
        val lists = open()
        lists.sync()
        server.refusesWrites = true
        lists.remove(FAVORITES, "old")
        lists.add(FAVORITES, item("new"))
        lists.refresh(FAVORITES)
        assertEquals(listOf("new"), lists.urls(FAVORITES))
        assertEquals(listOf("old"), server.urls(FAVORITES))
        server.refusesWrites = false
        lists.sync()
        assertEquals(listOf("new"), server.urls(FAVORITES))
    }

    @Test fun `statuses changed several times offline end up on the account as they are here`() = runBlocking {
        user = "me"
        server.lists[null to WATCHED] = listOf(item("a"), item("b"))
        val lists = open()
        lists.sync()
        server.down = true
        lists.add(WATCHING, item("a"))
        lists.add(WATCH_LATER, item("a"))
        lists.add(WATCHING, item("b"))
        lists.remove(WATCHING, "b")
        assertEquals(setOf(WATCH_LATER), lists.holding(listOf("a")))
        assertTrue(lists.holding(listOf("b")).isEmpty())

        server.down = false
        lists.sync()
        assertEquals(setOf(WATCH_LATER), lists.holding(listOf("a")))
        assertTrue(lists.holding(listOf("b")).isEmpty())
        assertTrue(server.urls(WATCHED).isEmpty())
        assertEquals(listOf("a"), server.urls(WATCH_LATER))
    }

    @Test fun `signed out, everything stays here`() = runBlocking {
        val lists = open()
        lists.add(FAVORITES, item("a"))
        lists.add(WATCHING, item("a"))
        lists.add(WATCHED, item("a"))
        assertFalse(lists.sync())
        assertEquals(listOf("a"), lists.urls(FAVORITES))
        assertEquals(setOf(FAVORITES, WATCHED), lists.holding(listOf("a")))
        assertTrue(server.writes.isEmpty())
    }

    @Test fun `signing in merges what was saved here once`() = runBlocking {
        bookmarks = listOf(item("bookmark"), item("both"))
        val lists = open()
        lists.add(FAVORITES, item("a"))
        lists.add(DROPPED, item("placed"))
        lists.add(FAVORITES, item("undone"))
        lists.remove(FAVORITES, "undone")

        user = "me"
        server.lists[null to FAVORITES] = listOf(item("both"), item("phone"))
        server.lists[null to WATCHED] = listOf(item("placed"))
        assertTrue(lists.sync())
        assertEquals(setOf("bookmark", "both", "a", "phone"), server.urls(FAVORITES).toSet())
        assertEquals(4, server.urls(FAVORITES).size)
        assertEquals(server.urls(FAVORITES).toSet(), lists.urls(FAVORITES).toSet())
        assertEquals(listOf("placed"), server.urls(WATCHED))
        assertTrue(server.urls(DROPPED).isEmpty())
        assertEquals(setOf(WATCHED), lists.holding(listOf("placed")))

        val sent = server.writes.size
        lists.sync()
        open().sync()
        assertEquals(sent, server.writes.size)
    }

    @Test fun `a title removed on the phone does not come back from old bookmarks`() = runBlocking {
        user = "me"
        bookmarks = listOf(item("a"))
        open().sync()
        assertEquals(listOf("a"), server.urls(FAVORITES))
        server.lists[null to FAVORITES] = emptyList()
        val lists = open()
        lists.sync()
        assertTrue(lists.items(FAVORITES).isEmpty())
        assertTrue(server.urls(FAVORITES).isEmpty())
    }

    @Test fun `a failed merge is finished later`() = runBlocking {
        bookmarks = listOf(item("a"), item("b"))
        user = "me"
        server.down = true
        val lists = open()
        assertFalse(lists.sync())
        assertEquals(listOf("a", "b"), lists.urls(FAVORITES))
        server.down = false
        assertTrue(lists.sync())
        assertEquals(setOf("a", "b"), server.urls(FAVORITES).toSet())
    }

    @Test fun `one refused title does not hold up the rest`() = runBlocking {
        user = "me"
        server.refuse = "bad"
        server.down = true
        val lists = open()
        lists.add(FAVORITES, item("bad"))
        lists.add(FAVORITES, item("good"))
        server.down = false
        lists.sync()
        assertEquals(listOf("good"), server.urls(FAVORITES))
        assertEquals(setOf("bad", "good"), lists.urls(FAVORITES).toSet())
    }

    @Test fun `a full list on the account loses nothing to the merge`() = runBlocking {
        val lists = open()
        lists.add(FAVORITES, item("mine"))
        user = "me"
        server.lists[null to FAVORITES] = List(FAVORITES.limit) { item("t$it") }
        lists.sync()
        assertTrue("t199" in server.urls(FAVORITES))
        assertFalse("mine" in server.urls(FAVORITES))
        assertTrue("mine" in lists.urls(FAVORITES))
    }

    @Test fun `the next account gets nothing of the last one`() = runBlocking {
        user = "me"
        bookmarks = listOf(item("bookmark"))
        val lists = open()
        lists.sync()
        server.down = true
        lists.add(FAVORITES, item("private"))
        lists.clear()
        assertTrue(lists.items(FAVORITES).isEmpty())

        server.down = false
        server.lists.clear()
        user = "you"
        lists.sync()
        assertTrue(server.urls(FAVORITES).isEmpty())
        assertTrue(lists.urls(FAVORITES).isEmpty())
    }

    @Test fun `an edit waiting for one account is not sent to another`() = runBlocking {
        user = "me"
        server.down = true
        val lists = open()
        lists.add(FAVORITES, item("mine"))
        server.down = false
        user = "you"
        lists.sync()
        assertTrue(server.urls(FAVORITES).isEmpty())
        assertTrue(lists.urls(FAVORITES).isEmpty())
    }

    @Test fun `each profile has its own lists`() = runBlocking {
        user = "me"
        profiles.set(HouseholdProfile("kid", "Kid", isKids = true))
        val lists = open()
        lists.add(FAVORITES, item("cartoon"))
        assertEquals(listOf("cartoon"), server.urls(FAVORITES, "kid"))
        profiles.set(HouseholdProfile("main", "Main", isDefault = true))
        assertTrue(lists.urls(FAVORITES).isEmpty())
        lists.sync()
        assertTrue(server.urls(FAVORITES, "main").isEmpty())
        profiles.set(HouseholdProfile("kid", "Kid", isKids = true))
        assertEquals(listOf("cartoon"), lists.urls(FAVORITES))
    }
}
