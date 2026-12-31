package com.saikou.sozo_tv.engine.server

import com.saikou.sozo_tv.data.extensions.ExtParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LongSeriesTest {
    private fun episodes(pages: Int, answer: (Int) -> String?) = runBlocking {
        val host = FakeApisozo { path, query ->
            if (path == "/contents/detail") """{"title":"Long","isSerial":true}"""
            else query.getValue("page")!!.toInt().let { n ->
                answer(n) ?: """{"isSerial":true,"totalPages":$pages,"episodes":[{"episode":$n,"mediaRef":"e$n"}]}"""
            }
        }.host
        ExtParser.detail(host.loadJson("sv:films", "https://films.test/long"))!!.episodes.map { it.mediaRef }
    }

    @Test fun `every page is there and in order`() =
        assertEquals((1..11).map { "e$it" }, episodes(11) { n -> null.also { Thread.sleep((11L - n) * 3) } })

    @Test fun `later pages are asked for together`() {
        val together = CountDownLatch(4)
        var waited = true
        episodes(5) { n ->
            if (n > 1) {
                together.countDown()
                if (!together.await(3, TimeUnit.SECONDS)) waited = false
            }
            null
        }
        assertTrue(waited)
    }

    @Test fun `the list stops at a page that is missing, with no hole in it`() {
        assertEquals((1..3).map { "e$it" }, episodes(11) { n -> if (n == 4) error("down") else null })
        assertEquals((1..6).map { "e$it" }, episodes(11) { n -> if (n == 7) """{"episodes":[]}""" else null })
    }
}
