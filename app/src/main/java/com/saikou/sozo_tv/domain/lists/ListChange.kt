package com.saikou.sozo_tv.domain.lists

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

    enum class Answer { SEND, SETTLED, WAIT }

    /** The server treats one url with and without its last slash as the same title. */
    fun same(a: String?, b: String?): Boolean =
        !a.isNullOrBlank() && a.trimEnd('/') == b?.trimEnd('/')

    fun List<UserListItem>.holds(url: String?): Boolean = any { same(it.contentUrl, url) }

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

    /** Only the last word on a title is kept, oldest first. */
    fun record(pending: List<ListChange>, change: ListChange): List<ListChange> {
        val rest = pending.filterNot {
            same(it.item.contentUrl, change.item.contentUrl) &&
                (it.kind == change.kind || (change.added && it.added && it.kind in change.kind.replaces))
        }
        // A guest who changes their mind takes back their own edit. Sent later as a removal it
        // would delete the title from an account they had not even signed in to.
        return if (!change.added && change.account == null) rest else rest + change
    }

    /**
     * What to do about [change] now that the account's lists are known.
     *
     * An edit made while signed in is the viewer's last word and is always sent. A guest's edit
     * only fills gaps: it must not move a title the account already placed, nor push the oldest
     * title off a full list.
     */
    fun answer(change: ListChange, account: Map<UserListKind, List<UserListItem>>): Answer {
        if (change.account != null) return Answer.SEND
        val own = account[change.kind] ?: return Answer.WAIT
        val url = change.item.contentUrl
        val placed = account.any { (kind, items) ->
            (kind == change.kind || kind in change.kind.replaces || change.kind in kind.replaces) &&
                items.holds(url)
        }
        return when {
            placed -> Answer.SETTLED
            own.size >= change.kind.limit -> Answer.WAIT
            else -> Answer.SEND
        }
    }
}
