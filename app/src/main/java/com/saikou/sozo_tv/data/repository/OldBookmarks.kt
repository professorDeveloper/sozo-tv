package com.saikou.sozo_tv.data.repository

import com.saikou.sozo_tv.data.extensions.ExtensionContentRegistry
import com.saikou.sozo_tv.data.local.database.ProfileDatabaseProvider
import com.saikou.sozo_tv.data.local.entity.AnimeBookmark
import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.domain.lists.AccountSource
import com.saikou.sozo_tv.utils.LocalData
import com.saikou.sozo_tv.utils.SearchRelevance

/** The titles this TV bookmarked by number, before My List moved to the account. Read only. */
class OldBookmarks(private val databases: ProfileDatabaseProvider) {

    /** @property orphans rows whose page is no longer known; only their title can be searched. */
    data class Split(val portable: List<UserListItem>, val orphans: List<AnimeBookmark>)

    suspend fun load(namespace: String?): Split =
        split(
            databases.database(namespace).movieDao().getAllBookmarks(),
            LocalData.anime404,
            ExtensionContentRegistry::resolve,
        )

    companion object {
        /**
         * The first bookmarks were numbered by AniList and TMDB, and those numbers run into the
         * registry's own. A row is only taken for the page its number leads to when the two also
         * agree on the title or the poster.
         */
        fun split(
            rows: List<AnimeBookmark>,
            placeholder: String,
            page: (Int) -> ExtensionContentRegistry.Entry?,
        ): Split {
            fun poster(image: String?) = image?.takeIf { it.isNotBlank() && it != placeholder }
            val portable = mutableListOf<UserListItem>()
            val orphans = mutableListOf<AnimeBookmark>()
            rows.sortedByDescending { it.id }.forEach { row ->
                val entry = page(row.id)?.takeIf {
                    it.url.isNotBlank() &&
                        ((poster(row.image) != null && row.image == it.thumbnail) || sameTitle(it.title, row.title))
                }
                if (entry == null) orphans += row
                else portable += UserListItem(
                    provider = AccountSource.onAccount(entry.provider),
                    contentUrl = entry.url,
                    title = row.title.ifBlank { entry.title.orEmpty() },
                    thumbnail = poster(row.image) ?: poster(entry.thumbnail),
                )
            }
            return Split(portable, orphans)
        }

        private fun sameTitle(a: String?, b: String): Boolean {
            val here = SearchRelevance.normalize(a.orEmpty())
            val there = SearchRelevance.normalize(b)
            if (here.isEmpty() || there.isEmpty()) return false
            return here == there || here.startsWith("$there ") || there.startsWith("$here ")
        }
    }
}
