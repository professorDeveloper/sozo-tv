package com.saikou.sozo_tv.presentation.viewmodel

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.domain.update.DownloadStage
import com.saikou.sozo_tv.domain.update.UpdateDownload
import com.saikou.sozo_tv.domain.update.UpdateDownloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class UpdateViewModel(private val downloads: UpdateDownloads) : ViewModel() {

    sealed class UiState {
        object Idle : UiState()

        /**
         * progress = 0..1000 (ya'ni 0.0%..100.0%)
         */
        data class Downloading(val progress1000: Int) : UiState()

        /** No network, or the server went silent: the system goes on by itself when it can. */
        object Waiting : UiState()

        /** [justNow]: while the viewer waited for it, so the installer may open by itself. */
        data class DownloadComplete(val justNow: Boolean) : UiState()
        data class DownloadFailed(@StringRes val words: Int) : UiState()
    }

    sealed class InstallEvent {
        object RequestUnknownSources : InstallEvent()
        data class StartInstall(val primary: Intent, val fallback: Intent) : InstallEvent()
        data class Error(@StringRes val words: Int) : InstallEvent()
    }

    private val _uiState = MutableLiveData<UiState>(UiState.Idle)
    val uiState: LiveData<UiState> = _uiState

    private val _installEvent = MutableLiveData<InstallEvent>()
    val installEvent: LiveData<InstallEvent> = _installEvent

    private var downloadId = -1L
    private var downloadManager: DownloadManager? = null
    private var progressJob: Job? = null
    private var lastApkFile: File? = null

    /** Picks up the download of [version] where an earlier visit left it: running, or ready to install. */
    fun resume(context: Context, version: Long) {
        val saved = downloads.of(version) ?: return
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        downloadManager = manager
        downloadId = saved.id
        lastApkFile = File(saved.path)
        when (read(manager, pendingMs = 0).stage) {
            DownloadStage.DONE -> _uiState.value = UiState.DownloadComplete(justNow = false)
            DownloadStage.FAILED -> downloads.forget()
            else -> trackProgress()
        }
    }

    /**
     * ✅ SAFE destination for TV + Phone:
     * context.getExternalFilesDir(DOWNLOADS)/SozoTV/<file>.apk
     */
    fun startDownload(context: Context, apkUrl: String, version: Long) {
        Log.d("UpdateVM", "Starting download from: $apkUrl")

        // The build we are about to install replaces this app, so it must not arrive over a
        // connection anything on the path can rewrite.
        if (!apkUrl.trim().startsWith("https://", ignoreCase = true)) {
            _uiState.value = UiState.DownloadFailed(R.string.update_error_link)
            return
        }

        _uiState.value = UiState.Downloading(0)
        progressJob?.cancel()

        try {
            downloadManager =
                context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            downloads.last()?.let { downloadManager!!.remove(it.id) }
            downloads.forget()

            val timestamp = System.currentTimeMillis()
            val apkFileName = "sozo_tv_update_$timestamp.apk"

            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: throw IllegalStateException("External files dir is null")

            val sozoDir = File(baseDir, "SozoTV").apply { if (!exists()) mkdirs() }

            // eski apk larni tozalash
            sozoDir.listFiles()?.forEach { file ->
                if (file.name.startsWith("sozo_tv_update_") && file.name.endsWith(".apk")) {
                    runCatching { file.delete() }
                }
            }

            // bizda file path aniq bo‘lishi uchun
            val apkFile = File(sozoDir, apkFileName)
            lastApkFile = apkFile

            val req = DownloadManager.Request(Uri.parse(apkUrl)).apply {
                setTitle(context.getString(R.string.app_name))
                setDescription(context.getString(R.string.update_downloading))
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)

                setAllowedNetworkTypes(
                    DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE
                )
                setAllowedOverRoaming(false)
                setVisibleInDownloadsUi(false)

                setMimeType("application/vnd.android.package-archive")
                setRequiresDeviceIdle(false)

                // ✅ MUHIM FIX
                setDestinationInExternalFilesDir(
                    context,
                    Environment.DIRECTORY_DOWNLOADS,
                    "SozoTV/$apkFileName"
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setRequiresCharging(false)
                }
            }

            downloadId = downloadManager!!.enqueue(req)
            downloads.keep(UpdateDownload(downloadId, version, apkFile.path))
            Log.d("UpdateVM", "Download started with ID: $downloadId")
            trackProgress()

        } catch (e: Exception) {
            Log.e("UpdateVM", "Failed to start download", e)
            _uiState.value = UiState.DownloadFailed(R.string.update_error_download)
        }
    }

    private class Reading(val stage: DownloadStage, val status: Int?, val progress1000: Int, val reason: Int)

    private fun read(manager: DownloadManager, pendingMs: Long): Reading =
        runCatching { manager.query(DownloadManager.Query().setFilterById(downloadId)) }.getOrNull().use { c ->
            if (c == null || !c.moveToFirst()) return Reading(DownloadStage.FAILED, null, 0, 0)
            fun long(column: String) = c.getLong(c.getColumnIndexOrThrow(column))
            val status = long(DownloadManager.COLUMN_STATUS).toInt()
            val done = long(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val total = long(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            Reading(
                stage = DownloadStage.of(status, pendingMs, total, lastApkFile?.length() ?: 0),
                status = status,
                progress1000 = if (total > 0) ((done * 1000L) / total).toInt().coerceIn(0, 1000) else 0,
                reason = long(DownloadManager.COLUMN_REASON).toInt(),
            )
        }

    private fun trackProgress() {
        val manager = downloadManager ?: return
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            var pendingSince: Long? = null
            var shown: UiState? = null
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                val reading = withContext(Dispatchers.IO) { read(manager, now - (pendingSince ?: now)) }
                pendingSince = if (reading.status == DownloadManager.STATUS_PENDING) pendingSince ?: now else null
                val state = when (reading.stage) {
                    DownloadStage.RUNNING -> UiState.Downloading(reading.progress1000)
                    DownloadStage.WAITING -> UiState.Waiting
                    DownloadStage.DONE -> UiState.DownloadComplete(justNow = true)
                    DownloadStage.FAILED -> {
                        Log.e("UpdateVM", "Download failed, reason ${reading.reason}")
                        UiState.DownloadFailed(failureWords(reading.reason))
                    }
                }
                // Said once: every state moves the focus to the button it is about.
                if (state != shown) _uiState.value = state
                shown = state
                if (reading.stage == DownloadStage.DONE || reading.stage == DownloadStage.FAILED) return@launch
                delay(if (reading.stage == DownloadStage.RUNNING) 600 else 1200)
            }
        }
    }

    @StringRes
    private fun failureWords(reason: Int): Int = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> R.string.download_error_space
        else -> R.string.update_error_download
    }

    fun getDownloadedFile(): File? {
        return lastApkFile?.takeIf { it.exists() && it.length() > 0 }
    }

    /**
     * ✅ install - primary + fallback intent
     */
    fun installApk(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!context.packageManager.canRequestPackageInstalls()) {
                    triggerInstallEvent(InstallEvent.RequestUnknownSources)
                    return
                }
            }

            val apkFile = getDownloadedFile()
            if (apkFile == null) {
                startOver(R.string.update_error_file_gone)
                return
            }

            // Only ever hand the installer a build of this app. Android would refuse a different
            // signer as an update anyway, but a different package would install as a new app.
            val archivePackage = runCatching {
                context.packageManager.getPackageArchiveInfo(apkFile.path, 0)?.packageName
            }.getOrNull()
            if (archivePackage != context.packageName) {
                runCatching { apkFile.delete() }
                startOver(R.string.update_error_wrong_file)
                return
            }

            val authority = "${context.packageName}.provider"
            val uri = FileProvider.getUriForFile(context, authority, apkFile)

            val primary = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            }

            val fallback = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            triggerInstallEvent(InstallEvent.StartInstall(primary, fallback))

        } catch (e: Exception) {
            Log.e("UpdateVM", "installApk error", e)
            triggerInstallEvent(InstallEvent.Error(R.string.update_error_install))
        }
    }

    /** There is nothing left to install, so the button has to download again. */
    private fun startOver(@StringRes words: Int) {
        downloads.forget()
        _uiState.value = UiState.DownloadFailed(words)
    }

    fun triggerInstallEvent(event: InstallEvent) {
        _installEvent.postValue(event)
    }

    fun cleanup() {
        progressJob?.cancel()
        downloadManager = null
        lastApkFile = null
        _uiState.value = UiState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        cleanup()
    }
}
