package com.saikou.sozo_tv.update

import android.app.DownloadManager
import com.saikou.sozo_tv.domain.update.DownloadStage
import com.saikou.sozo_tv.domain.update.UpdateDownload
import com.saikou.sozo_tv.domain.update.UpdateDownloads
import com.saikou.sozo_tv.history.MemoryPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateDownloadTest {

    private fun stage(status: Int?, pendingMs: Long = 0, total: Long = 100, onDisk: Long = 100) =
        DownloadStage.of(status, pendingMs, total, onDisk)

    @Test fun `a download is found again by another start of the app, for its version only`() {
        val prefs = MemoryPreferences.memoryPrefs()
        val download = UpdateDownload(7, 310, "/files/update.apk")
        UpdateDownloads(prefs).keep(download)
        assertEquals(download, UpdateDownloads(prefs).of(310))
        assertNull(UpdateDownloads(prefs).of(311))
        UpdateDownloads(prefs).forget()
        assertNull(UpdateDownloads(prefs).last())
    }

    @Test fun `only a whole file is ready to install`() {
        assertEquals(DownloadStage.DONE, stage(DownloadManager.STATUS_SUCCESSFUL))
        assertEquals(DownloadStage.DONE, stage(DownloadManager.STATUS_SUCCESSFUL, total = -1))
        assertEquals(DownloadStage.FAILED, stage(DownloadManager.STATUS_SUCCESSFUL, onDisk = 60))
        assertEquals(DownloadStage.FAILED, stage(DownloadManager.STATUS_SUCCESSFUL, onDisk = 0))
    }

    @Test fun `no network is said, whether the download was under way or never started`() {
        assertEquals(DownloadStage.WAITING, stage(DownloadManager.STATUS_PAUSED))
        assertEquals(DownloadStage.RUNNING, stage(DownloadManager.STATUS_PENDING, pendingMs = 1_000))
        assertEquals(DownloadStage.WAITING, stage(DownloadManager.STATUS_PENDING, pendingMs = 9_000))
    }

    @Test fun `a download that was removed does not go on forever`() {
        assertEquals(DownloadStage.FAILED, stage(null))
        assertEquals(DownloadStage.FAILED, stage(DownloadManager.STATUS_FAILED))
    }
}
