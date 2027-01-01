package com.saikou.sozo_tv.presentation.activities

import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadHelper
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.components.PlayerTvView
import com.saikou.sozo_tv.engine.download.TvDownloads
import com.saikou.sozo_tv.engine.player.PlayerMemory
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

@UnstableApi
class OfflinePlayerActivity : AppCompatActivity() {
    private var player: ExoPlayer? = null
    private var view: PlayerTvView? = null
    private var position = 0L
    private var playWhenReady = true
    private var loadJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        position = savedInstanceState?.getLong("position") ?: 0L
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) || TvDownloads.ownerToken() != ownerAtStart) return@launch
            player = ExoPlayer.Builder(this@OfflinePlayerActivity)
                .setLoadControl(PlayerMemory.loadControl(this@OfflinePlayerActivity).build()).build().also { p ->
                view?.player = p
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
        }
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
