package com.saikou.sozo_tv.data.remote.lists

/**
 * The lists a profile keeps on its account.
 *
 * [slug], [limit] and [replaces] MUST match the server (`authService.USER_LISTS`,
 * `FAVORITES_LIMIT`, `LIST_LIMIT`, `LIST_REPLACES`) and the Flutter enum of the same name.
 */
enum class UserListKind(val slug: String, val path: String, val limit: Int) {
    FAVORITES("favorites", "/auth/favorites", 200),
    WATCH_LATER("watch-later", "/auth/lists/watch-later", 500),
    WATCHED("watched", "/auth/lists/watched", 500),
    WATCHING("watching", "/auth/lists/watching", 500),
    DROPPED("dropped", "/auth/lists/dropped", 500);

    /** The lists a title leaves when it joins this one: it has one status. */
    val replaces: Set<UserListKind>
        get() = when (this) {
            FAVORITES -> emptySet()
            WATCH_LATER -> setOf(WATCHING, DROPPED)
            WATCHED -> setOf(WATCH_LATER, WATCHING, DROPPED)
            WATCHING -> setOf(WATCH_LATER, WATCHED, DROPPED)
            DROPPED -> setOf(WATCH_LATER, WATCHED, WATCHING)
        }

    companion object {
        /** Where a title stands, in the order the phone offers them. */
        val STATUSES = listOf(WATCHING, WATCH_LATER, WATCHED, DROPPED)
    }
}
