package com.saikou.sozo_tv.presentation.screens.play

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.fragment.app.Fragment
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.core.view.isVisible
import com.saikou.sozo_tv.adapters.VideoServersAdapter
import com.saikou.sozo_tv.domain.player.NativeTracks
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
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.databinding.ControllerLiveTvBinding
import com.saikou.sozo_tv.databinding.LiveTvPlayerScreenBinding
import com.saikou.sozo_tv.engine.player.LiveEdge
import com.saikou.sozo_tv.engine.player.PlayerMemory
import com.saikou.sozo_tv.engine.player.ScreenAwake

class LiveTvPlayerScreen : Fragment() {
    private var _binding: LiveTvPlayerScreenBinding? = null
    private val binding get() = _binding!!

    private lateinit var player: ExoPlayer
    private lateinit var liveEdge: LiveEdge

    @OptIn(UnstableApi::class)
    private var trackSelector: DefaultTrackSelector? = null
    private var selectedAudio: NativeTracks.Option? = null

    private var hasBeenReady = false
    private lateinit var dataSourceFactory: DefaultHttpDataSource.Factory

    private val args by navArgs<LiveTvPlayerScreenArgs>()

    private val liveStreamUrl by lazy { args.url }

    private val PlayerControlView.binding
        @OptIn(UnstableApi::class) get() = ControllerLiveTvBinding.bind(this.findViewById(R.id.cl_exo_controller))

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = LiveTvPlayerScreenBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.pvPlayer.controller.binding.filmTitle.text = args.title
        initializeDataSourceFactory()
        initializePlayer()
        setupPlayerControls()
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun initializeDataSourceFactory() {
        dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(Util.getUserAgent(requireContext(), "SozoTV"))
            .setConnectTimeoutMs(30000)
            .setReadTimeoutMs(30000)
            .setAllowCrossProtocolRedirects(true)
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun initializePlayer() {
        val selector = DefaultTrackSelector(requireContext())
        trackSelector = selector
        player = ExoPlayer.Builder(requireContext())
            .setTrackSelector(selector)
            .setLoadControl(PlayerMemory.loadControl(requireContext()).build())
            .build()
            .also { player ->
                binding.pvPlayer.player = player
                liveEdge = LiveEdge(player)
                player.setAudioAttributes(
                    AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                    true,
                )

                val hlsMediaSource = HlsMediaSource.Factory(dataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(liveStreamUrl))

                player.setMediaSource(hlsMediaSource)
                player.playWhenReady = true
                player.prepare()
                player.setWakeMode(C.WAKE_MODE_NETWORK)
                player.addListener(ScreenAwake(requireActivity().window))

                player.addListener(object : Player.Listener {
                    override fun onTracksChanged(tracks: Tracks) = onLiveTracksChanged(tracks)

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _binding?.pvPlayer?.controller?.binding?.exoPlayPaused?.setImageResource(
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
        binding.pvPlayer.controller.binding.exoAudio.setOnClickListener { showAudioDialog() }

        binding.pvPlayer.controller.binding.frameBackButton.setOnClickListener {
            if (isAdded) {
                findNavController().navigateUp()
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
        val message = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                R.string.player_error_network

            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                R.string.player_error_live_stream

            else -> R.string.player_error_generic
        }

        binding.errorText.setText(message)
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun retryConnection() {
        binding.errorLayout.visibility = View.GONE
        binding.progressBar.visibility = View.VISIBLE

        player.let { player ->
            val hlsMediaSource = HlsMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(liveStreamUrl))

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

    @OptIn(UnstableApi::class)
    private fun onLiveTracksChanged(tracks: Tracks) {
        val b = _binding ?: return
        val audio = NativeTracks.audio(tracks, requireContext().trackWords())
        b.pvPlayer.controller.binding.exoAudio.isVisible = audio.size > 1
        if (selectedAudio != null && audio.none { it.label == selectedAudio?.label }) {
            selectedAudio = null
        }
    }

    @OptIn(UnstableApi::class)
    private fun showAudioDialog() {
        val options = NativeTracks.audio(player.currentTracks, requireContext().trackWords())
        if (options.isEmpty()) return
        val rows = options.map { VideoServersAdapter.ServerRow(it.label, it.detail) }
        val current = selectedAudio?.let { c -> options.indexOfFirst { it.label == c.label } }
            ?: options.indexOfFirst {
                runCatching { it.group.isTrackSelected(it.index) }.getOrDefault(false)
            }
        VideoServerDialog(
            rows,
            current.coerceAtLeast(0),
            titleRes = R.string.player_audio_title,
            subtitleRes = R.string.player_audio_subtitle,
        ).apply {
            setOnRowPicked { index ->
                selectedAudio = options.getOrNull(index)
                val sel = trackSelector ?: return@setOnRowPicked
                sel.setParameters(
                    sel.buildUponParameters()
                        .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                        .apply { selectedAudio?.let { addOverride(NativeTracks.overrideFor(it)) } }
                )
            }
        }.show(parentFragmentManager, "LiveAudioDialog")
    }

    override fun onDestroyView() {
        super.onDestroyView()
        requireActivity().window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (::player.isInitialized) {
            binding.pvPlayer.player = null
            player.release()
        }
        trackSelector = null
        // The fragment outlives its view on the back stack; holding the binding kept the whole
        // player view tree alive with it.
        _binding = null
    }

}
