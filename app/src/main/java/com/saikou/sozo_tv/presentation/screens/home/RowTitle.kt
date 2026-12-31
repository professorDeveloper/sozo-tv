package com.saikou.sozo_tv.presentation.screens.home

import android.content.Context
import androidx.annotation.StringRes
import com.saikou.sozo_tv.R

/** A row's name in the viewer's language when it is one the app gives, or the source's own. */
fun Context.rowTitle(name: String): String = ownRow(name)?.let(::getString) ?: name

@StringRes
internal fun ownRow(name: String): Int? = when (name) {
    "Popular" -> R.string.row_popular
    "Latest" -> R.string.row_latest
    else -> null
}
