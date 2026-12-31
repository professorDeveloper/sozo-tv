package com.saikou.sozo_tv.lists

import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.data.remote.lists.UserListKind
import com.saikou.sozo_tv.data.remote.lists.UserListKind.*
import com.saikou.sozo_tv.domain.lists.AccountSource
import com.saikou.sozo_tv.domain.lists.ListChange
import com.saikou.sozo_tv.domain.lists.ListRules
import com.saikou.sozo_tv.domain.lists.ListRules.Answer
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

    @Test fun `only the last word on a title is kept`() {
        val pending = listOf(mine(WATCHING, "a"), mine(WATCHED, "b"))
        assertEquals(
            listOf(mine(WATCHED, "b"), mine(DROPPED, "a")),
            ListRules.record(pending, mine(DROPPED, "a")),
        )
        assertEquals(
            listOf(mine(WATCHED, "b"), mine(WATCHING, "a", added = false)),
            ListRules.record(pending, mine(WATCHING, "a", added = false)),
        )
    }

    @Test fun `a guest taking a title back leaves nothing to send`() {
        val pending = ListRules.record(emptyList(), guest(FAVORITES, "a"))
        assertTrue(ListRules.record(pending, guest(FAVORITES, "a", added = false)).isEmpty())
    }

    @Test fun `a guest edit only fills gaps`() {
        val account = UserListKind.entries.associateWith { emptyList<UserListItem>() }
        assertEquals(Answer.SEND, ListRules.answer(guest(WATCHING, "a"), account))
        assertEquals(
            Answer.SETTLED,
            ListRules.answer(guest(FAVORITES, "a"), account + (FAVORITES to listOf(item("a/")))),
        )
        assertEquals(
            Answer.SETTLED,
            ListRules.answer(guest(WATCH_LATER, "a"), account + (WATCHED to listOf(item("a")))),
        )
        assertEquals(
            Answer.SEND,
            ListRules.answer(guest(FAVORITES, "a"), account + (WATCHED to listOf(item("a")))),
        )
    }

    @Test fun `a guest edit waits rather than push a title off a full list`() {
        val full = List(FAVORITES.limit) { item("t$it") }
        assertEquals(Answer.WAIT, ListRules.answer(guest(FAVORITES, "a"), mapOf(FAVORITES to full)))
        assertEquals(Answer.WAIT, ListRules.answer(guest(FAVORITES, "a"), emptyMap()))
        assertEquals(Answer.SEND, ListRules.answer(mine(FAVORITES, "a"), mapOf(FAVORITES to full)))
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
