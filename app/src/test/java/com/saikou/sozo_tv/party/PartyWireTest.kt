package com.saikou.sozo_tv.party

import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.remote.party.*
import com.saikou.sozo_tv.utils.AppFailure
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PartyWireTest {
    @Test fun `device direct payload never leaves the TV as room identity`() {
        assertEquals("https://catalog/movie", PartyIdentity.reference("direct::signed-stream-data", "https://catalog/movie"))
        assertEquals("provider:episode:1", PartyIdentity.reference("provider:episode:1", null))
        try { PartyIdentity.reference("direct::signed-stream-data", null); fail("must reject") } catch (_: IllegalStateException) { }
        try { PartyIdentity.reference("x".repeat(501), null); fail("must not silently truncate") } catch (e: AppFailure) { assertEquals(R.string.party_not_shareable, e.words) }
    }

    @Test fun `namespace frames preserve JSON payload and never interpret other events`() {
        val frame = PartyWire.event("party:chat", JSONObject().put("text", "quote \" and newline\n"))
        assertEquals("quote \" and newline\n", PartyWire.decode(frame)!!.second.getString("text"))
        assertNull(PartyWire.decode("42/premiere,[\"party:state\",{}]"))
        assertNull(PartyWire.decode("42/watch,broken"))
    }
    @Test fun `room codes normalize and reject path injection`() {
        assertEquals("AB12", PartyWire.normalizeCode(" ab12 "))
        try { PartyWire.normalizeCode("../room"); fail("must reject") } catch (e: AppFailure) { assertEquals(R.string.party_code_invalid, e.words) }
    }
    @Test fun `a refusal is worded by its code, not by the server's sentence`() {
        assertEquals(R.string.party_error_full, PartyErrors.words("full"))
        assertEquals(R.string.party_error_banned, PartyErrors.words("banned"))
        assertEquals(R.string.party_error_locked, PartyErrors.words("locked"))
        assertEquals(R.string.party_error_not_found, PartyErrors.words("", 404))
        assertEquals(R.string.party_error_forbidden, PartyErrors.words(null, 403))
        assertEquals(R.string.party_request_failed, PartyErrors.words("bad_target", 400))
    }
    @Test fun `playback uses elapsed local time and never rewinds when clocks differ`() {
        val snapshot = PartyPlayback.parse(JSONObject("""{"positionSec":40,"isPlaying":true,"rate":1.5,"serverTime":9999999999}"""), 1000)
        assertEquals(43000, snapshot.expected(3000))
        assertEquals(40000, snapshot.expected(500))
        assertEquals(40000, snapshot.copy(playing = false).expected(3000))
    }
}
