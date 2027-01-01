package com.saikou.sozo_tv.presentation.activities

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadHelper
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.components.PlayerTvView
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.repository.WatchHistorySyncRepository
import com.saikou.sozo_tv.domain.player.OfflineHistory
import com.saikou.sozo_tv.domain.player.SavePace
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import com.saikou.sozo_tv.engine.download.TvDownloads
import com.saikou.sozo_tv.engine.player.PlayerMemory
import com.saikou.sozo_tv.engine.player.ScreenAwake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.get

@UnstableApi
class OfflinePlayerActivity : AppCompatActivity() {
    private var player: ExoPlayer? = null
    private var view: PlayerTvView? = null
    private var position = 0L
    private var playWhenReady = true
    private var loadJob: Job? = null
    private var history: OfflineHistory? = null
    private val savePace = SavePace()
    private var saving: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        position = savedInstanceState?.getLong("position") ?: 0L
        view = PlayerTvView(this).also {
            setContentView(it, ViewGroup.LayoutParams(-1, -1))
            it.requestFocus()
        }
    }

    override fun onStart() {
        super.onStart()
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val ownerAtStart = TvDownloads.ownerToken()
            val id = intent.getStringExtra("download_id") ?: return@launch finish()
            val download = TvDownloads.list(this@OfflinePlayerActivity).firstOrNull { it.request.id == id && it.state == Download.STATE_COMPLETED }
            if (download == null) {
                Toast.makeText(this@OfflinePlayerActivity, R.string.download_error_not_here, Toast.LENGTH_LONG).show()
                finish(); return@launch
            }
            val kept = TvDownloads.episode(download)?.let {
                OfflineHistory(get<WatchHistoryRepository>().snapshot(get<ActiveProfileStore>().namespace()), it)
            }
            if (position == 0L && kept != null) {
                position = withContext(Dispatchers.IO) { runCatching { kept.startAt() }.getOrDefault(0L) }
            }
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) || TvDownloads.ownerToken() != ownerAtStart) return@launch
            history = kept
            savePace.saved(position, SystemClock.elapsedRealtime())
            player = ExoPlayer.Builder(this@OfflinePlayerActivity)
                .setLoadControl(PlayerMemory.loadControl(this@OfflinePlayerActivity).build()).build().also { p ->
                view?.player = p
                p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                p.addListener(ScreenAwake(window))
                p.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Log.w("OfflinePlayer", "playback failed: ${error.errorCodeName}", error)
                        Toast.makeText(this@OfflinePlayerActivity, R.string.download_error_playback, Toast.LENGTH_LONG).show()
                        // Nothing here plays a broken file again; the list offers a retry or a delete.
                        finish()
                    }
                })
                p.setMediaSource(DownloadHelper.createMediaSource(download.request,
                    TvDownloads.offlineFactory(this@OfflinePlayerActivity, id)))
                p.seekTo(position); p.prepare(); p.playWhenReady = playWhenReady
            }
            while (isActive) {
                delay(1_000)
                val p = player ?: break
                if (p.isPlaying && savePace.due(p.currentPosition, SystemClock.elapsedRealtime())) savePlace()
            }
        }
    }

    private fun savePlace() {
        val kept = history ?: return
        val p = player ?: return
        val place = p.currentPosition.takeIf { it > 0 } ?: return
        val duration = p.duration
        val now = System.currentTimeMillis()
        val before = saving
        savePace.saved(place, SystemClock.elapsedRealtime())
        saving = lifecycleScope.launch(Dispatchers.IO + NonCancellable) {
            before?.join()
            runCatching { kept.save(place, duration, now) }.onFailure { Log.w("OfflinePlayer", "place not saved", it) }
        }
    }

    override fun onPause() {
        savePlace()
        if (history != null) get<WatchHistorySyncRepository>().syncAsync(after = saving)
        super.onPause()
    }

    override fun onStop() {
        loadJob?.cancel()
        loadJob = null
        player?.let { position = it.currentPosition; playWhenReady = it.playWhenReady; it.release() }
        player = null; view?.player = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong("position", player?.currentPosition ?: position)
        super.onSaveInstanceState(outState)
    }
}
