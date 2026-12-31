package com.saikou.sozo_tv.domain.detail

import org.json.JSONObject

/** A title's trailer: a YouTube page, opened by whatever app on the TV shows YouTube. */
object Trailer {
    private val ID = Regex("[A-Za-z0-9_-]{11}")

    /** Android TV answers for links it cannot open with a screen that says so. */
    private val STUBS = setOf(
        "com.android.tv.frameworkpackagestubs",
        "com.google.android.tv.frameworkpackagestubs",
    )
    private val YOUTUBE = listOf(
        "com.google.android.youtube.tv",
        "com.amazon.firetv.youtube",
        "com.google.android.youtube.tvunplugged",
        "com.google.android.youtube",
    )

    /** The id in the server's answer to `/contents/trailer`, null when it knows of none. */
    fun youtubeId(body: String?): String? = runCatching {
        JSONObject(body.orEmpty()).optJSONObject("trailer")?.optString("youtubeId")
    }.getOrNull()?.takeIf(ID::matches)

    fun link(youtubeId: String): String = "https://www.youtube.com/watch?v=$youtubeId"

    /** The app to hand [link] to, out of the [packages] that claim it. */
    fun app(packages: Collection<String>): String? {
        val real = packages.filterNot { it in STUBS }
        return YOUTUBE.firstOrNull { it in real } ?: real.firstOrNull()
    }
}
