package com.saikou.sozo_tv.engine.download

import androidx.annotation.StringRes
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest

internal data class DownloadMetadata(
    val title: String,
    val owner: String,
    val url: String,
    val mime: String,
    val headers: Map<String, String>,
    val localProxy: String? = null,
    val transform: String? = null,
    /** Which episode this is in the history. Null for downloads made before it was kept. */
    val episode: WatchHistoryEntity? = null,
) {
    fun encode(): ByteArray = JSONObject().apply {
        put("title", title); put("owner", owner); put("url", url); put("mime", mime)
        put("headers", JSONObject(headers)); put("localProxy", localProxy); put("transform", transform)
        put("episode", episode?.let(DownloadedEpisode::encode))
    }.toString().toByteArray(Charsets.UTF_8)

    companion object {
        fun decode(data: ByteArray): DownloadMetadata {
            val json = JSONObject(String(data, Charsets.UTF_8))
            val headers = json.optJSONObject("headers") ?: JSONObject()
            return DownloadMetadata(json.getString("title"), json.getString("owner"),
                json.getString("url"), json.getString("mime"),
                headers.keys().asSequence().associateWith { headers.getString(it) },
                json.optString("localProxy").takeIf { it.isNotEmpty() && it != "null" },
                json.optString("transform").takeIf { it.isNotEmpty() && it != "null" },
                json.optJSONObject("episode")?.let(DownloadedEpisode::decode))
        }
    }
}

/** What names the episode, without a place in it. Spelled out: a release build renames the fields. */
internal object DownloadedEpisode {
    fun encode(row: WatchHistoryEntity): JSONObject = JSONObject().apply {
        put("session", row.session); put("title", row.title); put("mediaName", row.mediaName); put("image", row.image)
        put("categoryid", row.categoryid); put("page", row.page); put("videoUrl", row.videoUrl); put("imdbID", row.imdbID)
        put("epIndex", row.epIndex); put("currentQualityIndex", row.currentQualityIndex)
        put("isAnime", row.isAnime); put("isSeries", row.isSeries); put("source", row.source)
        put("currentSourceName", row.currentSourceName); put("providerId", row.providerId)
        put("episodeNumber", row.episodeNumber); put("episodeLabel", row.episodeLabel)
    }

    fun decode(json: JSONObject): WatchHistoryEntity? {
        val session = json.optString("session").ifEmpty { return null }
        fun text(key: String) = if (json.has(key)) json.optString(key) else null
        fun number(key: String) = if (json.has(key)) json.optInt(key) else null
        return WatchHistoryEntity(
            session = session, title = text("title").orEmpty(), mediaName = text("mediaName").orEmpty(),
            image = text("image").orEmpty(), categoryProperty = "", categoryid = text("categoryid"), country = "",
            description = "", language = "", rating = 0.0, page = number("page"), release_year = "",
            videoUrl = text("videoUrl").orEmpty(), totalDuration = 0L, lastPosition = 0L, watchedAt = 0L,
            imdbID = text("imdbID").orEmpty(), epIndex = number("epIndex") ?: -1,
            currentQualityIndex = number("currentQualityIndex") ?: -1, isAnime = json.optBoolean("isAnime"),
            isSeries = json.optBoolean("isSeries"), source = text("source").orEmpty(),
            currentSourceName = text("currentSourceName").orEmpty(), providerId = text("providerId").orEmpty(),
            episodeNumber = number("episodeNumber"), episodeLabel = text("episodeLabel"),
        )
    }
}

internal object DownloadRules {
    fun id(owner: String, url: String): String = MessageDigest.getInstance("SHA-256")
        .digest("$owner\n$url".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    @StringRes
    fun rejectReason(url: String, drm: String?, separateAudio: Boolean): Int? {
        if (!drm.isNullOrBlank()) return R.string.download_error_protected
        if (separateAudio) return R.string.download_error_separate_audio
        val uri = runCatching { URI(url) }.getOrNull()
        if (uri?.scheme !in setOf("http", "https") || uri?.host.isNullOrBlank()) {
            return R.string.download_error_kind
        }
        if (uri!!.host.lowercase() in setOf("localhost", "127.0.0.1", "::1", "[::1]")) {
            return R.string.download_error_session
        }
        return null
    }
}
