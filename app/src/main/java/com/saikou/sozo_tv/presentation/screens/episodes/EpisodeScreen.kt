package com.saikou.sozo_tv.presentation.screens.episodes

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.navigation.navOptions
import androidx.recyclerview.widget.RecyclerView
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.adapters.EpisodeTabAdapter
import com.saikou.sozo_tv.adapters.SeriesPageAdapter
import com.saikou.sozo_tv.data.extensions.ExtensionEngine
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import com.saikou.sozo_tv.databinding.EpisodeScreenBinding
import com.saikou.sozo_tv.domain.detail.Unplayable
import com.saikou.sozo_tv.domain.player.EpisodeSpot
import com.saikou.sozo_tv.domain.player.HistoryShelf
import com.saikou.sozo_tv.parser.models.Data
import com.saikou.sozo_tv.parser.models.EpisodeData
import com.saikou.sozo_tv.parser.models.Part
import com.saikou.sozo_tv.parser.sources.ExtensionParser
import com.saikou.sozo_tv.parser.models.ShowResponse
import com.saikou.sozo_tv.presentation.activities.ProfileActivity
import com.saikou.sozo_tv.presentation.screens.detail.words
import com.saikou.sozo_tv.presentation.viewmodel.EpisodeViewModel
import com.saikou.sozo_tv.utils.autoFitColumns
import com.saikou.sozo_tv.utils.LocalData
import com.saikou.sozo_tv.parser.sources.AnimeSources
import com.saikou.sozo_tv.utils.LocalData.SOURCE
import com.saikou.sozo_tv.utils.Resource
import com.saikou.sozo_tv.utils.humanError
import com.saikou.sozo_tv.utils.gone
import com.saikou.sozo_tv.utils.visible
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

class EpisodeScreen : Fragment() {
    private var _binding: EpisodeScreenBinding? = null
    private val binding get() = _binding!!
    private val viewModel: EpisodeViewModel by viewModel()
    private val engine: ExtensionEngine by inject()
    private val args: EpisodeScreenArgs by navArgs()
    private val adapter = SeriesPageAdapter()
    private val categoriesAdapter = EpisodeTabAdapter()
    private var parts: List<Part> = emptyList()
    private val voicesAdapter = EpisodeTabAdapter()
    private var voices: List<Pair<String, Int>> = emptyList()
    private var currentMedia: ShowResponse? = null
    private var mediaObserved = false

    /** The episode opened from here last. Outlives the view, which the player takes the place of. */
    private var opened: EpisodeSpot? = null
    private var openedAt = 0L

    /** Where the viewer is to be put once the rows are in, and whether that has happened. */
    private var landing: EpisodeSpot? = null
    private var landingKnown = false
    private var landedAt = RecyclerView.NO_POSITION

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = EpisodeScreenBinding.inflate(inflater, container, false)
        mediaObserved = false
        landing = null
        landingKnown = false
        landedAt = RecyclerView.NO_POSITION
        return binding.root
    }

    override fun onDestroyView() {
        binding.topContainer.adapter = null
        binding.tabRv.adapter = null
        binding.voiceRv.adapter = null
        _binding = null
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.backBtn.setOnClickListener {
            findNavController().popBackStack()
        }
        binding.seasonalBackground.setTheme(PreferenceManager().getSeasonalTheme())
        addAnimFocus()
        var currentSource = PreferenceManager().getString(SOURCE)
        // Installs that auto-activated a source before the engine wrote the sentinel have an
        // active provider and a blank key. Heal it instead of claiming there is no source.
        if (currentSource == "" && engine.hasActiveProvider()) {
            PreferenceManager().putString(SOURCE, AnimeSources.EXTENSION)
            currentSource = AnimeSources.EXTENSION
        }
        if (currentSource == "") {
            binding.topContainer.gone()
            binding.loadingLayout.gone()
            binding.textView6.gone()
            binding.textView7.gone()
            binding.placeHolder.root.visible()
            binding.placeHolder.placeHolderImg.setImageResource(R.drawable.ic_source)
            binding.placeHolder.placeholderTxt.text =
                getString(R.string.empty_no_source)
            binding.placeHolder.placeHolderBtn.visible()
            binding.placeHolder.placeHolderBtn.setOnClickListener {
                val intent = Intent(requireActivity(), ProfileActivity::class.java)
                intent.putExtra(ProfileActivity.EXTRA_OPEN_SETTINGS, true)
                requireActivity().startActivity(intent)
            }
            binding.placeHolder.placeHolderBtn.requestFocus()
        } else {
            showSourceName(currentSource)
            bindLists()
            observeMedia()
        }
    }

    /** The title's own source, which need not be the one that is active now. */
    private fun showSourceName(fallback: String) {
        val provider = viewModel.providerOf(args.mediaId) ?: engine.getActiveProvider()
        binding.textView6.text = null
        viewLifecycleOwner.lifecycleScope.launch {
            val name = provider?.let { engine.providerName(it) } ?: fallback
            binding.textView6.text = getString(R.string.episodes_source, name)
                .highlightPart(name, ContextCompat.getColor(requireContext(), R.color.orange))
        }
    }

    private fun bindLists() {
        adapter.setOnItemClickedListener { episode, index -> openEpisode(episode, index) }
        categoriesAdapter.setFocusedItemListener { _, index ->
            opened = null
            showPart(index, landOn = null)
        }
        // Five columns was fixed, so on a 1080p panel the row ended well short
        // of the right edge. The count follows the width now, the same way the
        // AniList grid already does.
        binding.topContainer.autoFitColumns(itemWidthDp = 210, min = 3, max = 7)
        binding.topContainer.adapter = adapter
        binding.tabRv.adapter = categoriesAdapter
        voicesAdapter.setFocusedItemListener { _, index -> changeVoice(index) }
        binding.voiceRv.adapter = voicesAdapter
        // "Wrong Title?" search removed — the exact selected media is loaded directly.
        binding.wrongTitleContainer.gone()
    }

    private fun observeMedia() {
        // Back from the player the title is already here, and so are its episodes.
        if (viewModel.dataFound.value == null) viewModel.loadMedia(args.mediaId, args.episodeTitle)
        viewModel.dataFound.observe(viewLifecycleOwner) { dataFound ->
            when (dataFound) {
                is Resource.Error -> {
                    binding.loadingLayout.gone()
                    val message = if (dataFound.throwable is NoSuchElementException) {
                        getString(R.string.empty_not_found)
                    } else requireContext().humanError(dataFound.throwable)
                    showEpisodeError(message) {
                        viewModel.loadMedia(args.mediaId, args.episodeTitle)
                    }
                }

                Resource.Loading -> {
                    binding.placeHolder.root.gone()
                    binding.topContainer.gone()
                    binding.tabRv.gone()
                    binding.voiceRv.gone()
                    binding.loadingLayout.visible()
                    binding.loadingText.text = getString(R.string.media_is_loading)
                }

                is Resource.Success -> {
                    val name = dataFound.data.name
                    binding.textView7.text = name.highlightPart(
                        name, ContextCompat.getColor(requireContext(), R.color.red80)
                    )
                    binding.textView7.visible()
                    binding.textView7.startAnimation(
                        AnimationUtils.loadAnimation(requireContext(), R.anim.fade_in)
                    )
                    currentMedia = dataFound.data
                    binding.placeHolder.root.gone()
                    observeEpisodes(dataFound.data)
                }

                else -> {}
            }
        }
    }

    /** With [leave] this page goes away, so Back in the player leads to the title. */
    private fun openEpisode(episode: Data, index: Int, leave: Boolean = false) {
        val media = currentMedia ?: return
        opened = EpisodeSpot(viewModel.part, episode.session, index)
        openedAt = System.currentTimeMillis()
        findNavController().navigate(
            EpisodeScreenDirections.actionEpisodeScreenToSeriesPlayerScreen(
                id = episode.session ?: "",
                idMal = args.malId,
                name = media.name,
                currentEpisode = (episode.episode ?: 0).toString(),
                image = episode.snapshot ?: LocalData.anime404,
                seriesMainId = media.link,
                currentPage = viewModel.part + 1,
                currentIndex = index
            ),
            if (leave) navOptions { popUpTo(R.id.episodeScreen) { inclusive = true } } else null
        )
    }

    /** Shows the block of episodes at [part] and leaves the viewer on [landOn], or at its start. */
    private fun showPart(part: Int, landOn: EpisodeSpot?) {
        val media = currentMedia ?: return
        landing = landOn
        landedAt = RecyclerView.NO_POSITION
        viewModel.loadPart(part, media)
    }

    private fun observeEpisodes(media: ShowResponse) {
        if (mediaObserved) return
        mediaObserved = true
        viewModel.episodeData.observe(viewLifecycleOwner) { result ->
            when (result) {
                is Resource.Error -> {
                    binding.loadingLayout.gone()
                    showEpisodeError(requireContext().humanError(result.throwable), ::retryPart)
                }

                Resource.Loading -> {
                    binding.placeHolder.root.gone()
                    binding.loadingText.text = getString(R.string.episodes_are_loading)
                    // The grid stays while the viewer is on the tabs above it. Anywhere else it
                    // would be one part swapped for another under them.
                    if (!onTabs() || !binding.topContainer.isVisible) {
                        binding.loadingLayout.visible()
                        binding.topContainer.gone()
                    }
                }

                is Resource.Success -> {
                    binding.loadingLayout.gone()
                    val episodes = result.data.data.orEmpty()
                    if (viewModel.isLoneFilm(media, result.data)) {
                        openEpisode(episodes.single(), 0, leave = true)
                        return@observe
                    }
                    bindVoices(result.data)
                    val lastPage = result.data.last_page ?: 1
                    if (lastPage <= 1) binding.tabRv.gone()
                    else bindPartTabs(lastPage, result.data.total)
                    if (episodes.isEmpty()) {
                        val why = Unplayable.from(result.data.playable, result.data.playableReason)
                        val words = why?.words(result.data.playableReason) ?: R.string.episodes_none
                        showEpisodeError(getString(words), ::retryPart)
                        return@observe
                    }
                    binding.placeHolder.root.gone()
                    binding.topContainer.visible()
                    adapter.submitList(episodes, ::land)
                }

                else -> {}
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.history().collect { rows -> followHistory(rows, media.link) }
            }
        }
    }

    private fun onTabs() = binding.tabRv.hasFocus() || binding.voiceRv.hasFocus()

    private fun bindVoices(data: EpisodeData) {
        binding.voiceRv.isVisible = data.voices.size > 1
        if (voices != data.voices) {
            voices = data.voices
            voicesAdapter.submitList(voices.mapTo(ArrayList()) { (key, count) ->
                Part("${getString(voiceWord(key))} · $count", 0)
            })
        }
        val current = voices.indexOfFirst { it.first == data.voice }
        voicesAdapter.setSelectedPosition(current)
        if (current >= 0 && !binding.voiceRv.hasFocus()) binding.voiceRv.setSelectedPosition(current)
    }

    /** The other list, from about the same episode on. */
    private fun changeVoice(index: Int) {
        val link = currentMedia?.link ?: return
        val (provider, url) = ExtensionParser.decodeLink(link) ?: return
        engine.voices.choose(provider, url, voices.getOrNull(index)?.first ?: return)
        opened = null
        val part = viewModel.part.coerceAtLeast(0)
        showPart(part, EpisodeSpot(part, null, binding.topContainer.selectedPosition))
    }

    private fun retryPart() = showPart(viewModel.part.coerceAtLeast(0), landing)

    /**
     * The history says which episode the viewer belongs on, and how far each one was watched.
     * The player saves its last position while this screen is already back, so it is followed
     * rather than read once — but only for as long as the viewer has not moved.
     */
    private fun followHistory(rows: List<WatchHistoryEntity>, link: String) {
        adapter.setProgress(rows.associate { it.session to (it.lastPosition to it.totalDuration) })
        val spot = EpisodeSpot.of(HistoryShelf.lastWatched(rows, link), opened, openedAt)
        val first = !landingKnown
        landingKnown = true
        val moved = landedAt != RecyclerView.NO_POSITION && binding.topContainer.selectedPosition != landedAt
        when {
            !first && (spot == landing || opened == null || moved || onTabs()) -> return
            viewModel.part < 0 || (spot != null && spot.part != viewModel.part) ->
                showPart(spot?.part ?: 0, spot)
            else -> {
                landing = spot
                landedAt = RecyclerView.NO_POSITION
                land()
            }
        }
    }

    /** Puts the viewer on the episode they belong on, once both it and the rows are known. */
    private fun land() {
        val b = _binding ?: return
        val episodes = adapter.episodes
        if (!landingKnown || landedAt != RecyclerView.NO_POSITION || episodes.isEmpty() ||
            viewModel.episodeData.value !is Resource.Success
        ) return
        val index = landing?.indexIn(episodes) ?: 0
        landedAt = index
        b.topContainer.setSelectedPosition(index)
        if (onTabs()) return
        b.topContainer.post { _binding?.topContainer?.requestFocus() }
    }

    /**
     * One chip per block of episodes, labelled by the range it holds.
     *
     * "1-100" says where it lands; "Part 2" only says it is the second of
     * something. On a series with a thousand episodes that is the difference
     * between finding episode 640 and hunting for it.
     */
    private fun bindPartTabs(lastPage: Int, total: Int) {
        val size = ExtensionParser.EPISODE_PAGE_SIZE
        val partList = ArrayList<Part>()
        for (i in 1..lastPage) {
            val first = (i - 1) * size + 1
            val last = if (total > 0) minOf(i * size, total) else i * size
            partList.add(Part("$first-$last", i))
        }
        binding.tabRv.visible()
        if (parts != partList) {
            parts = partList
            categoriesAdapter.submitList(partList)
        }
        categoriesAdapter.setSelectedPosition(viewModel.part)
        if (!binding.tabRv.hasFocus()) {
            binding.tabRv.setSelectedPosition(viewModel.part)
        }
    }

    private fun addAnimFocus() {
        binding.backBtn.setOnFocusChangeListener { _, hasFocus ->
            val animation = when {
                hasFocus -> AnimationUtils.loadAnimation(
                    binding.root.context, R.anim.zoom_in
                )

                else -> AnimationUtils.loadAnimation(
                    binding.root.context, R.anim.zoom_out
                )
            }
            binding.backBtn.startAnimation(animation)
            animation.fillAfter = true
        }
    }

    private fun String.highlightPart(
        highlight: String, color: Int, isBold: Boolean = true
    ): SpannableString {
        val spannable = SpannableString(this)
        val start = this.indexOf(highlight)
        if (start >= 0) {
            spannable.setSpan(
                ForegroundColorSpan(color),
                start,
                start + highlight.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            if (isBold) {
                spannable.setSpan(
                    StyleSpan(Typeface.BOLD),
                    start,
                    start + highlight.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        return spannable
    }


    /**
     * A dead end is not an error state. Both failures painted the same
     * "something went wrong" with no way forward, on a screen whose only exit
     * was Back — and the placeholder button still carried whatever listener the
     * no-source path last attached to it.
     */
    private fun showEpisodeError(message: String, retry: () -> Unit) {
        val b = _binding ?: return
        b.topContainer.gone()
        b.placeHolder.root.visible()
        b.placeHolder.placeHolderImg.setImageResource(R.drawable.ic_network_error)
        b.placeHolder.placeholderTxt.text = message
        b.placeHolder.placeHolderBtn.visible()
        b.placeHolder.customButton.text = getString(R.string.retry)
        b.placeHolder.placeHolderBtn.setOnClickListener {
            b.placeHolder.root.gone()
            retry()
        }
        b.placeHolder.placeHolderBtn.requestFocus()
    }

}

@StringRes
internal fun voiceWord(key: String): Int = when (key) {
    "sub" -> R.string.voice_subtitled
    "dub" -> R.string.voice_dubbed
    else -> R.string.voice_other
}
