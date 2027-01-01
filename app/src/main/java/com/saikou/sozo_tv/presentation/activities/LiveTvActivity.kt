package com.saikou.sozo_tv.presentation.activities

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.PlayerControlView
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.local.entity.ChannelsEntity
import com.saikou.sozo_tv.data.model.Channel
import com.saikou.sozo_tv.databinding.ActivityLiveTvBinding
import com.saikou.sozo_tv.databinding.ControllerLiveTvBinding
import com.saikou.sozo_tv.engine.player.LiveEdge
import com.saikou.sozo_tv.engine.player.PlayerMemory
import com.saikou.sozo_tv.presentation.screens.play.TrailerPlayerScreen
import com.saikou.sozo_tv.presentation.viewmodel.LiveTvViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel

class LiveTvActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLiveTvBinding
    private val liveStreamUrl by lazy { intent.getStringExtra("url") }
    private lateinit var player: ExoPlayer
    private lateinit var liveEdge: LiveEdge
    private lateinit var dataSourceFactory: DefaultHttpDataSource.Factory
    private val model: LiveTvViewModel by viewModel()
    private var hasBeenReady = false
    private val PlayerControlView.binding
        @OptIn(UnstableApi::class) get() = ControllerLiveTvBinding.bind(this.findViewById(R.id.cl_exo_controller))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLiveTvBinding.inflate(layoutInflater)
        enableEdgeToEdge()
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val title = intent.getStringExtra("title") ?: ""
        val data = intent.getSerializableExtra("data") as Channel
        binding.pvPlayer.controller.binding.filmTitle.text = title
        initializeDataSourceFactory()
        initializePlayer()
        setupPlayerControls()
        model.checkBookmark(data.nanoid)
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun initializeDataSourceFactory() {
        dataSourceFactory =
            DefaultHttpDataSource.Factory().setUserAgent(Util.getUserAgent(this, "SozoTV"))
                .setConnectTimeoutMs(30000).setReadTimeoutMs(30000)
                .setAllowCrossProtocolRedirects(true)
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun initializePlayer() {
        player = ExoPlayer.Builder(this).setLoadControl(PlayerMemory.loadControl(this).build()).build().also { player ->
            binding.pvPlayer.player = player
            liveEdge = LiveEdge(player)
            player.setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            val hlsMediaSource = HlsMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(liveStreamUrl ?: ""))
            player.setMediaSource(hlsMediaSource)
            player.playWhenReady = true
            player.prepare()
            player.setWakeMode(C.WAKE_MODE_LOCAL)

            player.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    binding.pvPlayer.controller.binding.exoPlayPaused.setImageResource(
                        if (isPlaying) R.drawable.ic_player_pause else R.drawable.ic_player_play
                    )
                }

                override fun onPlayerError(error: PlaybackException) {
                    super.onPlayerError(error)
                    if (!liveEdge.rejoin(error)) handlePlayerError(error)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    super.onPlaybackStateChanged(playbackState)
                    when (playbackState) {
                        Player.STATE_BUFFERING -> {
                            // Only take over the whole screen for the INITIAL load. For mid-stream
                            // re-buffering keep the player (and its focusable D-pad controls) on
                            // screen and let PlayerView's own spinner (show_buffering="always") show,
                            // otherwise focus is dropped on every stall of a live HLS stream.
                            if (!hasBeenReady) {
                                binding.progressBar.visibility = View.VISIBLE
                                binding.pvPlayer.visibility = View.GONE
                            }
                        }

                        Player.STATE_READY -> {
                            hasBeenReady = true
                            liveEdge.onReady()
                            binding.progressBar.visibility = View.GONE
                            binding.pvPlayer.visibility = View.VISIBLE
                            binding.errorLayout.visibility = View.GONE
                        }

                        Player.STATE_ENDED -> restartStream()
                    }
                }
            })
        }
        binding.pvPlayer.controller.binding.frameBackButton.setOnClickListener {
            finish()
        }
        model.isBookmark.observe(this) {
            binding.pvPlayer.controller.binding.exoBookmark.setImageResource(if (it) R.drawable.ic_bookmark_fill else R.drawable.ic_bookmark)
        }
        binding.pvPlayer.controller.binding.bookmarkBtn.setOnClickListener {
            val data = intent.getSerializableExtra("data") as Channel
            val entity = ChannelsEntity(
                data.nanoid,
                data.name,
                liveStreamUrl ?: "",
                data.country,
                data.language,
                data.isGeoBlocked
            )
            if (model.isBookmark.value == true) {
                model.removeBookmark(entity)
            } else {
                model.addBookmark(entity)
            }
        }
        binding.pvPlayer.controller.binding.exoPlayPauseContainer.setOnClickListener {
            if (player.isPlaying) {
                player.pause()
            } else {
                liveEdge.play()
            }

        }
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun setupPlayerControls() {
        val exoProgress: TrailerPlayerScreen.ExtendedTimeBar =
            binding.pvPlayer.findViewById(androidx.media3.ui.R.id.exo_progress)
        exoProgress.setForceDisabled(true)
        binding.pvPlayer.useController = true
        binding.pvPlayer.controllerAutoShow = true
        binding.pvPlayer.controllerHideOnTouch = true

        binding.retryButton.setOnClickListener {
            retryConnection()
        }
    }

    private fun handlePlayerError(error: PlaybackException) {
        binding.progressBar.visibility = View.GONE
        binding.pvPlayer.visibility = View.GONE
        binding.errorLayout.visibility = View.VISIBLE

        Log.w("LiveTvActivity", "playback failed: ${error.errorCodeName}", error)
        val errorMessage = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> R.string.error_network
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> R.string.error_timeout
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> R.string.player_error_live_stream
            else -> R.string.player_error_live_generic
        }

        binding.errorText.setText(errorMessage)
        Toast.makeText(this, errorMessage, Toast.LENGTH_LONG).show()
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun retryConnection() {
        binding.errorLayout.visibility = View.GONE
        binding.progressBar.visibility = View.VISIBLE

        player.let { player ->
            val hlsMediaSource = HlsMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(liveStreamUrl ?: ""))

            player.setMediaSource(hlsMediaSource)
            player.prepare()
            player.play()
        }
    }

    private fun restartStream() {
        player.let { player ->
            player.seekToDefaultPosition()
            player.prepare()
        }
    }

    override fun onPause() {
        super.onPause()
        if (::player.isInitialized) {
            player.pause()

        }
    }

    override fun onResume() {
        super.onResume()
        if (::player.isInitialized) {
            liveEdge.play()
        }
    }

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized) {
            player.stop()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        player.release()

    }

}
