package com.saikou.sozo_tv.engine.server

import android.content.ContextWrapper
import com.saikou.sozo_tv.data.extensions.ExtDetail
import com.saikou.sozo_tv.data.extensions.ExtParser
import com.saikou.sozo_tv.data.extensions.toDetailModel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnplayableTitleTest {
    private val page = "https://films.test/one"
    private val detail = """{"title":"One","contentUrl":"$page","thumbnail":"t.jpg","isSerial":false}"""

    private fun load(episodes: String?): ExtDetail =
        ExtParser.detail(ServerHost(ContextWrapper(null)).translateDetail(detail, episodes, "films", page))!!

    @Test fun `a title the source cannot play has no invented episode and says why`() {
        val got = load(
            """{"isSerial":false,"videoSources":[],"playable":false,"noticeCode":"SOURCE_MOVED_TO_APP",
               "playableReason":"SOURCE_NO_PLAYER: nothing here","providerNotice":"Install our app","episodes":[]}"""
        )
        assertTrue(got.episodes.isEmpty())
        assertFalse(got.playable)
        assertEquals("SOURCE_MOVED_TO_APP", got.playableReason)
        val model = got.toDetailModel(1)
        assertFalse(model.playable)
        assertEquals("SOURCE_MOVED_TO_APP", model.playableReason)
    }

    @Test fun `a series without episodes gets none`() {
        val got = load("""{"isSerial":true,"playable":false,"playableReason":"SOURCE_UNAVAILABLE","episodes":[]}""")
        assertTrue(got.episodes.isEmpty())
        assertTrue(load("""{"isSerial":true,"episodes":[]}""").episodes.isEmpty())
    }

    @Test fun `a title without the flag stays playable`() {
        val got = load("""{"isSerial":false,"noticeCode":"SOURCE_NO_PLAYER","episodes":[{"episode":1,"label":"Play","mediaRef":"m1"}]}""")
        assertTrue(got.playable)
        assertNull(got.playableReason)
        assertEquals("m1", got.episodes.single().mediaRef)
    }

    @Test fun `a reason is a bare code or the whole sentence`() {
        fun reason(json: String) = unplayableReason(JSONObject(json))
        assertEquals("SOURCE_NO_PLAYER", reason("""{"playableReason":"SOURCE_NO_PLAYER: no iframe"}"""))
        assertEquals("tioanime: every mirror is gone", reason("""{"playableReason":"tioanime: every mirror is gone"}"""))
        assertNull(reason("""{"noticeCode":null,"playableReason":""}"""))
    }
}
