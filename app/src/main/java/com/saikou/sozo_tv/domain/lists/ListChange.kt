package com.saikou.sozo_tv.domain.lists

import com.saikou.sozo_tv.data.remote.lists.ListFolder
import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.data.remote.lists.UserListKind

/**
 * One edit the account has not confirmed yet.
 *
 * [account] is the user it was made under, null when nobody was signed in. A guest's edits join
 * whichever account signs in next; another account's never do.
 */
data class ListChange(
    val kind: UserListKind,
    val added: Boolean,
    val item: UserListItem,
    val account: String? = null,
)

/** How a list kept in two places is put back together. No storage, no network. */
object ListRules {

    /** The server treats one url with and without its last slash as the same title. */
    fun same(a: String?, b: String?): Boolean =
        !a.isNullOrBlank() && a.trimEnd('/') == b?.trimEnd('/')

    fun List<UserListItem>.holds(url: String?): Boolean = any { same(it.contentUrl, url) }

    /** The [items] a folder keeps, in the list's own order. */
    fun inFolder(items: List<UserListItem>, folder: ListFolder): List<UserListItem> {
        val kept = folder.items.orEmpty()
        return items.filter { kept.holds(it.contentUrl) }
    }

    /** [items] of [kind] once [change] has been made. */
    fun apply(kind: UserListKind, items: List<UserListItem>, change: ListChange): List<UserListItem> {
        val url = change.item.contentUrl
        return when {
            change.added && change.kind == kind ->
                if (items.holds(url)) items else listOf(change.item) + items

            change.kind == kind || (change.added && kind in change.kind.replaces) ->
                items.filterNot { same(it.contentUrl, url) }

            else -> items
        }
    }

    fun overlay(
        kind: UserListKind,
        items: List<UserListItem>,
        changes: List<ListChange>,
    ): List<UserListItem> = changes.fold(items) { list, change -> apply(kind, list, change) }

    /** [pending] with [change] made after it, oldest first, without what no longer matters. */
    fun record(pending: List<ListChange>, change: ListChange): List<ListChange> {
        val rest = pending.filterNot { past ->
            same(past.item.contentUrl, change.item.contentUrl) &&
                if (change.account == null) outdates(change, past) else covers(change, past)
        }
        // A guest who changes their mind takes back their own edit. Sent later as a removal it
        // would delete the title from an account they had not even signed in to.
        return if (!change.added && change.account == null) rest else rest + change
    }

    /** Every list [past] touched ends up the same without it. "Watching" also ended "Watched". */
    private fun covers(change: ListChange, past: ListChange): Boolean =
        change.touches().containsAll(past.touches())

    /** A guest's edits are not replayed in order, so of those that disagree only the last is kept. */
    private fun outdates(change: ListChange, past: ListChange): Boolean =
        past.kind == change.kind || (change.added && past.kind in change.kind.replaces)

    private fun ListChange.touches() = if (added) kind.replaces + kind else setOf(kind)

    /**
     * [pending] once the account's lists are known.
     *
     * An edit made while signed in is the viewer's last word and stays. A guest's edit only fills
     * gaps: it is dropped when the account has already placed the title, waits when its list is
     * full rather than push the oldest title off, and otherwise becomes [user]'s own.
     */
    fun settle(
        pending: List<ListChange>,
        account: Map<UserListKind, List<UserListItem>>,
        user: String,
    ): List<ListChange> {
        val room = account.mapValuesTo(mutableMapOf()) { (kind, items) -> kind.limit - items.size }
        return pending.mapNotNull { change ->
            val left = room[change.kind] ?: 0
            when {
                change.account != null -> change
                isPlaced(change, account) -> null
                left <= 0 -> change
                else -> {
                    room[change.kind] = left - 1
                    change.copy(account = user)
                }
            }
        }
    }

    private fun isPlaced(change: ListChange, account: Map<UserListKind, List<UserListItem>>): Boolean =
        account.any { (kind, items) ->
            (kind == change.kind || kind in change.kind.replaces || change.kind in kind.replaces) &&
                items.holds(change.item.contentUrl)
        }
}
