package com.saikou.sozo_tv.home

import com.saikou.sozo_tv.domain.model.MainModel
import com.saikou.sozo_tv.domain.model.SearchResults
import com.saikou.sozo_tv.presentation.viewmodel.TitlePages
import com.saikou.sozo_tv.utils.UiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class TitlePagesTest {

    private class Asked(val request: SearchResults, val answer: CompletableDeferred<Result<SearchResults>>)

    private val asked = mutableListOf<Asked>()
    private val pages = TitlePages(CoroutineScope(Dispatchers.Unconfined)) { request ->
        Asked(request, CompletableDeferred()).also { asked += it }.answer.await()
    }

    private fun choice(genre: String) = SearchResults(false, 1, genre, null)

    private fun title(id: Int) = MainModel(
        id = id, title = "t$id", image = "", genres = null, studios = null, averageScore = 0,
    )

    private fun Asked.give(vararg ids: Int, more: Boolean = true) {
        answer.complete(Result.success(request.copy(hasNextPage = more, results = ids.map(::title))))
    }

    private val shown get() = (pages.state.value as UiState.Success).data.map { it.id }

    @Test
    fun `five cards asking for the next page get it once`() {
        pages.open(choice("drama"))
        asked.last().give(1, 2)
        repeat(5) { pages.more() }
        assertEquals(listOf(1, 2), asked.map { it.request.currentPage })
        asked.last().give(3, 4)
        assertEquals(listOf(1, 2, 3, 4), shown)
    }

    @Test
    fun `a genre left before it loaded adds nothing to the next one`() {
        pages.open(choice("drama"))
        pages.open(choice("action"))
        asked[1].give(10)
        asked[0].give(1)
        assertEquals(listOf(10), shown)
    }

    @Test
    fun `a next page of the genre that was left adds nothing either`() {
        pages.open(choice("drama"))
        asked[0].give(1)
        pages.more()
        pages.open(choice("action"))
        asked[2].give(10)
        asked[1].give(2)
        assertEquals(listOf(10), shown)
    }

    @Test
    fun `opening again starts from the first page`() {
        pages.open(choice("drama"))
        asked.last().give(1, 2)
        pages.open(choice("drama"))
        asked.last().give(1, 2)
        assertEquals(listOf(1, 2), shown)
        assertEquals(listOf(1, 1), asked.map { it.request.currentPage })
    }

    @Test
    fun `a title two pages both hold is one card`() {
        pages.open(choice("drama"))
        asked.last().give(1, 2)
        pages.more()
        asked.last().give(2, 3)
        assertEquals(listOf(1, 2, 3), shown)
    }

    @Test
    fun `a page that brings nothing new is the last`() {
        pages.open(choice("drama"))
        asked.last().give(1, 2)
        pages.more()
        asked.last().give(1, 2)
        pages.more()
        assertEquals(2, asked.size)
    }

    @Test
    fun `a next page that failed is asked for again`() {
        pages.open(choice("drama"))
        asked.last().give(1)
        pages.more()
        asked.last().answer.complete(Result.failure(IOException("offline")))
        assertEquals(listOf(1), shown)
        pages.more()
        assertEquals(2, asked.last().request.currentPage)
        asked.last().give(2)
        assertEquals(listOf(1, 2), shown)
    }

    @Test
    fun `nothing and failure are both told`() {
        pages.open(choice("drama"))
        asked.last().give(more = false)
        assertTrue(pages.state.value is UiState.Error)
        pages.open(choice("action"))
        asked.last().answer.complete(Result.failure(IOException("offline")))
        assertEquals("offline", (pages.state.value as UiState.Error).message)
    }
}
