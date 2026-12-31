package com.saikou.sozo_tv.utils

import android.content.Context
import androidx.annotation.StringRes
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.engine.server.ApisozoException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * A failure, said in a way somebody can act on.
 *
 * Placeholders were printing `throwable.message` straight onto the screen. That
 * is a developer's sentence — "Unable to resolve host …", "HTTP 521" — and when
 * the exception carries no message it is literally nothing, so the placeholder
 * appeared with an empty line under its icon and explained less than saying
 * nothing at all would have.
 *
 * The cause still reaches the log; only the wording changes here.
 */
fun Context.humanError(t: Throwable?): String =
    errorWords(t)?.let(::getString) ?: humanError(t?.message)

/** The app's own words for [t], or null when its message is all there is to say. */
@StringRes
internal fun errorWords(t: Throwable?): Int? = when (t) {
    is ApisozoException -> when {
        t.sourceDown -> if (t.code == "UPSTREAM_TIMEOUT") R.string.error_timeout else R.string.error_source_down
        t.status == null -> errorWords(t.cause) ?: R.string.error_network
        t.status >= 500 && t.code?.startsWith("SOURCE_") != true -> R.string.error_generic
        else -> null
    }
    is UnknownHostException -> R.string.error_no_internet
    is SocketTimeoutException -> R.string.error_timeout
    is SSLException -> R.string.error_secure_connection
    is IOException -> R.string.error_network
    else -> null
}

/** The same, for a message that already arrived as a string and may be blank. */
fun Context.humanError(message: String?): String =
    message?.takeIf { it.isNotBlank() && it.length < 120 } ?: getString(R.string.error_generic)

fun Context.humanError(error: UiState.Error): String =
    if (error.cause != null) humanError(error.cause) else humanError(error.message)
