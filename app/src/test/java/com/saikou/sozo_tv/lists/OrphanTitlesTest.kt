package com.saikou.sozo_tv.lists

import com.saikou.sozo_tv.data.local.entity.AnimeBookmark
import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.presentation.viewmodel.BookmarkViewModel
import org.junit.Assert.*
import org.junit.Test

class OrphanTitlesTest {
    @Test fun `an old bookmark stays until the title is saved again`() {
        val old = listOf(
            AnimeBookmark(5, "Death Note", image = "d.jpg"),
            AnimeBookmark(6, "Bleach", image = "b.jpg"),
            AnimeBookmark(7, " ", image = ""),
        )
        val shown = BookmarkViewModel.unsaved(old, listOf(UserListItem("p", "u", "BLEACH!")))
        assertEquals(listOf("Death Note"), shown.map { it.title })
        assertNull(shown.single().contentUrl)
    }

    @Test fun `titles in a script that cannot be compared are all kept`() {
        val old = listOf(AnimeBookmark(5, "進撃の巨人", image = ""))
        assertEquals(1, BookmarkViewModel.unsaved(old, listOf(UserListItem("p", "u", "鬼滅の刃"))).size)
    }
}
