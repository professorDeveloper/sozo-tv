package com.saikou.sozo_tv.engine.server

import org.json.JSONObject

/** Why a call to the Sozo server gave nothing to show. */
class ApisozoException(
    /** The HTTP status, or null when no answer came at all. */
    val status: Int?,
    /** The server's own reason, such as "SOURCE_NO_PLAYER" or "UPSTREAM_TIMEOUT". */
    val code: String?,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {

    /** Our server answered, but the site behind the source did not. */
    val sourceDown: Boolean get() = code?.startsWith("UPSTREAM_") == true

    companion object {
        fun unreachable(cause: Throwable) =
            ApisozoException(null, null, "Server unreachable — check your connection", cause)

        fun of(status: Int, body: String?): ApisozoException {
            // A proxy in front of the server answers with an HTML page of its own.
            val o = runCatching { JSONObject(body.orEmpty()) }.getOrNull()
            fun text(key: String) = (o?.opt(key) as? String)?.trim()?.ifEmpty { null }
            val code = text("code")
            val message = when {
                code?.startsWith("UPSTREAM_") == true ->
                    "This source's site is not answering right now. Try again, or pick another source."
                else -> text("message") ?: "The server could not answer ($status). Try again in a moment."
            }
            return ApisozoException(status, code, message)
        }
    }
}
