package com.saikou.sozo_tv.detail

import com.saikou.sozo_tv.data.extensions.ExtensionEngine
import com.saikou.sozo_tv.domain.detail.DetailWait
import com.saikou.sozo_tv.domain.detail.DetailWait.*
import com.saikou.sozo_tv.domain.detail.Trailer
import com.saikou.sozo_tv.domain.detail.Unplayable
import org.junit.Assert.*
import org.junit.Test

class DetailRulesTest {
    private val engine = ExtensionEngine.DETAIL_TIMEOUT_MS

    @Test fun `the page never gives up before the engine does`() {
        assertEquals(LOADING, DetailWait.at(0, engine))
        assertEquals(SLOW, DetailWait.at(15_000, engine))
        assertEquals(SLOW, DetailWait.at(engine, engine))
        assertEquals(OVER, DetailWait.at(engine + DetailWait.GRACE_MS, engine))
    }

    @Test fun `each stage is followed by the next one, and then nothing`() {
        var now = 0L
        val seen = mutableListOf(DetailWait.at(now, engine))
        while (true) {
            now += DetailWait.untilNext(now, engine) ?: break
            seen += DetailWait.at(now, engine)
        }
        assertEquals(listOf(LOADING, SLOW, OVER), seen)
    }

    @Test fun `only a title the server calls unplayable is one`() {
        assertNull(Unplayable.from(true, null))
        assertNull(Unplayable.from(true, "SOURCE_NO_PLAYER"))
        assertNull(Unplayable.from(false, "SOURCE_IS_SERIES"))
        assertEquals(Unplayable.MOVED_TO_APP, Unplayable.from(false, "SOURCE_MOVED_TO_APP"))
        assertEquals(Unplayable.NO_PLAYER, Unplayable.from(false, "SOURCE_NO_PLAYER: nothing on the page"))
        assertEquals(Unplayable.OTHER, Unplayable.from(false, "tioanime: every mirror is dead"))
        assertEquals(Unplayable.OTHER, Unplayable.from(false, null))
    }

    @Test fun `a trailer is a YouTube id and nothing else`() {
        assertEquals("n9xhJrPXop4", Trailer.youtubeId("""{"trailer":{"youtubeId":"n9xhJrPXop4"},"match":{}}"""))
        for (body in listOf(
            null, "", "<html>", "{}", """{"trailer":null}""",
            """{"trailer":{"youtubeId":""}}""", """{"trailer":{"youtubeId":"x&list=evil"}}""",
        )) assertNull(Trailer.youtubeId(body))
    }

    @Test fun `the TV's YouTube app is preferred, and a stub is no app`() {
        assertEquals(
            "com.google.android.youtube.tv",
            Trailer.app(listOf("org.browser", "com.google.android.youtube", "com.google.android.youtube.tv")),
        )
        assertEquals("org.browser", Trailer.app(listOf("com.android.tv.frameworkpackagestubs", "org.browser")))
        assertNull(Trailer.app(listOf("com.google.android.tv.frameworkpackagestubs")))
        assertNull(Trailer.app(emptyList()))
    }
}
