package com.saikou.sozo_tv.data.remote.party

import androidx.annotation.StringRes
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.domain.player.HistoryIdentity
import com.saikou.sozo_tv.utils.AppFailure
import org.json.JSONArray
import org.json.JSONObject

/** Text-only subset used by the backend: Engine.IO4 websocket + Socket.IO /watch. */
internal object PartyWire {
    fun authenticate(token: String) = "40/watch," + JSONObject().put("token", token)
    fun event(name: String, payload: JSONObject) = "42/watch," + JSONArray().put(name).put(payload)
    fun decode(message: String): Pair<String, JSONObject>? {
        if (!message.startsWith("42/watch,")) return null
        val data = runCatching { JSONArray(message.substringAfter("42/watch,")) }.getOrNull() ?: return null
        val event = data.optString(0)
        val payload = data.optJSONObject(1) ?: return null
        return event.takeIf { it.startsWith("party:") }?.let { it to payload }
    }
    fun normalizeCode(code: String): String = code.trim().uppercase(java.util.Locale.ROOT).also {
        if (!it.matches(Regex("[A-Z0-9]{4,12}"))) throw AppFailure(R.string.party_code_invalid, "not a room code")
    }
}

/** The server words its refusals in one language: only the code or the HTTP status behind them is used. */
internal object PartyErrors {
    @StringRes
    fun words(code: String?, status: Int = 0): Int = when {
        code == "not_found" || status == 404 -> R.string.party_error_not_found
        code == "bad_code" -> R.string.party_code_invalid
        code == "banned" -> R.string.party_error_banned
        code == "locked" -> R.string.party_error_locked
        code == "full" -> R.string.party_error_full
        code == "forbidden" || status == 403 -> R.string.party_error_forbidden
        status == 401 -> R.string.party_sign_in
        else -> R.string.party_request_failed
    }
}

/** Position uses a monotonic local receipt clock, never the server wall clock. */
data class PartyPlayback(val positionMs: Long, val playing: Boolean, val rate: Float, val receivedMs: Long) {
    fun expected(nowMs: Long): Long = (positionMs + if (playing) ((nowMs - receivedMs).coerceAtLeast(0) * rate).toLong() else 0).coerceAtLeast(0)
    companion object {
        fun parse(value: JSONObject, nowMs: Long) = PartyPlayback(
            (value.optDouble("positionSec", 0.0).takeIf { it.isFinite() }?.times(1000)?.toLong() ?: 0).coerceAtLeast(0),
            value.optBoolean("isPlaying"), value.optDouble("rate", 1.0).toFloat().takeIf { it.isFinite() }?.coerceIn(.25f, 3f) ?: 1f, nowMs)
    }
}

/** Local film references mean nothing to other devices, and saved links are signed: share the catalog identity. */
internal object PartyIdentity {
    fun reference(mediaRef: String, contentUrl: String?): String {
        if (mediaRef.isBlank()) throw unshareable("no episode reference")
        val local = mediaRef.startsWith("direct::") || HistoryIdentity.filmUrl(mediaRef) != null
        val result = if (local) contentUrl?.takeIf { it.isNotBlank() && !it.startsWith("direct::") }
            ?: throw unshareable("no catalogue identity") else mediaRef
        if (result.length > 500) throw unshareable("the episode reference is too long")
        return result
    }

    private fun unshareable(why: String) = AppFailure(R.string.party_not_shareable, why)
}
