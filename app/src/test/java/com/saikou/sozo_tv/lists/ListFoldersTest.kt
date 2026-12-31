package com.saikou.sozo_tv.lists

import com.google.gson.Gson
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.remote.lists.ListFolder
import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.data.remote.lists.UserListsClient
import com.saikou.sozo_tv.data.remote.profiles.ProfileRequestScope
import com.saikou.sozo_tv.data.repository.UserListsRepository
import com.saikou.sozo_tv.domain.lists.ListRules
import com.saikou.sozo_tv.domain.model.HouseholdProfile
import com.saikou.sozo_tv.history.MemoryPreferences
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ListFoldersTest {

    private val answers = mutableMapOf<String?, Pair<Int, String>?>()
    private val asked = mutableListOf<String>()
    private val profiles = ActiveProfileStore(MemoryPreferences.memoryPrefs(), Gson())
    private var user: String? = "me"

    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        asked += "${request.method} ${request.url.encodedPath}"
        val (code, body) = answers[request.tag(ProfileRequestScope::class.java)?.id] ?: throw IOException("offline")
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("-")
            .body(body.toResponseBody()).build()
    }.build()

    private val lists = UserListsRepository(
        MemoryPreferences.memoryPrefs(),
        UserListsClient(http, Gson(), "https://example.test/api") { user?.let { "token" } },
        profiles, Gson(), { user },
    )

    private val two = """{"folders":[
        {"id":"evening-1","name":"Evening","items":[{"provider":"p","contentUrl":"https://s/a"}],"deletedAt":null},
        {"id":"gone-0001","name":"","items":[],"deletedAt":"2026-12-30T10:00:00.000Z"}
    ],"serverTime":"2026-12-31T10:00:00.000Z"}"""

    @Test
    fun `folders made on the phone are read, deleted ones are not`() = runBlocking {
        answers[null] = 200 to two
        assertTrue(lists.refreshFolders())
        assertEquals(listOf("Evening"), lists.folders().map { it.name })
        assertEquals(listOf("GET /api/auth/list-folders"), asked)
    }

    @Test
    fun `a server without folders changes nothing`() = runBlocking {
        answers[null] = 404 to "<html>Cannot GET /api/auth/list-folders</html>"
        assertFalse(lists.refreshFolders())
        assertTrue(lists.folders().isEmpty())
    }

    @Test
    fun `the folders last read stay when the account cannot be reached`() = runBlocking {
        answers[null] = 200 to two
        lists.refreshFolders()
        answers[null] = null
        assertFalse(lists.refreshFolders())
        assertEquals(1, lists.folders().size)
        lists.clear()
        assertTrue(lists.folders().isEmpty())
    }

    @Test
    fun `every profile has its own folders, and a guest has none`() = runBlocking {
        answers[null] = 200 to two
        answers["kid"] = 200 to """{"folders":[]}"""
        lists.refreshFolders()
        profiles.set(HouseholdProfile(id = "kid", name = "Kid", avatar = null, color = null, isKids = true, isDefault = false))
        assertTrue(lists.folders().isEmpty())
        user = null
        asked.clear()
        assertFalse(lists.refreshFolders())
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a folder shows its titles in the order of the list`() {
        val saved = listOf("https://s/c", "https://s/a", "https://s/b").map { UserListItem("p", it, "Title") }
        val folder = ListFolder("evening-1", "Evening", listOf("https://s/b/", "https://s/c", "https://s/x").map { UserListItem("p", it) })
        assertEquals(listOf("https://s/c", "https://s/b"), ListRules.inFolder(saved, folder).map { it.contentUrl })
        assertTrue(ListRules.inFolder(saved, ListFolder("empty-001", "Empty")).isEmpty())
    }
}
