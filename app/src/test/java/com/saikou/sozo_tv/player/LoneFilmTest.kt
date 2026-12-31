package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.parser.models.Data
import com.saikou.sozo_tv.parser.models.EpisodeData
import com.saikou.sozo_tv.presentation.viewmodel.isLoneFilm
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoneFilmTest {

    private fun episodes(count: Int, pages: Int? = 1) = EpisodeData(
        current_page = 1, data = List(count) { Data(episode = it + 1) }, from = null, last_page = pages,
        next_page_url = null, per_page = 100, prev_page_url = null, to = count, total = count,
    )

    @Test
    fun `a film with one thing to play starts at once`() = assertTrue(isLoneFilm(false, episodes(1)))

    @Test
    fun `a show with one episode so far keeps its page`() = assertFalse(isLoneFilm(true, episodes(1)))

    @Test
    fun `a film in several parts keeps its page`() = assertFalse(isLoneFilm(false, episodes(2)))

    @Test
    fun `nothing to play, or a title nobody named a film, keeps its page`() {
        assertFalse(isLoneFilm(false, episodes(0)))
        assertFalse(isLoneFilm(null, episodes(1)))
    }
}
