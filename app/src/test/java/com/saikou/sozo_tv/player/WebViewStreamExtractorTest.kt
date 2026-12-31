package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.engine.player.WebViewStreamExtractor
import org.junit.Assert.*
import org.junit.Test

class WebViewStreamExtractorTest {
    @Test fun extensionlessEmbedRequiresExtraction() {
        assertTrue(WebViewStreamExtractor.needsExtraction("https://luluvdoo.com/e/u8f0iid8h1ze"))
    }
    @Test fun directMediaNeverRequiresExtraction() {
        assertFalse(WebViewStreamExtractor.needsExtraction("https://cdn.test/e/movie.mp4?token=x"))
    }
    @Test fun aLinkTheSourceCallsAPageIsOpenedAsOne() {
        listOf("iframe", "embed", "IFRAME").forEach {
            assertTrue(it, WebViewStreamExtractor.needsExtraction("https://player.test/watch/8812?k=1", it))
        }
        assertFalse(WebViewStreamExtractor.needsExtraction("https://player.test/watch/8812?k=1", "hls"))
        assertFalse(WebViewStreamExtractor.needsExtraction("https://player.test/watch/8812?k=1"))
        assertFalse(WebViewStreamExtractor.needsExtraction("https://cdn.test/a/master.m3u8", "iframe"))
    }
}
