package com.saikou.sozo_tv.domain.update

import android.app.DownloadManager
import android.content.SharedPreferences

/** A download the system was asked for: it goes on, and stays, without this app. */
data class UpdateDownload(val id: Long, val version: Long, val path: String)

/** Remembers the last one, so the same version is not fetched twice. */
class UpdateDownloads(private val prefs: SharedPreferences) {

    fun last(): UpdateDownload? {
        val path = prefs.getString(PATH, null) ?: return null
        return UpdateDownload(prefs.getLong(ID, -1L), prefs.getLong(VERSION, -1L), path)
    }

    fun of(version: Long): UpdateDownload? = last()?.takeIf { it.version == version }

    fun keep(download: UpdateDownload) = prefs.edit()
        .putLong(ID, download.id)
        .putLong(VERSION, download.version)
        .putString(PATH, download.path)
        .apply()

    fun forget() = prefs.edit().clear().apply()

    private companion object {
        const val ID = "id"
        const val VERSION = "version"
        const val PATH = "path"
    }
}

/** What the system's answer about a download means to somebody looking at it. */
enum class DownloadStage {
    RUNNING, WAITING, DONE, FAILED;

    companion object {
        /** Offline, a new download stays "pending" and never becomes "paused". */
        const val PATIENCE_MS = 8_000L

        /** [status] is null when the system no longer knows the download; [total] is -1 when it has no size. */
        fun of(status: Int?, pendingMs: Long, total: Long, onDisk: Long): DownloadStage = when (status) {
            DownloadManager.STATUS_RUNNING -> RUNNING
            DownloadManager.STATUS_PENDING -> if (pendingMs < PATIENCE_MS) RUNNING else WAITING
            DownloadManager.STATUS_PAUSED -> WAITING
            DownloadManager.STATUS_SUCCESSFUL ->
                if (onDisk > 0 && (total <= 0 || onDisk == total)) DONE else FAILED
            else -> FAILED
        }
    }
}
