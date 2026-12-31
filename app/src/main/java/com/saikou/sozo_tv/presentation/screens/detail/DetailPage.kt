package com.saikou.sozo_tv.presentation.screens.detail

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.extensions.ExtensionEngine
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import com.saikou.sozo_tv.databinding.DetailPageBinding
import com.saikou.sozo_tv.domain.detail.DetailWait
import com.saikou.sozo_tv.domain.model.Cast
import com.saikou.sozo_tv.domain.model.DetailCategory
import com.saikou.sozo_tv.presentation.activities.MainActivity
import com.saikou.sozo_tv.presentation.activities.PlayerActivity
import com.saikou.sozo_tv.presentation.activities.ProfileActivity
import com.saikou.sozo_tv.presentation.screens.profile.NfcDisabledDialog
import com.saikou.sozo_tv.presentation.viewmodel.DetailViewModel
import com.saikou.sozo_tv.utils.LocalData
import com.saikou.sozo_tv.utils.LocalData.isBookmarkClicked
import com.saikou.sozo_tv.utils.finishDeferred
import com.saikou.sozo_tv.utils.gone
import com.saikou.sozo_tv.utils.humanError
import com.saikou.sozo_tv.utils.loadImage
import com.saikou.sozo_tv.utils.visible
import org.koin.androidx.viewmodel.ext.android.activityViewModel


class DetailPage : Fragment(), MovieDetailsAdapter.DetailsInterface {
    private var _binding: DetailPageBinding? = null
    private val binding get() = _binding!!
    private val detailModel: DetailViewModel by activityViewModel()
    private val waitHandler = Handler(Looper.getMainLooper())
    private val waitRunnable = Runnable { showWait() }
    private val detailsAdapter = MovieDetailsAdapter(detailsButtonListener = this)

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        // Process-global and only ever appended to, so a title whose own cast call had not
        // landed yet — or failed — rendered the previous title's cast and recommendations.
        LocalData.castList.clear()
        LocalData.recommendedMovies.clear()
        LocalData.recommendedMoviesCast.clear()
        _binding = DetailPageBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val seasonalTheme = PreferenceManager().getSeasonalTheme()
        binding.seasonalBackground.setTheme(seasonalTheme)
        detailsAdapter.resetInitialFocus()
        initializeAdapter()
        showDetailLoading()
        val retry = View.OnClickListener {
            detailModel.retry()
            showDetailLoading()
        }
        binding.btnRetry.setOnClickListener(retry)
        binding.btnSlowRetry.setOnClickListener(retry)
        binding.btnSlowCancel.setOnClickListener { leave() }

        detailModel.relationsData.observe(viewLifecycleOwner) {
            detailsAdapter.submitRecommendedMovies(it)
        }
        detailModel.castResponseData.observe(viewLifecycleOwner) {
            detailsAdapter.submitCast(it)
        }
        detailModel.trailerData.observe(viewLifecycleOwner) {
            detailsAdapter.header = detailsAdapter.header.copy(trailerId = it)
        }
        detailModel.standing.observe(viewLifecycleOwner) {
            detailsAdapter.header = detailsAdapter.header.copy(saved = it.saved, status = it.status)
        }
        detailModel.detailData.observe(viewLifecycleOwner) { details ->
            hideDetailLoading()
            detailModel.checkBookmark(details.content.id)
            if (TrailerOpener.app(requireContext()) != null) detailModel.loadTrailer(details.content)
            binding.replaceImage.loadImage(details.content.bannerImage)
            val currentList = arrayListOf<DetailCategory>()
            val headerItem = details.copy(viewType = MovieDetailsAdapter.DETAILS_ITEM_HEADER)
            val sectionItem = details.copy(viewType = MovieDetailsAdapter.DETAILS_ITEM_SECTION)
            val thirdItem = details.copy(viewType = MovieDetailsAdapter.DETAILS_ITEM_THIRD)
            val fourItem = details.copy(viewType = MovieDetailsAdapter.DETAILS_ITEM_FOUR)
            currentList.addAll(listOf(headerItem, sectionItem, thirdItem, fourItem))
            detailsAdapter.submitList(currentList)
            binding.vgvMovieDetails.doOnPreDraw { activity?.reportFullyDrawn() }
            claimFocusToPlay()
        }


        detailModel.errorData.observe(viewLifecycleOwner) { cause ->
            // Only show the full error/retry state if the detail itself never loaded; secondary
            // loads (cast / recommendations) can fail without blocking the whole screen.
            if (detailModel.detailData.value == null) showDetailError(cause)
        }
    }

    private fun initializeAdapter() {
        binding.vgvMovieDetails.apply {
            // Change animations swap in a fresh ViewHolder, so every notifyItemChanged (bookmark
            // toggle, trailer/cast/recommendation arrival) dropped D-pad focus out of the row.
            itemAnimator = null
            adapter = detailsAdapter.apply {
                stateRestorationPolicy =
                    RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
            }
        }
        binding.root.requestFocus()

    }

    private fun showDetailLoading() {
        binding.detailErrorLayout.gone()
        binding.shimmerDetail.visible()
        binding.shimmerDetail.startShimmer()
        showWait()
    }

    private fun showWait() {
        waitHandler.removeCallbacks(waitRunnable)
        if (_binding == null || detailModel.detailData.value != null) return
        val waited = SystemClock.elapsedRealtime() - detailModel.loadStartedAt
        when (DetailWait.at(waited, ExtensionEngine.DETAIL_TIMEOUT_MS)) {
            DetailWait.LOADING -> binding.detailSlowLayout.gone()
            DetailWait.SLOW -> if (!binding.detailSlowLayout.isVisible) {
                binding.detailSlowLayout.visible()
                binding.btnSlowRetry.requestFocus()
            }
            DetailWait.OVER -> {
                detailModel.cancelLoad()
                showDetailError()
            }
        }
        DetailWait.untilNext(waited, ExtensionEngine.DETAIL_TIMEOUT_MS)
            ?.let { waitHandler.postDelayed(waitRunnable, it) }
    }

    private fun hideDetailLoading() {
        waitHandler.removeCallbacks(waitRunnable)
        binding.shimmerDetail.stopShimmer()
        binding.shimmerDetail.gone()
        binding.detailSlowLayout.gone()
        binding.detailErrorLayout.gone()
    }

    private fun showDetailError(cause: Throwable? = null) {
        hideDetailLoading()
        binding.detailErrorText.text =
            cause?.let { requireContext().humanError(it) } ?: getString(R.string.detail_load_failed)
        binding.detailErrorLayout.visible()
        val title = detailModel.cardTitle
        binding.btnFindElsewhere.isVisible = title != null
        binding.btnFindElsewhere.setOnClickListener { title?.let(::findElsewhere) }
        binding.detailErrorLayout.post { _binding?.btnRetry?.requestFocus() }
    }

    private fun leave() {
        detailModel.cancelLoad()
        requireActivity().finish()
    }

    override fun onCancelButtonClicked() {
        requireActivity().finish()
    }

    override fun onBookMarkClicked(itme: DetailCategory, bookmark: Boolean) = detailModel.toggleSaved()

    override fun onListsClicked() = TitleListsDialog().show(childFragmentManager, "lists")

    override fun onFindElsewhereClicked(item: DetailCategory) = findElsewhere(item.content.title)

    override fun onWatchButtonClicked(
        item: DetailCategory, id: Int, url: String, title: String, isFree: Boolean
    ) {
        Log.d("GGG", "onWatchButtonClicked id=$id")
        // All extension content (anime or movie) flows through the existing episode
        // screen → series player; a movie simply resolves to a single episode.
        val isAdult = item.content.isAdult
        val canWatchAdult = PreferenceManager().isNsfwEnabled()
        if (isAdult && !canWatchAdult) {
            val dialog = NfcDisabledDialog()
            dialog.setYesContinueListener {
                dialog.dismiss()
                val intent = Intent(binding.root.context, ProfileActivity::class.java)
                requireActivity().startActivity(intent)
                requireActivity().finishDeferred()
            }
            dialog.setOnBackPressedListener { dialog.dismiss() }
            dialog.show(childFragmentManager, "dialog")
            return
        }
        findNavController().navigate(
            DetailPageDirections.actionDetailPage2ToEpisodeScreen(
                isAdult = isAdult,
                id,
                malId = item.content.malId,
                title,
                isFree,
            )
        )
    }

    override fun onTrailerButtonClicked(item: DetailCategory) {
        val id = detailsAdapter.header.trailerId ?: return
        if (!TrailerOpener.open(requireContext(), id)) {
            detailsAdapter.header = detailsAdapter.header.copy(trailerId = null)
        }
    }

    override fun onCastItemClicked(item: Cast) {
        isBookmarkClicked = false
        // The cast detail screen is a dead end behind extensions - characterDetail() and
        // creditDetail() both fail unconditionally - so opening it only ever showed "not
        // available". Searching every source for the person is the thing a viewer actually
        // wanted from tapping a face, and it uses a path that works.
        findElsewhere(item.name)
    }

    private fun findElsewhere(query: String) {
        val text = query.trim()
        if (text.isEmpty()) return
        // Search lives in MainActivity's graph, not in this activity's play_graph — navigating to
        // R.id.search from here threw IllegalArgumentException. MainActivity opens its search for
        // this extra, and Back from there returns to this detail page.
        startActivity(
            Intent(requireContext(), MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SEARCH_QUERY, text)
        )
    }


    /**
     * Claims the shared focus-to-play callback for this screen.
     *
     * It lives in LocalData, one slot for the whole process, and Detail and
     * CastDetail both write to it — so whichever ran last used to own it. Going
     * Detail -> cast -> Back left the callback pointing at a fragment whose view
     * was already gone. Re-claimed on every resume, so the screen the user is
     * actually looking at is the one that hears about it.
     */
    private fun claimFocusToPlay() {
        LocalData.setFocusChangedListenerPlayer {
            val intent = Intent(requireContext(), PlayerActivity::class.java)
            intent.putExtra("model", it.id)
            intent.putExtra("isMovie", !it.isSeries)
            requireActivity().startActivity(intent)
            requireActivity().finishDeferred()
        }
    }

    override fun onResume() {
        super.onResume()
        claimFocusToPlay()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        waitHandler.removeCallbacks(waitRunnable)
        _binding = null
    }
}