package com.saikou.sozo_tv.search

import com.saikou.sozo_tv.data.extensions.SearchLegStatus
import com.saikou.sozo_tv.presentation.screens.search.SearchFace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchFaceTest {

    @Test fun `an empty answer says so once the search has ended`() {
        assertEquals(SearchFace.RUNNING, SearchFace.of(found = 0, loading = true, failed = false))
        assertEquals(SearchFace.NOTHING_FOUND, SearchFace.of(found = 0, loading = false, failed = false))
    }

    @Test fun `a failure is offered again, unless there is something to choose from`() {
        assertEquals(SearchFace.FAILED, SearchFace.of(found = 0, loading = false, failed = true))
        assertEquals(SearchFace.RESULTS, SearchFace.of(found = 3, loading = false, failed = true))
    }

    @Test fun `a new search takes the old failure away`() {
        assertEquals(SearchFace.RUNNING, SearchFace.of(found = 0, loading = true, failed = true))
    }

    @Test fun `no answer from any source is a failure, one empty answer is not`() {
        assertTrue(SearchFace.unanswered(listOf(SearchLegStatus.ERROR, SearchLegStatus.TIMEOUT)))
        assertFalse(SearchFace.unanswered(listOf(SearchLegStatus.ERROR, SearchLegStatus.EMPTY)))
        assertFalse(SearchFace.unanswered(emptyList()))
    }
}
