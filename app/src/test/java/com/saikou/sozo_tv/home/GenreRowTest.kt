package com.saikou.sozo_tv.home

import com.saikou.sozo_tv.domain.model.GenreModel
import com.saikou.sozo_tv.presentation.viewmodel.genreRow
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class GenreRowTest {

    private fun row(loaded: Result<List<GenreModel>>) = genreRow(loaded) { it }.list.map { it.content.title }

    @Test
    fun `genres that did not load leave an empty row, not an error`() {
        assertEquals(emptyList<String>(), row(Result.failure(IOException("timeout"))))
    }

    @Test
    fun `the genres keep their order`() {
        assertEquals(listOf("Drama", "Action"), row(Result.success(listOf(GenreModel("Drama", ""), GenreModel("Action", "")))))
    }
}
