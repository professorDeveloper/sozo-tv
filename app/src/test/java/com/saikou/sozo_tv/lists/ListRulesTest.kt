package com.saikou.sozo_tv.lists

import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.data.remote.lists.UserListKind
import com.saikou.sozo_tv.data.remote.lists.UserListKind.*
import com.saikou.sozo_tv.domain.lists.AccountSource
import com.saikou.sozo_tv.domain.lists.ListChange
import com.saikou.sozo_tv.domain.lists.ListRules
import org.junit.Assert.*
import org.junit.Test

class ListRulesTest {
    private fun item(url: String) = UserListItem("p", url, url)
    private fun guest(kind: UserListKind, url: String, added: Boolean = true) =
        ListChange(kind, added, item(url))
    private fun mine(kind: UserListKind, url: String, added: Boolean = true) =
        ListChange(kind, added, item(url), "me")

    @Test fun `a title has one status, and My List is not one`() {
        for (kind in UserListKind.STATUSES) {
            assertFalse(kind in kind.replaces)
            assertFalse(FAVORITES in kind.replaces)
        }
        assertEquals(setOf(WATCHING, WATCH_LATER, DROPPED), WATCHED.replaces)
        assertEquals(setOf(WATCHING, DROPPED), WATCH_LATER.replaces)
        assertTrue(FAVORITES.replaces.isEmpty())
    }

    @Test fun `joining a list leaves the ones it replaces`() {
        val change = mine(WATCHING, "a")
        assertEquals(listOf(item("a"), item("b")), ListRules.apply(WATCHING, listOf(item("b")), change))
        assertEquals(listOf(item("b")), ListRules.apply(WATCH_LATER, listOf(item("a"), item("b")), change))
        assertEquals(listOf(item("a")), ListRules.apply(FAVORITES, listOf(item("a")), change))
    }

    @Test fun `leaving a list touches no other`() {
        val change = mine(WATCHING, "a", added = false)
        assertTrue(ListRules.apply(WATCHING, listOf(item("a")), change).isEmpty())
        assertEquals(listOf(item("a")), ListRules.apply(WATCHED, listOf(item("a")), change))
    }

    @Test fun `the last slash does not make another title`() {
        val change = mine(FAVORITES, "https://x/a/")
        assertEquals(listOf(item("https://x/a")), ListRules.apply(FAVORITES, listOf(item("https://x/a")), change))
        assertFalse(ListRules.same("", ""))
        assertFalse(ListRules.same(null, null))
    }

    @Test fun `an edit is forgotten once a later one covers all it did`() {
        val pending = listOf(mine(WATCHING, "a"), mine(WATCHED, "b"))
        assertEquals(
            listOf(mine(WATCHED, "b"), mine(DROPPED, "a")),
            ListRules.record(pending, mine(DROPPED, "a")),
        )
        assertEquals(
            listOf(mine(FAVORITES, "a", added = false)),
            ListRules.record(listOf(mine(FAVORITES, "a")), mine(FAVORITES, "a", added = false)),
        )
    }

    @Test fun `an edit that also ended another status is still sent`() {
        val watching = mine(WATCHING, "a")
        for (next in listOf(mine(WATCH_LATER, "a"), mine(WATCHING, "a", added = false))) {
            assertEquals(listOf(watching, next), ListRules.record(listOf(watching), next))
        }
    }

    @Test fun `of a guest's statuses only the last is kept`() {
        assertEquals(
            listOf(guest(WATCH_LATER, "a")),
            ListRules.record(listOf(guest(WATCHING, "a")), guest(WATCH_LATER, "a")),
        )
    }

    @Test fun `a guest taking a title back leaves nothing to send`() {
        val pending = ListRules.record(emptyList(), guest(FAVORITES, "a"))
        assertTrue(ListRules.record(pending, guest(FAVORITES, "a", added = false)).isEmpty())
    }

    private fun account(vararg lists: Pair<UserListKind, List<UserListItem>>) =
        UserListKind.entries.associateWith { emptyList<UserListItem>() } + lists

    private fun settled(change: ListChange, vararg lists: Pair<UserListKind, List<UserListItem>>) =
        ListRules.settle(listOf(change), account(*lists), "me")

    @Test fun `a guest edit only fills gaps`() {
        assertEquals(listOf(mine(WATCHING, "a")), settled(guest(WATCHING, "a")))
        assertTrue(settled(guest(FAVORITES, "a"), FAVORITES to listOf(item("a/"))).isEmpty())
        assertTrue(settled(guest(WATCH_LATER, "a"), WATCHED to listOf(item("a"))).isEmpty())
        assertEquals(listOf(mine(FAVORITES, "a")), settled(guest(FAVORITES, "a"), WATCHED to listOf(item("a"))))
    }

    @Test fun `guest edits stop at the size of the list instead of pushing titles off it`() {
        val almost = account(FAVORITES to List(FAVORITES.limit - 1) { item("t$it") })
        assertEquals(
            listOf(mine(FAVORITES, "a"), guest(FAVORITES, "b")),
            ListRules.settle(listOf(guest(FAVORITES, "a"), guest(FAVORITES, "b")), almost, "me"),
        )
        assertEquals(listOf(guest(FAVORITES, "a")), ListRules.settle(listOf(guest(FAVORITES, "a")), emptyMap(), "me"))
    }

    @Test fun `what the viewer did while signed in is never dropped`() {
        val full = FAVORITES to List(FAVORITES.limit) { item("t$it") }
        assertEquals(listOf(mine(FAVORITES, "a")), settled(mine(FAVORITES, "a"), full))
        assertEquals(listOf(mine(DROPPED, "a")), settled(mine(DROPPED, "a"), WATCHED to listOf(item("a"))))
    }

    @Test fun `source ids read the same on the phone`() {
        assertEquals("uzmovi", AccountSource.onAccount("sv:uzmovi"))
        assertEquals("sv:uzmovi", AccountSource.onTv("uzmovi"))
        for (id in listOf("cs:Plugin", "an:123", "jf:home")) {
            assertEquals(id, AccountSource.onAccount(id))
            assertEquals(id, AccountSource.onTv(id))
        }
        assertEquals("sv:uzmovi", AccountSource.onTv("sv:uzmovi"))
        assertTrue(AccountSource.isReader("mn:mangadex"))
        assertFalse(AccountSource.isReader("uzmovi"))
        assertFalse(AccountSource.isReader(null))
    }
}
