package com.saikou.sozo_tv.presentation.screens.play

import com.saikou.sozo_tv.parser.sources.ExtensionParser
import android.animation.ObjectAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.TimeBar
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.bugsnag.android.Bugsnag
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.adapters.EpisodePlayerAdapter
import com.saikou.sozo_tv.adapters.SettingRow
import com.saikou.sozo_tv.adapters.VideoServersAdapter
import com.saikou.sozo_tv.components.SkipIntroView
import com.saikou.sozo_tv.components.UpNextOverlayView
import com.saikou.sozo_tv.data.extensions.ExtensionEngine
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import com.saikou.sozo_tv.data.model.SubTitle
import com.saikou.sozo_tv.data.model.VodMovieResponse
import com.saikou.sozo_tv.data.remote.remote.RemoteCommand
import com.saikou.sozo_tv.data.repository.AnilistTracker
import com.saikou.sozo_tv.data.repository.MalTracker
import com.saikou.sozo_tv.data.repository.RemoteControlManager
import com.saikou.sozo_tv.databinding.ContentControllerTvSeriesBinding
import com.saikou.sozo_tv.databinding.SeriesPlayerScreenBinding
import com.saikou.sozo_tv.domain.player.AutoAdvance
import com.saikou.sozo_tv.domain.player.EpisodeLookup
import com.saikou.sozo_tv.domain.player.NativeQualities
import com.saikou.sozo_tv.domain.player.NativeTracks
import com.saikou.sozo_tv.domain.player.PlaybackMark
import com.saikou.sozo_tv.domain.player.PlayerErrorPolicy
import com.saikou.sozo_tv.domain.player.RecoveryLadder
import com.saikou.sozo_tv.domain.player.SavePace
import com.saikou.sozo_tv.domain.player.SourceReason
import com.saikou.sozo_tv.domain.player.SubtitleChoice
import com.saikou.sozo_tv.domain.player.SubtitleMenu
import com.saikou.sozo_tv.domain.player.VideoOptionGroups
import com.saikou.sozo_tv.engine.player.DelayedTextRenderer
import com.saikou.sozo_tv.engine.player.LocalHlsProxy
import com.saikou.sozo_tv.engine.player.PlayerMemory
import com.saikou.sozo_tv.engine.player.StreamHttp
import com.saikou.sozo_tv.engine.player.SubtitleSideloader
import com.saikou.sozo_tv.parser.models.Data
import com.saikou.sozo_tv.parser.models.ShowResponse
import com.saikou.sozo_tv.presentation.screens.play.dialog.PlayerSettingsPopup
import com.saikou.sozo_tv.presentation.screens.play.dialog.SubtitleChooserDialog
import com.saikou.sozo_tv.presentation.viewmodel.PlayAnimeViewModel
import com.saikou.sozo_tv.utils.AppFailure
import com.saikou.sozo_tv.utils.LocalData
import com.saikou.sozo_tv.utils.Resource
import com.saikou.sozo_tv.utils.VttSpriteThumbnailLoader
import com.saikou.sozo_tv.utils.finishDeferred
import com.saikou.sozo_tv.utils.gone
import com.saikou.sozo_tv.utils.humanError
import com.saikou.sozo_tv.utils.loadImage
import com.saikou.sozo_tv.utils.visible
import com.saikou.sozo_tv.utils.words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import java.util.Locale

@OptIn(UnstableApi::class)
class SeriesPlayerScreen : Fragment() {

    private val remote: RemoteControlManager by inject()
    private val extensionEngine: ExtensionEngine by inject()
    private val anilistTracker: AnilistTracker by inject()
    private val malTracker: MalTracker by inject()
    private val model by viewModel<PlayAnimeViewModel>()
    private val args by navArgs<SeriesPlayerScreenArgs>()

    private var _binding: SeriesPlayerScreenBinding? = null
    private val binding get() = _binding!!
    private var _controls: ContentControllerTvSeriesBinding? = null
    private val controls get() = _controls!!

    private var player: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var mediaSession: MediaSession? = null
    private lateinit var http: StreamHttp
    private lateinit var sideloader: SubtitleSideloader
    private val prefs by lazy { PreferenceManager(requireContext()) }
    private val hlsProxyLazy = lazy { LocalHlsProxy(http.proxyClient) }
    private val hlsProxy by hlsProxyLazy

    private val episodeList = arrayListOf<Data>()
    private var episodeAdapter: EpisodePlayerAdapter? = null
    private var currentVod: VodMovieResponse? = null
    private var initialOpen = true
    private var switchingEpisode = false
    private var loadJob: Job? = null
    private var handledEpisode: Resource<VodMovieResponse>? = null
    private var handledQuality: Resource<VodMovieResponse>? = null
    private var episodeRequested = false
    private var pendingResume: WatchHistoryEntity? = null
    private var openDialogs = 0
    private val dialogOpen get() = openDialogs > 0
    private var lastFocusedControl: View? = null
    private var thumbnailsAvailable = false
    private var loadingJob: Job? = null
    private var toastJob: Job? = null
    private var bufferingRunnable: Runnable? = null
    private var bufferingWanted = false

    private var selectedNativeQuality: NativeQualities.Variant? = null
    private var selectedAudio: NativeTracks.Option? = null
    @Volatile
    private var selectedText: NativeTracks.Option? = null
    private var carried: CarriedTracks? = null
    private var subtitlesEnabled = true
    private var extractorSubtitles: List<SubTitle> = emptyList()
    private var onlineSubtitles: List<SubTitle> = emptyList()
    private var extractorSubtitleLabel: String? = null
    @Volatile
    private var subtitleOffsetMs = 0L
    private var subtitleOffsetJob: Job? = null
    private var subtitleFailure: String? = null

    @Volatile
    private var subtitleFileAttached = false

    private var playbackSpeed = 1.0f
    private var currentResizeIdx = 0
    private var errorRetry: (() -> Unit)? = null

    private val mark = PlaybackMark()
    private val savePace = SavePace()
    private var playWhenLoaded = false

    /** The link on its way was asked for by the player, not picked by the viewer. */
    private var recovering = false

    /** The link still playing while the one the viewer picked is being opened. */
    private var pickedFrom: Int? = null

    private var upNextShown = false
    private var upNextCancelled = false
    private val trackersReported = HashSet<Int>()
    private val tickHandler = Handler(Looper.getMainLooper())
    private var tickRunnable: Runnable? = null

    private val skipHandler = Handler(Looper.getMainLooper())
    private var skipIntroView: SkipIntroView? = null
    private var skipIntroBound = false

    private var thumbListenerAttached = false
    private var thumbLoader: VttSpriteThumbnailLoader? = null
    private var thumbLoadJob: Job? = null
    private var thumbFetchJob: Job? = null
    private var currentVttUrl = ""

    private val resizeModes = intArrayOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        AspectRatioFrameLayout.RESIZE_MODE_FILL,
    )

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = SeriesPlayerScreenBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requireActivity().window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        http = StreamHttp(requireContext())
        sideloader = SubtitleSideloader(requireContext().cacheDir) { http.subtitleClient }
        _controls = ContentControllerTvSeriesBinding.bind(
            binding.pvPlayer.controller.findViewById(R.id.cl_exo_controller_tv)
        )
        binding.pvPlayer.controllerAutoShow = false
        binding.pvPlayer.controller.addVisibilityListener { visibility ->
            val shown = visibility == View.VISIBLE
            binding.pvPlayer.subtitleView?.setBottomPaddingFraction(
                if (shown) SUBTITLE_PADDING_CONTROLS else SUBTITLE_PADDING_DEFAULT
            )
            if (!shown) showHint(null)
        }

        restorePrefs()
        wireControls()
        wireHints()
        wireErrorOverlay()
        installBackHandler()
        parentFragmentManager.registerFragmentLifecycleCallbacks(dialogWatcher, false)
        bindObservers()
        observeRemote()

        if (model.currentEpIndex < 0) model.currentEpIndex = args.currentIndex
        if (model.currentPart < 0) model.currentPart = args.currentPage.coerceAtLeast(1)
        controls.filmTitle.text = args.name
        updateEpisodeMeta()

        if (model.allEpisodeData.value !is Resource.Success) {
            showLoading(getString(R.string.part_are_episodes_loading, model.currentPart))
            model.getAllEpisodeByPage(
                model.currentPart, args.seriesMainId, ShowResponse(args.name, args.id, args.image)
            )
        }
    }

    private fun restorePrefs() {
        playbackSpeed = prefs.getPlaybackSpeed().takeIf { it in SPEEDS } ?: 1.0f
        currentResizeIdx = prefs.getResizeModeIndex().coerceIn(0, resizeModes.lastIndex)
        binding.pvPlayer.resizeMode = resizeModes[currentResizeIdx]
        subtitlesEnabled = prefs.isSubtitlesEnabled()
        extractorSubtitleLabel = prefs.getSubtitleLabel()
    }

    private fun wireControls() {
        controls.frameBackButton.setOnClickListener { navigateBack() }
        controls.exoPlayPauseContainer.setOnClickListener { togglePlayPause() }
        controls.exoNextTenContainer.setOnClickListener { seekBy(10_000) }
        controls.exoPrevTenContainer.setOnClickListener { seekBy(-10_000) }
        controls.exoNextContainer.setOnClickListener { openNextEpisode() }
        controls.exoPrevContainer.setOnClickListener { openPreviousEpisode() }
        controls.epListContainer.setOnClickListener {
            model.loadEpisodeProgress(episodeList.mapNotNull { ep -> ep.session })
            toggleSidebarRight(true)
        }
        binding.btnHideMenuRight.setOnClickListener { toggleSidebarRight(false) }
        binding.loadingSwitchSource.setOnClickListener { showServerDialog() }
        controls.exoSettings.setOnClickListener { showSettingsMenu() }
        controls.exoSubtidtle.setOnClickListener { onSubtitleButton() }
        controls.exoAudio.setOnClickListener { showAudioDialog() }
        controls.exoServer.setOnClickListener { showServerDialog() }
        controls.exoQuality.setOnClickListener { showQualityDialog() }
        updateSubtitleIcon(subtitlesEnabled)
        updatePlayPauseIcon(false)

        binding.pvPlayer.onNextEpisode = { openNextEpisode() }
        binding.pvPlayer.onPreviousEpisode = { openPreviousEpisode() }
        timeBar()?.setKeyTimeIncrement(10_000)
    }

    private fun wireHints() {
        val hints = listOf(
            controls.frameBackButton to R.string.player_hint_back,
            controls.epListContainer to R.string.player_hint_episodes,
            controls.exoPrevContainer to R.string.player_hint_prev_episode,
            controls.exoPrevTenContainer to R.string.player_hint_rewind,
            controls.exoNextTenContainer to R.string.player_hint_forward,
            controls.exoNextContainer to R.string.player_hint_next_episode,
            controls.exoServer to R.string.player_server_title,
            controls.exoQuality to R.string.player_quality_title,
            controls.exoSubtidtle to R.string.player_hint_subtitles,
            controls.exoAudio to R.string.player_hint_audio,
            controls.exoSettings to R.string.player_hint_settings,
        )
        hints.forEach { (view, res) ->
            view.setOnFocusChangeListener { _, has ->
                if (has) lastFocusedControl = view
                showHint(if (has) res else null)
            }
        }
        timeBar()?.setOnFocusChangeListener { _, has ->
            showHint(if (has) R.string.player_hint_seek else null)
        }
        controls.exoPlayPauseContainer.setOnFocusChangeListener { view, has ->
            if (_controls == null) return@setOnFocusChangeListener
            if (has) {
                lastFocusedControl = view
                showPlayPauseHint()
            } else {
                showHint(null)
            }
        }
    }

    private fun showHint(@StringRes res: Int?) {
        val c = _controls ?: return
        if (res == null) {
            c.controlHint.isVisible = false
            return
        }
        c.controlHint.setText(res)
        c.controlHint.isVisible = true
    }

    private fun showPlayPauseHint() {
        showHint(
            if (player?.isPlaying == true) R.string.player_hint_pause else R.string.player_hint_play
        )
    }

    private fun wireErrorOverlay() {
        val e = binding.playerError
        e.errorRetry.setOnClickListener {
            val retry = errorRetry
            hideError()
            retry?.invoke()
        }
        e.errorSwitchSource.setOnClickListener {
            val servers = VideoOptionGroups.servers(model.videoOptionsData.value.orEmpty())
            if (servers.size > 1) showServerDialog() else showQualityDialog()
        }
        e.errorBack.setOnClickListener { navigateBack() }
    }

    private fun installBackHandler() {
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when {
                        binding.sidebarRight.isVisible -> toggleSidebarRight(false)
                        binding.upNextOverlay.isShowing -> {
                            binding.upNextOverlay.dismiss()
                            upNextCancelled = true
                        }

                        else -> navigateBack()
                    }
                }
            })
    }

    private val dialogWatcher = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentResumed(fm: FragmentManager, f: Fragment) {
            if (f is DialogFragment) openDialogs++
        }

        override fun onFragmentPaused(fm: FragmentManager, f: Fragment) {
            if (f !is DialogFragment) return
            openDialogs = (openDialogs - 1).coerceAtLeast(0)
            if (openDialogs == 0) restoreControlFocus()
        }
    }

    private fun restoreControlFocus() {
        val b = _binding ?: return
        if (!isAdded) return
        if (b.loadingLayout.isVisible) {
            if (b.loadingSwitchSource.isVisible) b.loadingSwitchSource.requestFocus()
            return
        }
        if (b.playerError.root.isVisible) {
            b.playerError.errorRetry.requestFocus()
            return
        }
        if (b.sidebarRight.isVisible) {
            b.episodeRv.requestFocus()
            return
        }
        b.pvPlayer.showController()
        b.pvPlayer.post {
            if (_binding == null) return@post
            val target = lastFocusedControl?.takeIf { it.isShown }
                ?: controls.exoPlayPauseContainer
            target.requestFocus()
        }
    }

    private fun bindObservers() {
        model.allEpisodeData.observe(viewLifecycleOwner) { res ->
            when (res) {
                Resource.Loading ->
                    showLoading(getString(R.string.part_are_episodes_loading, model.currentPart))

                is Resource.Success -> {
                    episodeList.clear()
                    episodeList.addAll(res.data.data ?: listOf())
                    model.lastPart = res.data.last_page ?: 1
                    binding.textView9.text = resources.getQuantityString(
                        R.plurals.part_episode_count,
                        episodeList.size,
                        model.currentPart,
                        episodeList.size,
                    )
                    episodeAdapter = EpisodePlayerAdapter(model.currentEpIndex, args.image).also {
                        it.submitList(episodeList)
                        it.setOnEpisodeClick { position, _ ->
                            toggleSidebarRight(false)
                            openEpisode(position)
                        }
                    }
                    binding.episodeRv.adapter = episodeAdapter
                    updateEpisodeMeta()
                    model.loadEpisodeProgress(episodeList.mapNotNull { it.session })
                    if (!episodeRequested) {
                        episodeRequested = true
                        model.loadWatched(args.id)
                    }
                    pendingPartOpen?.let { last ->
                        pendingPartOpen = null
                        // The old index points into the old part; nothing of it is saved again.
                        model.currentEpIndex = -1
                        openEpisode(if (last) episodeList.lastIndex else 0)
                    }
                }

                is Resource.Error -> showError(
                    failureText(res.throwable),
                    canSwitch = false,
                ) {
                    model.getAllEpisodeByPage(
                        model.currentPart, args.seriesMainId,
                        ShowResponse(args.name, args.id, args.image),
                    )
                }

                else -> Unit
            }
        }

        model.isWatchedLiveData.observe(viewLifecycleOwner) { history ->
            if (model.currentEpisodeData.value is Resource.Success) return@observe
            openRequestedEpisode(history)
        }

        model.videoOptionsData.observe(viewLifecycleOwner) { options ->
            val list = options.orEmpty()
            controls.exoServer.isVisible = VideoOptionGroups.servers(list).size > 1
            controls.exoQuality.isVisible = list.isNotEmpty()
        }

        model.timeStamps.observe(viewLifecycleOwner) { stamps ->
            if (_controls == null) return@observe
            val starts = stamps
                ?.map { (it.interval.startTime * 1000).toLong() }
                ?.filter { it > 0 }
                ?.toLongArray()
            if (starts == null || starts.isEmpty()) {
                binding.pvPlayer.controller.setExtraAdGroupMarkers(null, null)
            } else {
                binding.pvPlayer.controller.setExtraAdGroupMarkers(
                    starts, BooleanArray(starts.size)
                )
            }
        }

        model.episodeProgress.observe(viewLifecycleOwner) { progress ->
            episodeAdapter?.setProgress(progress)
        }

        model.currentEpisodeData.observe(viewLifecycleOwner) { res ->
            when (res) {
                Resource.Loading -> {
                    hideError()
                    showLoading(loadingLabel())
                }

                is Resource.Success -> {
                    if (res === handledEpisode) return@observe
                    handledEpisode = res
                    startPlayback(res.data)
                }

                is Resource.Error -> {
                    hideLoading()
                    val servers = VideoOptionGroups.servers(model.videoOptionsData.value.orEmpty())
                    showError(
                        failureText(res.throwable),
                        canSwitch = servers.size > 1,
                        titleRes = R.string.player_error_title_load,
                    ) { retryEpisode() }
                }

                else -> Unit
            }
        }

        model.currentQualityEpisode.observe(viewLifecycleOwner) { res ->
            when (res) {
                Resource.Loading -> if (!recovering) showToast(switchingLabel())

                is Resource.Success -> {
                    if (res === handledQuality) return@observe
                    handledQuality = res
                    pickedFrom = null
                    if (initialOpen || switchingEpisode) startPlayback(res.data)
                    else playQualityVideo(res.data)
                    recovering = false
                }

                is Resource.Error -> {
                    hideToast()
                    recovering = false
                    val playing = pickedFrom?.takeIf { videoAlive() }
                    pickedFrom = null
                    if (playing != null) {
                        model.currentSelectedVideoOptionIndex = playing
                        showToast(getString(R.string.quality_switch_failed))
                        return@observe
                    }
                    showBuffering(false)
                    showError(
                        failureText(res.throwable),
                        canSwitch = model.videoOptionsData.value.orEmpty().size > 1,
                    ) { retryEpisode() }
                }

                else -> Unit
            }
        }
    }

    private fun failureText(error: Throwable): String {
        val reason = SourceReason.of(error)
        return when {
            error is AppFailure -> requireContext().humanError(error)
            // Without a network a resolver finds nothing either.
            !isOnline() -> getString(R.string.error_no_internet)
            reason is SourceReason.Known -> getString(reason.words)
            reason is SourceReason.Said -> reason.text
            else -> getString(R.string.player_error_load_episode)
        }
    }

    private fun isOnline(): Boolean {
        val manager = context?.getSystemService(ConnectivityManager::class.java) ?: return true
        val network = manager.activeNetwork ?: return false
        return manager.getNetworkCapabilities(network)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun switchingLabel(): String {
        val options = model.videoOptionsData.value.orEmpty()
        val option = options.getOrNull(model.currentSelectedVideoOptionIndex)
        val label = option?.let { opt ->
            VideoOptionGroups.resolutionOf(opt)?.let { "${it}p" } ?: opt.fansub.trim()
        }.orEmpty()
        return if (label.isBlank()) getString(R.string.quality_is_loading)
        else getString(R.string.player_switching_quality, label)
    }

    private fun showLoading(text: String) {
        val b = _binding ?: return
        loadingJob?.cancel()
        b.loadingLayout.animate().cancel()
        b.pvPlayer.hideController()
        b.loadingPoster.loadImage(args.image)
        b.loadingText.text = text
        b.loadingSwitchSource.isVisible = false
        b.loadingLayout.alpha = 1f
        b.loadingLayout.visible()
        loadingJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(LOADING_SLOW_MS)
            val v = _binding ?: return@launch
            v.loadingText.setText(R.string.player_loading_finding)
            delay(LOADING_STUCK_MS - LOADING_SLOW_MS)
            val w = _binding ?: return@launch
            w.loadingText.setText(R.string.player_loading_slow)
            if (VideoOptionGroups.servers(model.videoOptionsData.value.orEmpty()).size > 1) {
                w.loadingSwitchSource.isVisible = true
                w.loadingSwitchSource.requestFocus()
            }
        }
    }

    private fun hideLoading() {
        val b = _binding ?: return
        loadingJob?.cancel()
        loadingJob = null
        if (!b.loadingLayout.isVisible) return
        b.loadingLayout.animate().alpha(0f).setDuration(200)
            .withEndAction {
                val v = _binding ?: return@withEndAction
                v.loadingLayout.gone()
                v.loadingLayout.alpha = 1f
            }.start()
    }

    private fun showToast(text: String) {
        val b = _binding ?: return
        toastJob?.cancel()
        b.playerToast.text = text
        b.playerToast.alpha = 0f
        b.playerToast.isVisible = true
        b.playerToast.animate().alpha(1f).setDuration(150).start()
        toastJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(TOAST_MS)
            hideToast()
        }
    }

    private fun hideToast() {
        val b = _binding ?: return
        toastJob?.cancel()
        toastJob = null
        if (!b.playerToast.isVisible) return
        b.playerToast.animate().alpha(0f).setDuration(150)
            .withEndAction { _binding?.playerToast?.isVisible = false }.start()
    }

    /** 0 for a saved episode the source no longer lists and whose row does not say. */
    private fun currentEpisodeNumber(): Int {
        if (model.currentEpIndex < 0) {
            return EpisodeLookup.savedNumber(model.getWatchedHistoryEntity?.title) ?: 0
        }
        return episodeList.getOrNull(model.currentEpIndex)?.episode?.takeIf { it > 0 }
            ?: ((model.currentPart.coerceAtLeast(1) - 1) * ExtensionParser.EPISODE_PAGE_SIZE +
                model.currentEpIndex + 1)
    }

    /** "S2 · E1" for a show with seasons, where a bare number would not say which episode. */
    private fun seasonLabel(index: Int): String? = EpisodeLookup.seasonPlace(episodeList, index)
        ?.let { getString(R.string.season_episode_n, it.season, it.episode) }

    private fun loadingLabel(): String {
        seasonLabel(model.currentEpIndex)?.let { return "$it · ${getString(R.string.player_loading)}" }
        val number = currentEpisodeNumber()
        return if (number > 0) getString(R.string.episode_is_loading, number)
        else getString(R.string.player_loading)
    }

    /** What plays now; an episode the source no longer lists is still known by its reference. */
    private fun currentReference(): String =
        episodeList.getOrNull(model.currentEpIndex)?.session ?: args.id

    /**
     * The source this title came from. A title opened from all-sources search, or from history,
     * need not belong to the source that is currently active — and trackers and history key their
     * links by provider, so the active one filed the episode under the wrong title.
     */
    private fun contentProvider(): String =
        episodeList.getOrNull(model.currentEpIndex)?.serverId?.takeIf { it.isNotBlank() }
            ?: extensionEngine.getActiveProvider().orEmpty()

    private fun openRequestedEpisode(hasRow: Boolean) {
        val row = model.getWatchedHistoryEntity.takeIf { hasRow }
        model.currentEpIndex =
            EpisodeLookup.indexOf(episodeList, model.currentEpIndex, args.id, row?.title)
        episodeAdapter?.selectEpisode(model.currentEpIndex)
        updateEpisodeMeta()
        val reference = currentReference()
        if (row != null && reference != args.id) model.reissued = reference to row
        requestEpisode(isHistory = hasRow)
    }

    private fun requestEpisode(isHistory: Boolean = false) {
        mark.clear()
        recovering = false
        pickedFrom = null
        model.getCurrentEpisodeVodAnime(
            currentReference(), args.seriesMainId, isHistory, currentSourceNumber()
        )
    }

    private fun currentSourceNumber(): Int =
        if (model.currentEpIndex < 0) currentEpisodeNumber()
        else episodeList.getOrNull(model.currentEpIndex)?.episode ?: 0

    private fun openEpisode(index: Int) {
        if (index == model.currentEpIndex) return
        if (index !in episodeList.indices) {
            // The player holds one 100-episode part. Past either end of it, the next or the
            // previous part is loaded and played on from, instead of stopping at episode 100.
            val target = if (index < 0) model.currentPart - 1 else model.currentPart + 1
            if (episodeList.isNotEmpty() && target in 1..model.lastPart) {
                switchPart(target, openLast = index < 0)
                return
            }
            showToast(
                getString(
                    if (index < 0) R.string.this_is_the_first_episode
                    else R.string.this_is_the_last_episode
                )
            )
            return
        }
        persistProgress()
        model.loadEpisodeProgress(episodeList.mapNotNull { it.session })
        switchingEpisode = true
        loadJob?.cancel()
        stopProgressTracking()
        binding.upNextOverlay.dismiss()
        player?.let {
            it.stop()
            it.clearMediaItems()
        }
        showBuffering(false)
        model.currentEpIndex = index
        episodeAdapter?.selectEpisode(index)
        updateEpisodeMeta()
        requestEpisode()
    }

    private fun openNextEpisode() = stepEpisode(1)

    private fun openPreviousEpisode() = stepEpisode(-1)

    private fun stepEpisode(by: Int) {
        // Nobody knows what follows an episode the source no longer lists; the viewer picks.
        if (model.currentEpIndex < 0 && episodeList.isNotEmpty()) toggleSidebarRight(true)
        else openEpisode(model.currentEpIndex + by)
    }

    /** Set while another part loads: whether to open its last episode (true) or its first. */
    private var pendingPartOpen: Boolean? = null

    private fun hasNextPart() = model.currentPart < model.lastPart

    private fun switchPart(part: Int, openLast: Boolean) {
        persistProgress()
        loadJob?.cancel()
        stopProgressTracking()
        binding.upNextOverlay.dismiss()
        player?.stop()
        pendingPartOpen = openLast
        model.currentPart = part
        model.getAllEpisodeByPage(
            part, args.seriesMainId, ShowResponse(args.name, args.id, args.image),
        )
    }

    private fun startPlayback(vod: VodMovieResponse) {
        val p = ensurePlayer()
        currentVod = vod
        http.headers = vod.header

        hideError()
        binding.pvPlayer.visible()
        binding.upNextOverlay.dismiss()
        upNextShown = false
        upNextCancelled = false
        switchingEpisode = false
        stopProgressTracking()
        skipIntroView?.resetSkippedTimestamps()
        skipIntroBound = false
        selectedNativeQuality = null
        selectedAudio = null
        selectedText = null
        carried = null
        onlineSubtitles = emptyList()

        adoptSubtitleList(vod.subtitleList.orEmpty())
        setupOrUpdatePreviewThumbnails(vod.thumbnail, vod.header)
        applySubtitleStyle()
        controls.filmTitle.text = args.name
        updateEpisodeMeta()
        episodeAdapter?.selectEpisode(model.currentEpIndex)

        val preferExternal = requireContext().getSharedPreferences("playback_quality", android.content.Context.MODE_PRIVATE)
            .getString("player_engine", "internal") == "external"
        val openedExternal = preferExternal && openExternalPlayer(vod)
        val history = model.getWatchedHistoryEntity
        val saved = history?.lastPosition ?: 0L
        val askResume = initialOpen && model.isWatched && saved > 0
        val startAt = if (initialOpen) saved.coerceAtLeast(0L)
        else AutoAdvance.resumePosition(saved, history?.totalDuration ?: 0L)
        initialOpen = false

        p.stop()
        p.clearMediaItems()
        savePace.saved(startAt, SystemClock.elapsedRealtime())
        loadSource(vod, startAt, autoPlay = !askResume && !openedExternal) {
            if (askResume && !openedExternal && history != null) offerResume(history)
        }
        controls.exoPlayPauseContainer.requestFocus()
    }

    private fun playQualityVideo(vod: VodMovieResponse) {
        val p = ensurePlayer()
        if (recovering && p.isPlaying) return
        val resume = resumePosition()
        currentVod = vod
        http.headers = vod.header
        hideError()
        stopProgressTracking()
        // A server or quality the viewer picked replaces the old quality; a dead link does not.
        carryTracks(keepQuality = recovering)
        adoptSubtitleList(vod.subtitleList.orEmpty())
        p.stop()
        p.clearMediaItems()
        loadSource(vod, resume, autoPlay = if (recovering) null else true)
    }

    private fun resumePosition(): Long {
        player?.let { mark.seen(it.currentPosition, it.duration) }
        return mark.positionMs
    }

    /** What the viewer chose on another link of this episode, for as long as it is not offered. */
    private data class CarriedTracks(
        val quality: NativeQualities.Variant?,
        val audio: NativeTracks.Option?,
        val text: NativeTracks.Option?,
    )

    private fun carryTracks(keepQuality: Boolean) {
        carried = CarriedTracks(
            quality = if (keepQuality) selectedNativeQuality ?: carried?.quality else null,
            audio = selectedAudio ?: carried?.audio,
            text = selectedText ?: carried?.text,
        )
        selectedNativeQuality = null
        selectedAudio = null
        selectedText = null
    }

    private fun restoreCarriedTracks(tracks: Tracks, audio: List<NativeTracks.Option>) {
        val was = carried ?: return
        if (selectedNativeQuality == null) {
            was.quality?.let { NativeQualities.same(NativeQualities.of(tracks), it) }?.let {
                selectedNativeQuality = it
                applyNativeQuality()
            }
        }
        if (selectedAudio == null) {
            was.audio?.let { NativeTracks.same(audio, it) }?.let {
                selectedAudio = it
                applyTrack(C.TRACK_TYPE_AUDIO, it)
            }
        }
        if (selectedText == null && subtitlesEnabled) {
            was.text?.let { NativeTracks.same(builtInSubtitles(tracks), it) }?.let {
                selectedText = it
                applyTrack(C.TRACK_TYPE_TEXT, it)
            }
        }
    }

    /** Retry asks the source for new links: the old ones are what just failed. */
    private fun retryEpisode() {
        hideError()
        if (currentVod == null || initialOpen || switchingEpisode) return requestEpisode()
        player?.playWhenReady = true
        model.recovery.retry(
            model.videoOptionsData.value.orEmpty(), model.currentSelectedVideoOptionIndex
        )
        refreshLinks()
    }

    private fun refreshLinks() {
        announceRecovery(R.string.player_refreshing_link)
        model.refreshLinks(currentReference(), args.seriesMainId, currentSourceNumber())
    }

    private fun announceRecovery(@StringRes text: Int) {
        recovering = true
        val b = _binding ?: return
        if (b.loadingLayout.isVisible) {
            b.loadingText.setText(text)
        } else {
            showToast(getString(text))
            showBuffering(true)
        }
    }

    private fun videoAlive(): Boolean =
        player?.let { it.playbackState != Player.STATE_IDLE } == true

    /** The viewer's own pick. One that fails while a video plays leaves that video playing. */
    private fun pickOption(target: Int) {
        val current = model.currentSelectedVideoOptionIndex
        if (target == current) {
            if (binding.playerError.root.isVisible) retryEpisode()
            return
        }
        hideError()
        recovering = false
        pickedFrom = if (videoAlive()) pickedFrom ?: current else null
        model.recovery.reset()
        model.currentSelectedVideoOptionIndex = target
        model.updateQualityByIndex(fallback = pickedFrom == null)
    }

    /** [autoPlay] null leaves play and pause as they are when the source is ready. */
    private fun loadSource(
        vod: VodMovieResponse,
        startAt: Long,
        autoPlay: Boolean?,
        then: () -> Unit = {},
    ) {
        loadJob?.cancel()
        mark.moveTo(startAt)
        playWhenLoaded = autoPlay == true
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val source = try {
                withContext(Dispatchers.IO) {
                    val url = effectiveStreamUrl(vod, signedUrl(vod))
                    withSeparateAudio(buildPlaybackSource(url, vod.type), vod)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                handlePlaybackError(PlaybackException("Could not prepare stream", error,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
                return@launch
            }
            val p = player ?: return@launch
            if (_binding == null) return@launch
            p.setMediaSource(source)
            applyNativeQuality()
            setTextRendererEnabled(subtitlesEnabled)
            selectedText?.let { applyTrack(C.TRACK_TYPE_TEXT, it) }
            if (playbackSpeed != 1.0f) p.setPlaybackSpeed(playbackSpeed)
            p.prepare()
            // The viewer may have moved while the source was being prepared.
            mark.positionMs.takeIf { it > 0 }?.let(p::seekTo)
            autoPlay?.let { p.playWhenReady = it }
            reportSubtitleFailure()
            then()
        }
    }

    private fun offerResume(history: WatchHistoryEntity) {
        if (!viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            pendingResume = history
            return
        }
        pendingResume = null
        val dialog = AlertPlayerDialog(history)
        dialog.setNoClearListener {
            dialog.dismiss()
            viewLifecycleOwner.lifecycleScope.launch {
                model.removeHistory(args.id)
                mark.moveTo(0)
                player?.seekTo(0)
                player?.play()
            }
        }
        dialog.setYesContinueListener {
            dialog.dismiss()
            player?.play()
        }
        dialog.show(parentFragmentManager, "ConfirmationDialog")
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val ctx = requireContext()
        val renderers = object : DefaultRenderersFactory(ctx) {
            override fun buildTextRenderers(
                context: Context, output: TextOutput, outputLooper: Looper,
                extensionRendererMode: Int, out: ArrayList<Renderer>,
            ) {
                val first = out.size
                super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
                for (i in first until out.size) {
                    out[i] = DelayedTextRenderer(out[i], ::streamTextDelayMs)
                }
            }
        }
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(MediaCodecSelector.DEFAULT)
            .setEnableAudioFloatOutput(false)
        val selector = DefaultTrackSelector(ctx).apply {
            setParameters(
                buildUponParameters().setPreferredAudioLanguages(*preferredAudioLanguages())
            )
        }
        val loadControl = PlayerMemory.loadControl(ctx)
            .setBufferDurationsMs(30_000, 90_000, 2_500, 5_000)
            .build()
        val p = ExoPlayer.Builder(ctx, renderers)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            .build()
        p.setWakeMode(C.WAKE_MODE_NETWORK)
        p.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true
        )
        p.addListener(playerListener)
        mediaSession = MediaSession.Builder(ctx, p).build()
        binding.pvPlayer.player = p
        trackSelector = selector
        player = p
        return p
    }

    /** A subtitle file already carries the viewer's timing; a track inside the video does not. */
    private fun streamTextDelayMs(): Long =
        if (selectedText == null && subtitleFileAttached) 0L else subtitleOffsetMs

    private val playerListener = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            if (_binding == null) return
            val audio = NativeTracks.audio(tracks, requireContext().trackWords())
            controls.exoAudio.isVisible = audio.size > 1
            restoreCarriedTracks(tracks, audio)
            if (selectedAudio != null && audio.none { it.label == selectedAudio?.label }) {
                selectedAudio = null
            }
            if (selectedAudio == null) {
                val want = prefs.getAudioLanguage()
                if (!want.isNullOrBlank()) {
                    audio.firstOrNull { it.language.equals(want, ignoreCase = true) }?.let {
                        selectedAudio = it
                        applyTrack(C.TRACK_TYPE_AUDIO, it)
                    }
                }
            }
            if (subtitlesEnabled && selectedText == null) {
                val file = NativeTracks.text(tracks) { SubtitleSideloader.isSideloaded(it.id) }.firstOrNull()
                if (file != null && !isPlaying(file)) applyTrack(C.TRACK_TYPE_TEXT, file)
            }
            updateEpisodeMeta()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (_binding != null) updateEpisodeMeta()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val b = _binding ?: return
            updatePlayPauseIcon(isPlaying)
            if (controls.exoPlayPauseContainer.isFocused) showPlayPauseHint()
            b.pvPlayer.controllerShowTimeoutMs = if (isPlaying) CONTROLS_TIMEOUT_MS else 0
            if (isPlaying) {
                startProgressTracking()
            } else {
                stopProgressTracking()
                player?.let { updateRemaining(it.currentPosition, it.duration) }
                val busy = dialogOpen || b.upNextOverlay.isShowing ||
                    b.playerError.root.isVisible || b.sidebarRight.isVisible ||
                    b.loadingLayout.isVisible
                if (!busy && player?.playWhenReady == false) b.pvPlayer.showController()
            }
        }

        override fun onRenderedFirstFrame() {
            hideLoading()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) mark.moveTo(newPosition.positionMs)
            player?.let { updateRemaining(it.currentPosition, it.duration) }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e("PLAYER_ERR", "code=${error.errorCodeName}", error)
            showBuffering(false)
            Bugsnag.notify(
                Exception(
                    "Playback ${error.errorCodeName}: ${currentVod?.urlobj} | " +
                        "${model.parser.name} | ${error.message}"
                )
            )
            handlePlaybackError(error)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (_binding == null) return
            when (playbackState) {
                Player.STATE_READY -> {
                    showBuffering(false)
                    hideLoading()
                    bindSkipIntroOnce()
                    player?.let { updateRemaining(it.currentPosition, it.duration) }
                }

                Player.STATE_BUFFERING -> showBuffering(true)

                Player.STATE_ENDED -> {
                    showBuffering(false)
                    onPlaybackEnded()
                }

                else -> Unit
            }
        }
    }

    private fun updatePlayPauseIcon(isPlaying: Boolean) {
        _controls?.exoPlayPaused?.setImageResource(
            if (isPlaying) R.drawable.ic_player_pause else R.drawable.ic_player_play
        )
    }

    private fun onPlaybackEnded() {
        stopProgressTracking()
        if (switchingEpisode) return
        val p = player ?: return
        if (p.duration <= 0) return
        if (binding.upNextOverlay.isShowing) return
        when {
            model.currentEpIndex < 0 ||
                model.currentEpIndex >= episodeList.size - 1 && !hasNextPart() -> showEndCard()
            !upNextCancelled -> openNextEpisode()
            else -> binding.pvPlayer.showController()
        }
    }

    private fun bindSkipIntroOnce() {
        if (skipIntroBound) return
        val p = player ?: return
        skipIntroBound = true
        skipIntroView?.detach()
        skipIntroView = SkipIntroView(
            binding.pvPlayer, p, model, skipHandler, args.idMal,
            episodeList.getOrNull(model.currentEpIndex)?.episode ?: 0, p.duration / 1000,
        ).also { view ->
            runCatching { view.initialize() }.onFailure {
                Log.w("SeriesPlayerScreen", "SkipIntro init failed: ${it.message}")
            }
        }
    }

    private fun handlePlaybackError(error: PlaybackException) {
        // The link the viewer picked meanwhile is still being opened and replaces this one.
        if (pickedFrom != null) return showBuffering(true)
        val options = model.videoOptionsData.value.orEmpty()
        val kind = PlayerErrorPolicy.kindOf(error.errorCode)
        val step = model.recovery.failed(
            kind, options, model.currentSelectedVideoOptionIndex, isOnline()
        )
        when (step) {
            is RecoveryLadder.Step.OtherLink -> {
                model.currentSelectedVideoOptionIndex = step.index
                announceRecovery(
                    if (kind == PlayerErrorPolicy.Kind.CODEC) R.string.player_switching_source
                    else R.string.player_trying_next_link
                )
                model.updateQualityByIndex(rememberChoice = false)
            }

            RecoveryLadder.Step.FreshLinks -> refreshLinks()

            RecoveryLadder.Step.Offline ->
                showError(getString(R.string.error_no_internet), canSwitch = false) { retryEpisode() }

            RecoveryLadder.Step.GiveUp -> {
                val message = when (kind) {
                    PlayerErrorPolicy.Kind.CODEC -> R.string.player_error_codec
                    PlayerErrorPolicy.Kind.SOURCE -> R.string.player_error_source
                    PlayerErrorPolicy.Kind.NETWORK -> R.string.player_error_network
                    PlayerErrorPolicy.Kind.GENERIC -> R.string.player_error_generic
                }
                showError(getString(message), canSwitch = options.size > 1) { retryEpisode() }
            }
        }
    }

    private fun showEndCard() {
        val b = _binding ?: return
        errorRetry = {
            player?.seekTo(0)
            player?.play()
        }
        b.pvPlayer.hideController()
        b.upNextOverlay.dismiss()
        val e = b.playerError
        e.errorTitle.setText(R.string.player_end_title)
        e.errorMessage.setText(R.string.player_end_message)
        e.errorRetry.setText(R.string.player_end_replay)
        e.errorSwitchSource.isVisible = false
        e.errorRetry.nextFocusRightId = R.id.error_back
        e.errorBack.nextFocusLeftId = R.id.error_retry
        e.root.isVisible = true
        e.errorRetry.post { e.errorRetry.requestFocus() }
    }

    private fun showError(
        message: String,
        canSwitch: Boolean,
        titleRes: Int = R.string.player_error_title,
        retry: () -> Unit,
    ) {
        val b = _binding ?: return
        errorRetry = retry
        hideLoading()
        b.pvPlayer.hideController()
        b.upNextOverlay.dismiss()
        val e = b.playerError
        e.errorRetry.setText(R.string.player_error_retry)
        e.errorTitle.setText(titleRes)
        e.errorMessage.text = message
        e.errorSwitchSource.isVisible = canSwitch
        e.errorRetry.nextFocusRightId =
            if (canSwitch) R.id.error_switch_source else R.id.error_back
        e.errorBack.nextFocusLeftId =
            if (canSwitch) R.id.error_switch_source else R.id.error_retry
        e.root.isVisible = true
        e.errorRetry.post { e.errorRetry.requestFocus() }
    }

    private fun hideError() {
        val b = _binding ?: return
        if (!b.playerError.root.isVisible) return
        b.playerError.root.isVisible = false
        errorRetry = null
    }

    private fun showBuffering(show: Boolean) {
        val b = _binding ?: return
        bufferingRunnable?.let { tickHandler.removeCallbacks(it) }
        bufferingRunnable = null
        if (!show) {
            if (!bufferingWanted) return
            bufferingWanted = false
            b.bufferingIndicator.animate().cancel()
            b.bufferingIndicator.animate().alpha(0f).setDuration(120)
                .withEndAction { _binding?.bufferingIndicator?.isVisible = false }.start()
            return
        }
        if (bufferingWanted || b.loadingLayout.isVisible) return
        bufferingWanted = true
        val runnable = Runnable {
            val v = _binding ?: return@Runnable
            if (v.loadingLayout.isVisible || !bufferingWanted) return@Runnable
            v.bufferingIndicator.animate().cancel()
            v.bufferingIndicator.alpha = 0f
            v.bufferingIndicator.isVisible = true
            v.bufferingIndicator.animate().alpha(1f).setDuration(150).start()
        }
        bufferingRunnable = runnable
        tickHandler.postDelayed(runnable, BUFFERING_DELAY_MS)
    }

    private fun togglePlayPause() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    private fun seekBy(deltaMs: Long) {
        val p = player ?: return
        val duration = p.duration
        var target = (p.currentPosition + deltaMs).coerceAtLeast(0L)
        if (duration > 0) target = target.coerceAtMost(duration)
        p.seekTo(target)
    }

    private fun timeBar(): TrailerPlayerScreen.ExtendedTimeBar? =
        binding.pvPlayer.controller.findViewById(androidx.media3.ui.R.id.exo_progress)

    private fun updateEpisodeMeta() {
        val c = _controls ?: return
        val season = seasonLabel(model.currentEpIndex)
        val number = currentEpisodeNumber()
        val height = player?.videoFormat?.height ?: 0
        c.episodeMeta.text = when {
            season != null -> if (height > 0) "$season · ${height}p" else season
            height > 0 -> getString(R.string.player_episode_meta_quality, number, height)
            else -> getString(R.string.player_episode_meta, number)
        }
        c.episodeMeta.isVisible = season != null || number > 0
    }

    private fun updateRemaining(positionMs: Long, durationMs: Long) {
        val c = _controls ?: return
        if (durationMs <= 0) {
            c.exoRemaining.isVisible = false
            return
        }
        val remaining = (durationMs - positionMs).coerceAtLeast(0L) / 1000
        val h = remaining / 3600
        val m = (remaining / 60) % 60
        val s = remaining % 60
        c.exoRemaining.text = if (h > 0) {
            String.format(Locale.ROOT, "−%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.ROOT, "−%02d:%02d", m, s)
        }
        c.exoRemaining.isVisible = true
    }

    private fun stopProgressTracking() {
        tickRunnable?.let { tickHandler.removeCallbacks(it) }
        tickRunnable = null
    }

    private fun startProgressTracking() {
        stopProgressTracking()
        val runnable = object : Runnable {
            override fun run() {
                val p = player
                if (p == null || _binding == null) return
                val position = p.currentPosition
                val duration = p.duration
                updateRemaining(position, duration)
                if (p.isPlaying && !switchingEpisode) {
                    mark.seen(position, duration)
                    model.recovery.played(1000)
                    if (savePace.due(position, SystemClock.elapsedRealtime())) persistProgress()
                    if (AutoAdvance.shouldStart(position, duration, upNextShown || upNextCancelled)) {
                        showUpNext()
                    }
                    if (duration > 0 && position >= duration * TRACKER_WATCHED_FRACTION) {
                        reportToTrackers()
                    }
                }
                tickHandler.postDelayed(this, 1000)
            }
        }
        tickRunnable = runnable
        tickHandler.post(runnable)
    }

    private fun showUpNext() {
        if (dialogOpen || binding.playerError.root.isVisible || model.currentEpIndex < 0) return
        val next = model.currentEpIndex + 1
        val ep = episodeList.getOrNull(next)
        // The first episode of the next part is not loaded yet; it is announced by number.
        if (ep == null && !(next == episodeList.size && hasNextPart())) return
        upNextShown = true
        binding.pvPlayer.hideController()
        val number = ep?.episode?.takeIf { it > 0 } ?: (currentEpisodeNumber() + 1)
        val label = when {
            ep != null -> seasonLabel(next)
            // It may open a new season, which starts its numbers over.
            seasonLabel(model.currentEpIndex) != null -> getString(R.string.player_hint_next_episode)
            else -> null
        }
        binding.upNextOverlay.show(
            UpNextOverlayView.Spec(
                title = args.name,
                episodeLabel = label ?: getString(R.string.player_up_next_episode, number),
                thumbnailUrl = ep?.snapshot ?: args.image,
                seconds = AutoAdvance.COUNTDOWN_SECONDS,
            ),
            onPlayNow = { openEpisode(next) },
            onCancel = { upNextCancelled = true },
        )
    }

    private fun reportToTrackers() {
        // The real episode number, not the index into this 100-episode part: episode 101 used
        // to be reported as episode 1, so nothing past the first part ever reached AniList/MAL.
        val episodeNumber = currentEpisodeNumber()
        if (episodeNumber <= 0 || !trackersReported.add(episodeNumber)) return
        val contentId = args.seriesMainId
        if (contentId.isBlank()) {
            trackersReported.remove(episodeNumber)
            return
        }
        val provider = contentProvider()
        anilistTracker.reportEpisodeAsync(
            provider = provider, contentId = contentId, title = args.name,
            episodeNumber = episodeNumber,
        )
        malTracker.reportEpisodeAsync(
            provider = provider, contentId = contentId, title = args.name,
            episodeNumber = episodeNumber,
        )
    }

    private fun observeRemote() {
        remote.start()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { remote.commands.collect(::handleRemote) }
                launch { reportStateWhileVisible() }
            }
        }
    }

    private fun handleRemote(command: RemoteCommand) {
        val p = player ?: return
        when (command.type) {
            "play" -> p.play()
            "pause" -> p.pause()
            "playpause" -> togglePlayPause()
            "stop" -> navigateBack()
            "seek" -> command.positionMs?.let { p.seekTo(it.coerceAtLeast(0)) }
            "seekBy" -> command.deltaMs?.let { seekBy(it) }
            "volume" -> command.value?.let { p.volume = it.toFloat().coerceIn(0f, 1f) }
            "next" -> openNextEpisode()
            "prev" -> openPreviousEpisode()
        }
    }

    private suspend fun reportStateWhileVisible() {
        while (true) {
            val p = player
            if (p != null && _binding != null) {
                remote.report(
                    screen = "player",
                    title = args.name,
                    episode = seasonLabel(model.currentEpIndex)
                        ?: episodeList.getOrNull(model.currentEpIndex)?.episode?.toString(),
                    playing = p.isPlaying,
                    positionMs = p.currentPosition.coerceAtLeast(0),
                    durationMs = p.duration.takeIf { it > 0 },
                )
            }
            delay(2_000)
        }
    }

    private fun navigateBack() {
        if (!isAdded) return
        val nav = runCatching { findNavController() }.getOrNull() ?: return
        // Opened from history, the player is all this activity holds: whatever is under it is where
        // the viewer came from.
        if (nav.previousBackStackEntry == null) activity?.finishDeferred() else nav.navigateUp()
    }

    private class Setting(
        val label: String,
        val value: String,
        val options: List<SettingRow>,
        val apply: (Int) -> Unit,
    )

    private fun buildSettings(): List<Setting> {
        val out = mutableListOf<Setting>()
        val options = model.videoOptionsData.value.orEmpty()
        val p = player

        val servers = VideoOptionGroups.servers(options)
        if (servers.size > 1) {
            out += Setting(
                getString(R.string.player_server_title),
                VideoOptionGroups.serverOf(options, model.currentSelectedVideoOptionIndex)
                    .ifEmpty { getString(R.string.server_main) },
                emptyList(),
            ) { showServerDialog() }
        }

        val variants = p?.let { NativeQualities.of(it.currentTracks) } ?: emptyList()
        if (variants.isNotEmpty()) {
            val rows = buildList {
                add(
                    SettingRow(
                        getString(R.string.quality_auto), getString(R.string.quality_auto_hint),
                        ticked = selectedNativeQuality == null,
                    )
                )
                variants.forEach {
                    add(
                        SettingRow(
                            "${it.height}p", NativeQualities.bitrateLabel(it.bitrate),
                            ticked = selectedNativeQuality == it,
                        )
                    )
                }
            }
            out += Setting(
                getString(R.string.player_quality_title),
                selectedNativeQuality?.let { "${it.height}p" } ?: getString(R.string.quality_auto),
                rows,
            ) { i ->
                carried = carried?.copy(quality = null)
                selectedNativeQuality = if (i == 0) null else variants.getOrNull(i - 1)
                applyNativeQuality()
            }
        } else if (options.isNotEmpty()) {
            out += Setting(getString(R.string.player_quality_title), "", emptyList()) {
                showQualityDialog()
            }
        }

        val audio = p?.let { NativeTracks.audio(it.currentTracks, requireContext().trackWords()) } ?: emptyList()
        if (audio.isNotEmpty()) {
            val playing = audio.firstOrNull { isPlaying(it) }
            out += Setting(
                getString(R.string.player_audio_title),
                (selectedAudio ?: playing)?.label.orEmpty(),
                audio.map {
                    SettingRow(it.label, it.detail, ticked = it == (selectedAudio ?: playing))
                },
            ) { i ->
                carried = carried?.copy(audio = null)
                selectedAudio = audio.getOrNull(i)
                rememberAudioChoice(selectedAudio)
                applyTrack(C.TRACK_TYPE_AUDIO, selectedAudio)
            }
        }

        val builtIn = builtInSubtitles()
        out += Setting(
            getString(R.string.player_subtitle_title),
            SubtitleMenu.rows(extractorSubtitles, builtIn).getOrNull(currentSubtitleRow(builtIn))?.label
                ?: getString(R.string.off),
            emptyList(),
        ) { onSubtitleButton() }

        out += Setting(
            getString(R.string.player_speed_title),
            speedLabel(playbackSpeed),
            SPEEDS.map { SettingRow(speedLabel(it), ticked = it == playbackSpeed) },
        ) { i -> setPlaybackSpeed(SPEEDS.getOrNull(i) ?: 1.0f) }

        out += Setting(
            getString(R.string.player_resize_title),
            resizeLabels.getOrElse(currentResizeIdx) { "" },
            resizeLabels.mapIndexed { i, label ->
                SettingRow(label, resizeHints[i], ticked = i == currentResizeIdx)
            },
        ) { i -> setResizeMode(i) }
        currentVod?.let { vod ->
            out += Setting(getString(R.string.player_external), "", emptyList()) { openExternalPlayer(vod) }
            out += Setting(getString(R.string.player_download), "", emptyList()) { downloadCurrent(vod) }
        }
        out += Setting(getString(R.string.player_watch_party), "", emptyList()) { openWatchParty() }
        return out
    }

    private fun downloadCurrent(vod: VodMovieResponse) {
        val episode = seasonLabel(model.currentEpIndex)
            ?: currentEpisodeNumber().takeIf { it > 0 }?.toString()
        val title = if (model.contentIsSeries == true && episode != null) "${args.name} · $episode" else args.name
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val signed = if (vod.signerJson == null) vod
                    else vod.copy(urlobj = withContext(Dispatchers.IO) { signedUrl(vod) })
                com.saikou.sozo_tv.engine.download.TvDownloads.enqueue(requireContext(), title, signed)
                showToast(getString(R.string.player_download_started))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showToast(requireContext().humanError(error))
            }
        }
    }

    private fun openExternalPlayer(vod: VodMovieResponse): Boolean {
        val uri = android.net.Uri.parse(vod.urlobj)
        if (!com.saikou.sozo_tv.domain.player.ExternalPlaybackRules.canOpen(vod.urlobj, vod.drm, vod.useLocalProxy)) {
            showToast(getString(R.string.player_external_unsupported))
            return false
        }
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*")
            .putExtra("title", args.name)
            .putExtra("headers", com.saikou.sozo_tv.domain.player.ExternalPlaybackRules.headerArray(vod.header))
        // These hints are understood by common TV players; the standard intent has no header API.
        vod.header.entries.firstOrNull { it.key.equals("Referer", true) }?.value?.let { intent.putExtra("http-referrer", it) }
        vod.header.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value?.let { intent.putExtra("http-user-agent", it) }
        val candidates = requireContext().packageManager.queryIntentActivities(intent,
            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        val realPlayers = candidates.filter {
            com.saikou.sozo_tv.domain.player.ExternalPlaybackRules.isPlayerPackage(it.activityInfo.packageName)
        }
        if (realPlayers.isEmpty()) {
            showToast(getString(R.string.player_external_unavailable))
            return false
        }
        val excluded = candidates.filterNot { it in realPlayers }.map {
            android.content.ComponentName(it.activityInfo.packageName, it.activityInfo.name)
        }.toTypedArray()
        fun start(): Boolean = runCatching {
            player?.pause()
            startActivity(Intent.createChooser(intent, getString(R.string.player_external))
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, excluded))
            true
        }.getOrElse { showToast(getString(R.string.player_external_unavailable)); false }
        if (vod.signerJson == null) return start()
        player?.pause()
        viewLifecycleOwner.lifecycleScope.launch {
            intent.setDataAndType(android.net.Uri.parse(withContext(Dispatchers.IO) { signedUrl(vod) }), "video/*")
            start()
        }
        return true
    }

    private fun searchPlace() = EpisodeLookup.searchPlace(
        episodeList, model.currentEpIndex, args.name, currentEpisodeNumber()
    )

    private fun openWatchParty() {
        val place = searchPlace()
        fun raw(value: String) = value.substringAfter('\u0001', value)
        val provider = contentProvider().removePrefix("sv:")
        val intent = Intent().setClassName(requireContext(), "com.saikou.sozo_tv.presentation.activities.WatchPartyActivity")
            .putExtra("provider", provider)
            .putExtra("contentUrl", raw(args.seriesMainId))
            .putExtra("mediaRef", raw(currentReference()))
            .putExtra("title", args.name)
            .putExtra("thumbnail", args.image)
            .putExtra("episode", place.episode?.takeIf { it > 0 } ?: 1)
            .putExtra("season", place.season ?: 1)
            .putExtra("type", if (model.contentIsSeries == false) "movie" else "series")
        player?.pause()
        startActivity(intent)
    }

    private fun speedLabel(speed: Float): String =
        if (speed == 1.0f) getString(R.string.player_speed_normal) else "${speed}x"

    private fun setPlaybackSpeed(speed: Float) {
        playbackSpeed = speed
        prefs.setPlaybackSpeed(speed)
        player?.setPlaybackSpeed(speed)
    }

    private fun setResizeMode(index: Int) {
        currentResizeIdx = index.coerceIn(0, resizeModes.lastIndex)
        prefs.setResizeModeIndex(currentResizeIdx)
        binding.pvPlayer.resizeMode = resizeModes[currentResizeIdx]
    }

    private val resizeLabels
        get() = listOf(
            getString(R.string.player_resize_fit),
            getString(R.string.player_resize_zoom),
            getString(R.string.player_resize_stretch),
        )

    private val resizeHints
        get() = listOf(
            getString(R.string.player_resize_fit_hint),
            getString(R.string.player_resize_zoom_hint),
            getString(R.string.player_resize_stretch_hint),
        )

    private fun showSettingsMenu() {
        var settings = buildSettings()
        PlayerSettingsPopup().apply {
            rootRows = {
                settings = buildSettings()
                settings.map { SettingRow(it.label, it.value) }
            }
            optionsFor = { i -> settings.getOrNull(i)?.options.orEmpty() }
            onOption = { row, option -> settings.getOrNull(row)?.apply?.invoke(option) }
            onImmediate = { i -> settings.getOrNull(i)?.apply?.invoke(0) }
        }.show(parentFragmentManager, "PlayerSettingsPopup")
    }

    private fun showServerDialog() {
        val options = model.videoOptionsData.value.orEmpty()
        val servers = VideoOptionGroups.servers(options)
        if (servers.size < 2) return
        val current = VideoOptionGroups.serverOf(options, model.currentSelectedVideoOptionIndex)
        val rows = servers.map { name ->
            VideoServersAdapter.ServerRow(
                name = name.ifEmpty { getString(R.string.server_main) },
                qualities = VideoOptionGroups.indicesFor(options, name)
                    .mapNotNull { VideoOptionGroups.resolutionOf(options[it]) }
                    .distinct()
                    .sortedDescending()
                    .joinToString(" · ") { "${it}p" },
            )
        }
        VideoServerDialog(rows, servers.indexOf(current).coerceAtLeast(0)).apply {
            setOnRowPicked { index ->
                val picked = servers[index]
                val now = model.currentSelectedVideoOptionIndex
                pickOption(
                    if (picked == VideoOptionGroups.serverOf(options, now)) now
                    else VideoOptionGroups.switchTo(options, now, picked)
                )
            }
        }.show(parentFragmentManager, "VideoServerDialog")
    }

    private fun showQualityDialog() {
        val options = model.videoOptionsData.value.orEmpty()
        val variants = player?.takeIf { videoAlive() }?.let { NativeQualities.of(it.currentTracks) } ?: emptyList()
        if (variants.isNotEmpty()) {
            showNativeQualityDialog(variants)
            return
        }
        if (options.isEmpty()) return
        val currentServer =
            VideoOptionGroups.serverOf(options, model.currentSelectedVideoOptionIndex)
        val indices = VideoOptionGroups.indicesFor(options, currentServer)
            .ifEmpty { options.indices.toList() }
        val subset = indices.map { options[it] }
        val selected = indices.indexOf(model.currentSelectedVideoOptionIndex).coerceAtLeast(0)

        VideoQualityDialog(subset, selected).apply {
            setYesContinueListener { _, i -> indices.getOrNull(i)?.let(::pickOption) }
        }.show(parentFragmentManager, "VideoQualityDialog")
    }

    private fun showNativeQualityDialog(variants: List<NativeQualities.Variant>) {
        val rows = buildList {
            add(
                VideoServersAdapter.ServerRow(
                    getString(R.string.quality_auto), getString(R.string.quality_auto_hint)
                )
            )
            variants.forEach {
                add(
                    VideoServersAdapter.ServerRow(
                        "${it.height}p", NativeQualities.bitrateLabel(it.bitrate)
                    )
                )
            }
        }
        val selected = selectedNativeQuality?.let { variants.indexOf(it) + 1 }?.coerceAtLeast(0) ?: 0
        VideoServerDialog(
            rows, selected,
            titleRes = R.string.player_quality_title,
            subtitleRes = R.string.player_quality_subtitle,
        ).apply {
            setOnRowPicked { index ->
                carried = carried?.copy(quality = null)
                selectedNativeQuality = if (index == 0) null else variants.getOrNull(index - 1)
                applyNativeQuality()
            }
        }.show(parentFragmentManager, "NativeQualityDialog")
    }

    private fun showAudioDialog() {
        val p = player ?: return
        val options = NativeTracks.audio(p.currentTracks, requireContext().trackWords())
        if (options.isEmpty()) return
        val rows = options.map { VideoServersAdapter.ServerRow(it.label, it.detail) }
        val current = selectedAudio?.let { chosen ->
            options.indexOfFirst { it.label == chosen.label && it.detail == chosen.detail }
        } ?: options.indexOfFirst { isPlaying(it) }
        VideoServerDialog(
            rows, current.coerceAtLeast(0),
            titleRes = R.string.player_audio_title,
            subtitleRes = R.string.player_audio_subtitle,
        ).apply {
            setOnRowPicked { index ->
                carried = carried?.copy(audio = null)
                selectedAudio = options.getOrNull(index)
                rememberAudioChoice(selectedAudio)
                applyTrack(C.TRACK_TYPE_AUDIO, selectedAudio)
            }
        }.show(parentFragmentManager, "AudioTrackDialog")
    }

    private fun isPlaying(option: NativeTracks.Option): Boolean =
        runCatching { option.group.isTrackSelected(option.index) }.getOrDefault(false)

    private fun preferredAudioLanguages(): Array<String> {
        val out = LinkedHashSet<String>()
        prefs.getAudioLanguage()?.takeIf { it.isNotBlank() }?.let { out += it.lowercase() }
        val locale = resources.configuration.locales.takeIf { !it.isEmpty }?.get(0)
        locale?.isO3Language?.takeIf { it.isNotBlank() }?.let { out += it.lowercase() }
        locale?.language?.takeIf { it.isNotBlank() }?.let { out += it.lowercase() }
        out += listOf("jpn", "eng")
        return out.toTypedArray()
    }

    private fun rememberAudioChoice(option: NativeTracks.Option?) {
        val code = option?.language?.takeIf { it.isNotBlank() } ?: return
        prefs.setAudioLanguage(code)
    }

    private fun applyTrack(type: Int, option: NativeTracks.Option?) {
        val selector = trackSelector ?: return
        selector.setParameters(
            selector.buildUponParameters()
                .clearOverridesOfType(type)
                .setTrackTypeDisabled(type, false)
                .apply { option?.let { addOverride(NativeTracks.overrideFor(it)) } }
        )
    }

    private fun applyNativeQuality() {
        val selector = trackSelector ?: return
        val variant = selectedNativeQuality
        val preferredQuality = requireContext().getSharedPreferences("playback_quality", android.content.Context.MODE_PRIVATE)
            .getString("preferred_resolution", "auto")
        val cap = preferredQuality?.toIntOrNull()?.takeIf { it > 0 } ?: Int.MAX_VALUE
        selector.setParameters(
            selector.buildUponParameters()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setMaxVideoSize(Int.MAX_VALUE, cap)
                .setForceLowestBitrate(preferredQuality == "lowest" || preferredQuality == "-1")
                .apply { variant?.let { addOverride(NativeQualities.overrideFor(it)) } }
        )
    }

    private fun setTextRendererEnabled(enabled: Boolean) {
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabled)
            .apply { if (enabled) clearOverridesOfType(C.TRACK_TYPE_TEXT) }
            .build()
    }

    private fun setSubtitlesEnabled(enabled: Boolean) {
        subtitlesEnabled = enabled
        prefs.setSubtitlesEnabled(enabled)
        updateSubtitleIcon(enabled)
    }

    private fun updateSubtitleIcon(enabled: Boolean) {
        val c = _controls ?: return
        c.exoSubtitlee.alpha = if (enabled) 1f else 0.45f
        _binding?.pvPlayer?.subtitleView?.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    private fun adoptSubtitleList(list: List<SubTitle>) {
        extractorSubtitles = list + onlineSubtitles
        if (extractorSubtitles.isEmpty()) return
        if (!subtitlesEnabled) {
            model.currentSubEpIndex = -1
            return
        }
        val current = extractorSubtitles.getOrNull(model.currentSubEpIndex)
        val match =
            SubtitleChoice.indexFor(extractorSubtitles.map { it.label }, extractorSubtitleLabel)
        model.currentSubEpIndex = when {
            // Two files can share a label; the one in use stays in use.
            current != null && current.label == extractorSubtitleLabel -> model.currentSubEpIndex
            match >= 0 -> match
            model.currentSubEpIndex in extractorSubtitles.indices -> model.currentSubEpIndex
            else -> 0
        }
    }

    private fun builtInSubtitles(tracks: Tracks? = player?.currentTracks): List<NativeTracks.Option> =
        tracks?.let { all -> NativeTracks.text(all, requireContext().trackWords()) { !SubtitleSideloader.isSideloaded(it.id) } }.orEmpty()

    private fun currentSubtitleRow(builtIn: List<NativeTracks.Option>): Int {
        val chosen = selectedText?.let { NativeTracks.same(builtIn, it) }
        return SubtitleMenu.current(
            subtitlesEnabled, extractorSubtitles.size, model.currentSubEpIndex,
            if (chosen != null) builtIn.indexOf(chosen) else builtIn.indexOfFirst(::isPlaying),
        )
    }

    private fun applySubtitleChoice(option: NativeTracks.Option?) {
        carried = carried?.copy(text = null)
        selectedText = option
        model.currentSubEpIndex = SubtitleMenu.OFF
        setSubtitlesEnabled(option != null)
        val selector = trackSelector
        if (option == null && selector != null) {
            selector.setParameters(
                selector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            )
        } else {
            applyTrack(C.TRACK_TYPE_TEXT, option)
        }
    }

    private fun onSubtitleButton() {
        val builtIn = builtInSubtitles()
        val rows = SubtitleMenu.rows(extractorSubtitles, builtIn)
        val files = extractorSubtitles.size
        val isSerial = model.contentIsSeries == true || episodeList.size > 1 || model.lastPart > 1
        val place = searchPlace().takeIf { isSerial }
        val dialog = SubtitleChooserDialog.newInstance(
            rows,
            current = currentSubtitleRow(builtIn),
            turnsOn = SubtitleChoice.indexFor(rows.map { it.label }, extractorSubtitleLabel)
                .coerceAtLeast(0),
            offsetMs = subtitleOffsetMs.toInt(),
            searchTitle = args.name,
            isSerial = isSerial,
            season = place?.season,
            episode = place?.episode?.takeIf { it > 0 },
            year = model.contentYear,
        )
        dialog.setOnOnlinePicked { picked ->
            onlineSubtitles = onlineSubtitles + picked
            extractorSubtitles = extractorSubtitles + picked
            useSubtitleFile(extractorSubtitles.lastIndex)
        }
        dialog.setOnRowPicked { row ->
            when {
                row == SubtitleMenu.OFF -> applySubtitleChoice(null)
                row >= files -> builtIn.getOrNull(row - files)
                    ?.let { NativeTracks.same(builtInSubtitles(), it) }
                    ?.let(::applySubtitleChoice)

                row != model.currentSubEpIndex || !subtitlesEnabled || selectedText != null ->
                    useSubtitleFile(row)
            }
        }
        dialog.setOnSubtitleOffsetChanged { offsetMs ->
            if (subtitleOffsetMs == offsetMs.toLong()) return@setOnSubtitleOffsetChanged
            subtitleOffsetMs = offsetMs.toLong()
            subtitleOffsetJob?.cancel()
            // A track inside the video is shifted while it is drawn; only a file has to be rewritten.
            if (!subtitlesEnabled || selectedText != null || !subtitleFileAttached) {
                return@setOnSubtitleOffsetChanged
            }
            subtitleOffsetJob = viewLifecycleOwner.lifecycleScope.launch {
                delay(SUBTITLE_OFFSET_DEBOUNCE_MS)
                reloadWithSubtitle()
            }
        }
        dialog.setOnSubtitleStyleChangedListener { applySubtitleStyle() }
        dialog.show(parentFragmentManager, "subtitle_chooser")
    }

    private fun useSubtitleFile(index: Int) {
        val label = extractorSubtitles.getOrNull(index)?.label ?: return
        carried = carried?.copy(text = null)
        selectedText = null
        model.currentSubEpIndex = index
        setSubtitlesEnabled(true)
        extractorSubtitleLabel = label
        prefs.setSubtitleLabel(label)
        reloadWithSubtitle()
    }

    private fun reloadWithSubtitle() {
        val vod = currentVod ?: return
        val p = player ?: return
        val resume = resumePosition()
        val autoPlay = p.playWhenReady || (loadJob?.isActive == true && playWhenLoaded)
        p.pause()
        // Merging a file in renames the video's own tracks, so its overrides would point nowhere.
        carryTracks(keepQuality = true)
        loadSource(vod, resume, autoPlay)
    }

    private fun reportSubtitleFailure() {
        val label = subtitleFailure ?: return
        subtitleFailure = null
        if (_binding == null || !isAdded) return
        showToast(getString(R.string.subtitle_load_failed, label))
    }

    private fun buildPlaybackSource(videoUrl: String, mimeType: String?): MediaSource {
        subtitleFileAttached = false
        val chosen =
            if (subtitlesEnabled) extractorSubtitles.getOrNull(model.currentSubEpIndex) else null
        val subtitle = when (val outcome = sideloader.prepare(chosen, subtitleOffsetMs)) {
            is SubtitleSideloader.Outcome.Attached -> outcome.config.also { subtitleFileAttached = true }
            is SubtitleSideloader.Outcome.Failed -> {
                subtitleFailure = outcome.label
                null
            }

            SubtitleSideloader.Outcome.None -> null
        } ?: return createMediaSource(videoUrl, mimeType)

        val mime = resolveMime(videoUrl, mimeType)
        val item = MediaItem.Builder()
            .setUri(videoUrl)
            .setTag(args.name)
            .apply { mime?.let { setMimeType(it) } }
            .setSubtitleConfigurations(listOf(subtitle))
            .apply { com.saikou.sozo_tv.engine.player.StreamDrm.configure(this, currentVod?.drm) }
            .build()
        return com.saikou.sozo_tv.engine.player.StreamDrm.configure(
            DefaultMediaSourceFactory(http.dataSourceFactory), currentVod?.drm).createMediaSource(item)
    }

    private fun createMediaSource(url: String, mimeType: String?,
        factory: androidx.media3.datasource.DataSource.Factory = http.dataSourceFactory,
        drm: String? = currentVod?.drm): MediaSource {
        val mime = resolveMime(url, mimeType) ?: MimeTypes.APPLICATION_MP4
        val item = com.saikou.sozo_tv.engine.player.StreamDrm.configure(
            MediaItem.Builder().setUri(url).setMimeType(mime).setTag(args.name), drm).build()
        if (drm != null) return com.saikou.sozo_tv.engine.player.StreamDrm.configure(
            DefaultMediaSourceFactory(factory), drm).createMediaSource(item)
        return when (mime) {
            MimeTypes.APPLICATION_M3U8 ->
                HlsMediaSource.Factory(factory).createMediaSource(item)
            // A .mpd handed to the progressive loader never opens; the default factory has the
            // DASH module and picks it by MIME type.
            MimeTypes.APPLICATION_MPD ->
                DefaultMediaSourceFactory(factory).createMediaSource(item)
            else -> ProgressiveMediaSource.Factory(factory)
                .setContinueLoadingCheckIntervalBytes(1024 * 1024).createMediaSource(item)
        }
    }

    /**
     * Dual-audio releases from CloudStream carry their dub as a separate rendition rather than in
     * the manifest. Merged in here, the extra audio shows up in the existing audio-track picker.
     * Requests share the stream's headers — the renditions come from the same host.
     */
    private fun withSeparateAudio(video: MediaSource, vod: VodMovieResponse): MediaSource {
        if (vod.audioTracks.isEmpty()) return video
        val audio = vod.audioTracks.mapNotNull { track ->
            runCatching { createMediaSource(track.url, null, http.dataSourceFactoryFor(vod.header + track.headers), drm = null) }.getOrNull()
        }
        if (audio.isEmpty()) return video
        return MergingMediaSource(true, video, *audio.toTypedArray())
    }

    private fun resolveMime(url: String, declared: String?): String? {
        val u = url.substringBefore('?').lowercase()
        return when {
            u.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
            u.contains(".mpd") -> MimeTypes.APPLICATION_MPD
            u.contains(".mp4") -> MimeTypes.VIDEO_MP4
            u.contains(".mkv") || u.contains(".webm") -> MimeTypes.VIDEO_WEBM
            declared == MimeTypes.APPLICATION_M3U8 || declared == MimeTypes.APPLICATION_MPD -> declared
            u.contains("/m3u8/") || u.contains("/hls/") -> MimeTypes.APPLICATION_M3U8
            else -> declared
        }
    }

    /** Blocking: a signed source asks its host for a fresh token. */
    private fun signedUrl(vod: VodMovieResponse): String =
        com.saikou.sozo_tv.engine.player.UrlSigner.signedOrSelf(vod.signerJson, vod.urlobj, vod.header)

    private fun effectiveStreamUrl(vod: VodMovieResponse, url: String): String {
        if (!vod.useLocalProxy && vod.dropSegments == null) return url
        return runCatching {
            hlsProxy.register(
                upstreamUrl = url,
                headers = vod.header,
                localProxy = vod.localProxyJson?.let { JSONObject(it) } ?: JSONObject(),
                requestTransform = vod.requestTransformJson?.let { JSONObject(it) } ?: JSONObject(),
                dropSegments = vod.dropSegments,
            )
        }.getOrDefault(url)
    }

    private fun applySubtitleStyle() {
        val subtitleView = _binding?.pvPlayer?.subtitleView ?: return
        if (!prefs.isSubtitleCustom()) {
            subtitleView.setStyle(
                CaptionStyleCompat(
                    Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null
                )
            )
            subtitleView.setUserDefaultTextSize()
            return
        }
        val s = prefs.getSubtitleStyle()
        subtitleView.setStyle(
            CaptionStyleCompat(
                s.color,
                if (s.background) Color.argb(180, 0, 0, 0) else Color.TRANSPARENT,
                Color.TRANSPARENT,
                if (s.outline) CaptionStyleCompat.EDGE_TYPE_OUTLINE
                else CaptionStyleCompat.EDGE_TYPE_NONE,
                Color.BLACK,
                when (s.font) {
                    PreferenceManager.Font.DEFAULT -> null
                    PreferenceManager.Font.POPPINS ->
                        ResourcesCompat.getFont(requireContext(), R.font.poppins)

                    PreferenceManager.Font.DAYS ->
                        ResourcesCompat.getFont(requireContext(), R.font.days)

                    PreferenceManager.Font.MONO -> Typeface.MONOSPACE
                }
            )
        )
        subtitleView.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, s.sizeSp.toFloat())
    }

    private fun setupOrUpdatePreviewThumbnails(vttUrl: String?, headers: Map<String, String>) {
        val url = vttUrl?.trim().orEmpty()
        val previewImage = controls.exoThumbnail
        val timeBar = timeBar() ?: return

        if (url.isEmpty()) {
            previewImage.visibility = View.GONE
            currentVttUrl = ""
            thumbnailsAvailable = false
            thumbLoadJob?.cancel()
            thumbFetchJob?.cancel()
            thumbLoader?.clear()
            thumbLoader = null
            return
        }

        if (!thumbListenerAttached) {
            thumbListenerAttached = true
            timeBar.addListener(object : TimeBar.OnScrubListener {
                override fun onScrubStart(timeBar: TimeBar, position: Long) {
                    if (timeBar is TrailerPlayerScreen.ExtendedTimeBar) {
                        previewImage.visibility = View.VISIBLE
                        requestThumb(previewImage, timeBar, position)
                    }
                }

                override fun onScrubMove(timeBar: TimeBar, position: Long) {
                    if (timeBar is TrailerPlayerScreen.ExtendedTimeBar) {
                        previewImage.visibility = View.VISIBLE
                        requestThumb(previewImage, timeBar, position)
                    }
                }

                override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                    previewImage.visibility = View.GONE
                    thumbFetchJob?.cancel()
                    thumbFetchJob = null
                }
            })
        }

        if (currentVttUrl != url || thumbLoader == null) {
            currentVttUrl = url
            val client = http.client
            thumbLoader?.clear()
            thumbLoader = VttSpriteThumbnailLoader(client, headers)
            thumbLoadJob?.cancel()
            thumbLoadJob = viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    if (url.endsWith(".jpg") || url.endsWith(".png")) {
                        val request = Request.Builder().url(url)
                            .apply { headers.forEach { (k, v) -> header(k, v) } }
                            .build()
                        val body =
                            client.newCall(request).execute().use { it.body?.string().orEmpty() }
                        if (body.trimStart().startsWith("WEBVTT")) {
                            thumbLoader?.loadVttFromContent(
                                body, url.substringBeforeLast("/") + "/"
                            )
                        }
                        Unit
                    } else {
                        thumbLoader?.loadVtt(url)
                    }
                    thumbnailsAvailable = thumbLoader?.isLoaded() == true
                }.onFailure { Log.e("VTT_THUMB", "loadVtt failed: ${it.message}", it) }
            }
        }
    }

    private fun requestThumb(
        imageView: ImageView, timeBar: TrailerPlayerScreen.ExtendedTimeBar, position: Long
    ) {
        thumbFetchJob?.cancel()
        thumbFetchJob = viewLifecycleOwner.lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching { thumbLoader?.getThumbnail(position) }.getOrNull()
            }
            if (_binding == null) return@launch
            if (bmp != null) imageView.setImageBitmap(bmp) else imageView.setImageDrawable(null)
            positionThumb(imageView, timeBar, position)
        }
    }

    private fun positionThumb(
        imageView: ImageView, timeBar: TrailerPlayerScreen.ExtendedTimeBar, position: Long
    ) {
        val total = player?.duration?.takeIf { it > 0 } ?: return
        val w = timeBar.width
        if (w <= 0) return
        val scrubberX = (position.toFloat() / total) * w
        val thumbX = scrubberX - (imageView.width / 2f)
        imageView.translationX =
            thumbX.coerceIn(0f, (w - imageView.width).toFloat().coerceAtLeast(0f))
        val paddingPx = 8f * resources.displayMetrics.density
        val targetY = timeBar.y - imageView.height - paddingPx
        ObjectAnimator.ofFloat(imageView, "translationY", imageView.translationY, targetY).apply {
            duration = 120L
            interpolator = DecelerateInterpolator()
            start()
        }
    }

    private fun persistProgress() {
        if (switchingEpisode) return
        val entity = historyEntity() ?: return
        model.persistHistory(entity)
        model.getWatchedHistoryEntity = entity
        savePace.saved(entity.lastPosition, SystemClock.elapsedRealtime())
    }

    private fun historyEntity(): WatchHistoryEntity? {
        val p = player ?: return null
        // Between two links the player is empty, but the viewer has not moved.
        val position = p.currentPosition.takeIf { it > 0 }
            ?: mark.positionMs.takeIf { it > 0 && mark.durationMs > 0 } ?: return null
        val session = currentReference()
        val existing = model.getWatchedHistoryEntity?.takeIf { it.session == session }
        val duration = p.duration.takeIf { it > 0 } ?: mark.durationMs.takeIf { it > 0 }
            ?: existing?.totalDuration ?: 0L
        val vod = currentVod
        val provider = contentProvider()
        val providerName = if (provider == extensionEngine.getActiveProvider()) {
            extensionEngine.getActiveProviderName().orEmpty()
        } else {
            provider.substringAfter(':', provider)
        }
        val ep = episodeList.getOrNull(model.currentEpIndex)
        if (existing != null) {
            return existing.copy(
                totalDuration = duration,
                imdbID = args.seriesMainId,
                isEpisode = true,
                isSeries = model.contentIsSeries ?: existing.isSeries,
                isAnime = model.contentIsAnime ?: existing.isAnime,
                epIndex = model.currentEpIndex.takeIf { it >= 0 } ?: existing.epIndex,
                lastPosition = position,
                videoUrl = vod?.urlobj ?: existing.videoUrl,
                currentQualityIndex = model.currentSelectedVideoOptionIndex,
                watchedAt = System.currentTimeMillis(),
                providerId = existing.providerId.ifBlank { provider },
                currentSourceName = existing.currentSourceName.ifBlank { providerName },
                episodeNumber = ep?.historyNumber ?: existing.episodeNumber,
                episodeLabel = ep?.title ?: existing.episodeLabel,
            )
        }
        if (ep == null) return null
        return WatchHistoryEntity(
            session = session,
            title = getString(
                R.string.history_episode_title,
                EpisodeLookup.savedLabel(episodeList, model.currentEpIndex) ?: args.name,
                currentEpisodeNumber(),
            ),
            mediaName = args.name,
            image = ep.snapshot ?: args.image,
            categoryProperty = "",
            categoryid = args.seriesMainId,
            country = "",
            description = "",
            language = "",
            rating = 0.0,
            page = model.currentPart,
            release_year = "",
            videoUrl = vod?.urlobj.orEmpty(),
            totalDuration = duration,
            lastPosition = position,
            imdbID = args.seriesMainId,
            epIndex = model.currentEpIndex,
            isEpisode = true,
            isSeries = model.contentIsSeries ?: true,
            isAnime = model.contentIsAnime ?: false,
            currentQualityIndex = model.currentSelectedVideoOptionIndex,
            source = prefs.getString(LocalData.SOURCE),
            providerId = provider,
            currentSourceName = providerName,
            episodeNumber = ep.historyNumber,
            episodeLabel = ep.title,
        )
    }

    private fun toggleSidebarRight(show: Boolean) {
        val sidebar = binding.sidebarRight
        val epListContainer = controls.epListContainer
        sidebar.post {
            if (_binding == null) return@post
            val sidebarWidth = sidebar.width.toFloat()
            if (show) {
                binding.pvPlayer.hideController()
                sidebar.apply {
                    isVisible = true
                    translationX = sidebarWidth
                    animate().translationX(0f).setDuration(120)
                        .setInterpolator(AccelerateDecelerateInterpolator()).start()
                }
                binding.btnHideMenuRight.apply {
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isEnabled = true
                }
                binding.episodeRv.post {
                    if (_binding == null) return@post
                    binding.episodeRv.setSelectedPosition(model.currentEpIndex.coerceAtLeast(0))
                    binding.episodeRv.requestFocus()
                }
                epListContainer.apply {
                    isFocusable = false
                    gone()
                }
            } else {
                sidebar.animate().translationX(sidebarWidth).setDuration(120)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .withEndAction { sidebar.isVisible = false }.start()
                epListContainer.apply {
                    isFocusable = true
                    visible()
                }
                binding.btnHideMenuRight.apply {
                    isFocusable = false
                    isFocusableInTouchMode = false
                    isEnabled = false
                }
                binding.episodeRv.clearFocus()
                restoreControlFocus()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        stopProgressTracking()
        player?.let {
            it.pause()
            persistProgress()
        }
        // Home and standby end here too, and nothing says the viewer comes back to this screen.
        model.syncHistory()
    }

    override fun onResume() {
        super.onResume()
        pendingResume?.let { offerResume(it) }
        if (player?.isPlaying == true) startProgressTracking()
    }

    override fun onDestroyView() {
        parentFragmentManager.unregisterFragmentLifecycleCallbacks(dialogWatcher)
        lastFocusedControl = null
        stopProgressTracking()
        loadJob?.cancel()
        loadingJob?.cancel()
        toastJob?.cancel()
        bufferingRunnable?.let { tickHandler.removeCallbacks(it) }
        subtitleOffsetJob?.cancel()
        thumbLoadJob?.cancel()
        thumbFetchJob?.cancel()
        thumbLoader?.clear()
        thumbLoader = null
        skipIntroView?.detach()
        skipIntroView = null
        player?.let {
            it.removeListener(playerListener)
            it.release()
        }
        player = null
        if (hlsProxyLazy.isInitialized()) hlsProxy.stop()
        mediaSession?.release()
        mediaSession = null
        sideloader.clear()
        _controls = null
        _binding = null
        super.onDestroyView()
        requireActivity().window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private companion object {
        const val TRACKER_WATCHED_FRACTION = 0.85
        const val SUBTITLE_OFFSET_DEBOUNCE_MS = 700L
        const val LOADING_SLOW_MS = 8_000L
        const val LOADING_STUCK_MS = 20_000L
        const val TOAST_MS = 3_000L
        const val BUFFERING_DELAY_MS = 400L
        const val CONTROLS_TIMEOUT_MS = 5_000
        const val SUBTITLE_PADDING_DEFAULT = 0.08f
        const val SUBTITLE_PADDING_CONTROLS = 0.36f
        val SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    }
}
