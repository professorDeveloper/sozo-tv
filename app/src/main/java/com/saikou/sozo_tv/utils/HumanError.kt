package com.saikou.sozo_tv.utils

import android.content.Context
import androidx.annotation.StringRes
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.domain.player.SourceReason
import com.saikou.sozo_tv.domain.player.SourceReason.Known
import com.saikou.sozo_tv.engine.server.ApisozoException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** A failure the app words itself: [words] is for the viewer, [message] for the log. */
class AppFailure(
    @StringRes val words: Int,
    message: String,
    vararg val args: Any,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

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
fun Context.humanError(t: Throwable?): String {
    if (t is AppFailure) return errorWords(t.cause)?.let(::getString) ?: getString(t.words, *t.args)
    errorWords(t)?.let { return getString(it) }
    val said = SourceReason.of(t) as? SourceReason.Said ?: return getString(R.string.error_generic)
    return getString(R.string.source_says, said.text)
}

fun Context.humanError(error: UiState.Error): String = humanError(error.cause)

/** The app's own words for [t], or null when it has none. */
@StringRes
internal fun errorWords(t: Throwable?): Int? = when {
    t is AppFailure -> t.words.takeIf { t.args.isEmpty() }
    t is ApisozoException && t.status == null && t.code == null ->
        errorWords(t.cause) ?: R.string.error_network
    t is UnknownHostException -> R.string.error_no_internet
    t is SocketTimeoutException -> R.string.error_timeout
    t is SSLException -> R.string.error_secure_connection
    t is IOException -> R.string.error_network
    else -> (SourceReason.of(t) as? Known)?.words
}

@get:StringRes
val Known.words: Int
    get() = when (this) {
        Known.NO_VIDEO -> R.string.player_error_no_video
        Known.NO_TITLE -> R.string.reason_no_title
        Known.IS_SERIES -> R.string.reason_is_series
        Known.MOVED_TO_APP -> R.string.unplayable_moved_to_app
        Known.PROTECTED -> R.string.reason_protected
        Known.COUNTRY -> R.string.reason_country
        Known.AGE_CHECK -> R.string.reason_age_check
        Known.REFUSED -> R.string.reason_refused
        Known.BUSY -> R.string.reason_busy
        Known.LINK_EXPIRED -> R.string.player_error_source
        Known.SITE_DOWN -> R.string.error_source_down
        Known.TIMED_OUT -> R.string.error_timeout
        Known.SWITCHED_OFF -> R.string.reason_switched_off
        Known.NOT_ON_TV -> R.string.reason_not_on_tv
    }
