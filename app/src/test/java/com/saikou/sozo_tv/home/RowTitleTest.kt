package com.saikou.sozo_tv.home

import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.presentation.screens.home.ownRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RowTitleTest {

    @Test
    fun `the app's own rows have words, a source's rows keep theirs`() {
        assertEquals(R.string.row_popular, ownRow("Popular"))
        assertEquals(R.string.row_latest, ownRow("Latest"))
        assertNull(ownRow("Popular this week"))
        assertNull(ownRow("Премьеры"))
    }
}
