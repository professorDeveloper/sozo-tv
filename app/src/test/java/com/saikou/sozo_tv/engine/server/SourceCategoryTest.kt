package com.saikou.sozo_tv.engine.server

import com.saikou.sozo_tv.data.extensions.ExtParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceCategoryTest {
    private fun source(category: String, type: String = "") = FakeApisozo(category) { path, _ ->
        if (path == "/contents/detail") """{"title":"Show","isSerial":true,"type":"$type"}"""
        else """{"isSerial":true,"episodes":[{"episode":1,"season":0,"mediaRef":"special"},{"episode":1,"season":1,"mediaRef":"first"}]}"""
    }.host

    private fun detail(host: ServerHost) =
        runBlocking { ExtParser.detail(host.loadJson("sv:films", "https://films.test/show"))!! }

    @Test fun `a title of an anime source counts as anime when the source does not say`() {
        assertEquals("anime", detail(source("anime")).type)
        assertNull(detail(source("movies")).type)
        assertEquals("Film", detail(source("anime", type = "Film")).type)
    }

    @Test fun `the list of sources says what each carries`() {
        assertEquals("anime", ExtParser.providers(source("anime").providersJson()).single().category)
    }

    @Test fun `specials are a season of their own`() {
        assertEquals(listOf(0, 1), detail(source("anime")).episodes.map { it.season })
    }
}
