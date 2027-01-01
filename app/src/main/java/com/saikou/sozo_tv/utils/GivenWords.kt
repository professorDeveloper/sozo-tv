package com.saikou.sozo_tv.utils

import android.content.Context
import androidx.annotation.StringRes
import com.saikou.sozo_tv.R

/*
 * English words the source engines write where a source says nothing. They are saved and compared
 * as they are, so they turn into the viewer's language only on the screen.
 */

private val NAME = Regex("""(Source|Subtitle)((?: \d+)?(?: · .+| \(.+\))?)""")

/** A server, quality or subtitle as shown: "Source · 1080p" in the viewer's language. */
fun Context.givenName(name: String): String =
    givenNameWord(name)?.let { (word, rest) -> getString(word) + rest } ?: name

/** The word [name] opens with, and what follows it; null for a name the source gave itself. */
internal fun givenNameWord(name: String): Pair<Int, String>? = NAME.matchEntire(name)?.let {
    val word = if (it.groupValues[1] == "Source") R.string.source else R.string.subtitle_unknown_language
    word to it.groupValues[2]
}

/** A description that opens with the state of the show, "• Ongoing", with that said in the viewer's language. */
fun Context.givenDescription(text: String): String {
    val word = text.lineSequence().first().removePrefix(STATE_MARK)
    val state = givenState(word) ?: return text
    return if (text.startsWith(STATE_MARK)) STATE_MARK + getString(state) + text.removePrefix(STATE_MARK + word) else text
}

private const val STATE_MARK = "• "

@StringRes
internal fun givenState(word: String): Int? = when (word) {
    "Ongoing" -> R.string.state_ongoing
    "Completed" -> R.string.state_completed
    "Licensed" -> R.string.state_licensed
    "Publishing finished" -> R.string.state_finished
    "Cancelled" -> R.string.state_cancelled
    "On hiatus" -> R.string.state_hiatus
    else -> null
}
