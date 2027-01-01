package com.saikou.sozo_tv.utils

import java.util.Locale

/** Before Android 14 a [Locale] answers with the codes ISO replaced long ago: "in" for Indonesian. */
fun currentCode(language: String): String = when (val code = language.lowercase(Locale.ROOT)) {
    "in" -> "id"
    "iw" -> "he"
    "ji" -> "yi"
    else -> code
}
