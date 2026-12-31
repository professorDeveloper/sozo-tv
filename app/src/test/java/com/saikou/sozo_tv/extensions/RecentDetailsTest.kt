package com.saikou.sozo_tv.data.extensions

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class RecentDetailsTest {
    private var now = 0L
    private val recent = RecentDetails { now }

    private fun detail(url: String, episodes: Int = 1, playable: Boolean = true, failed: Boolean = false) =
        ExtParser.detail(
            """{"provider":"sv:films","contentUrl":"$url","title":"T","episodes":[${
                List(episodes) { """{"episode":${it + 1},"label":"","mediaRef":"$it"}""" }.joinToString()
            }]}"""
        )!!.copy(playable = playable, episodesError = if (failed) IllegalStateException() else null)

    private fun keep(url: String, detail: ExtDetail) = detail.also { recent.keep("sv:films", url, it) }
    private fun get(url: String) = recent.get("sv:films", url)

    @Test fun `the title just opened is not asked for again, until it is old`() {
        val one = keep("one", detail("one"))
        now += RecentDetails.KEEP_MS - 1
        assertSame(one, get("one"))
        now += 1
        assertNull(get("one"))
    }

    @Test fun `the same page of another source is another title`() {
        keep("one", detail("one"))
        assertNull(recent.get("sv:other", "one"))
    }

    @Test fun `a page with nothing to play is asked for again`() {
        keep("empty", detail("empty", episodes = 0))
        keep("refused", detail("refused", playable = false))
        keep("failed", detail("failed", failed = true))
        assertNull(get("empty"))
        assertNull(get("refused"))
        assertNull(get("failed"))
    }

    @Test fun `only the last few are held`() {
        for (i in 0..RecentDetails.MAX) keep("$i", detail("$i"))
        assertNull(get("0"))
        assertNotNull(get("${RecentDetails.MAX}"))
    }
}
