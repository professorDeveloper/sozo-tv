package com.saikou.sozo_tv.presentation.screens.history

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.adapters.HistoryAdapter
import com.saikou.sozo_tv.databinding.HistoryPageBinding
import com.saikou.sozo_tv.domain.player.HistoryCard
import com.saikou.sozo_tv.domain.player.HistoryShelf
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import com.saikou.sozo_tv.presentation.activities.PlayerActivity
import com.saikou.sozo_tv.presentation.viewmodel.PlayAnimeViewModel
import com.saikou.sozo_tv.utils.keepFocusAlive
import com.saikou.sozo_tv.utils.LocalData.isAnimeEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

class HistoryPage : Fragment() {
    private lateinit var binding: HistoryPageBinding
    private val model by viewModel<PlayAnimeViewModel>()
    private val history: WatchHistoryRepository by inject()
    private val historyAdapter = HistoryAdapter()
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        binding = HistoryPageBinding.inflate(
            inflater, container, false
        )

        return binding.root
    }

    @SuppressLint("SetTextI18n")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch { model.syncHistoryNow() }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                history.observeHistory()
                    .map { rows -> HistoryShelf.all(rows.filter { it.isAnime == isAnimeEnabled }) }
                    .flowOn(Dispatchers.Default)
                    .collect(::renderHistory)
            }
        }

        binding.clearHistoryBtn.setOnClickListener {
            val dialog = HistoryAlertDialog()
            dialog.setOnClear {
                dialog.dismiss()
                clearHistory()
            }
            dialog.setOnKeep { dialog.dismiss() }
            dialog.show(parentFragmentManager, "ConfirmationDialog")
        }
    }

    @SuppressLint("SetTextI18n")
    private fun renderHistory(cards: List<HistoryCard>) {
            if (cards.isNotEmpty()) {
                // Runs again whenever a row changes, also while the viewer is in the grid.
                binding.root.keepFocusAlive {
                    binding.historyGroup.visibility = View.VISIBLE
                    binding.placeHolder.root.visibility = View.GONE
                    historyAdapter.submitList(cards)
                    if (binding.historyRv.adapter !== historyAdapter) {
                        binding.historyRv.adapter = historyAdapter
                    }
                }
                historyAdapter.setItemHistoryListener {
                    if (it.isEpisode) {
                        if (isAnimeEnabled) {
                            val intent = Intent(binding.root.context, PlayerActivity::class.java)
                            intent.putExtra("session", it.session)
                            intent.putExtra("page", it.page)
                            intent.putExtra("epIndex", it.epIndex)
                            intent.putExtra("mediaId", it.categoryid)
                            intent.putExtra("image", it.image)
                            intent.putExtra("animeTitle", it.mediaName)
                            intent.putExtra("isHistory", true)
                            intent.putExtra("isSeries", it.isSeries)
                            intent.putExtra("isAnime", it.isAnime)
//                        LocalData.itemMovieWatch = it
//                        LocalData.isSeries = true
                            requireContext().startActivity(intent)
                        } else {
                            val intent = Intent(binding.root.context, PlayerActivity::class.java)
                            intent.putExtra("session", it.session)
                            intent.putExtra("page", it.page)
                            intent.putExtra("epIndex", it.epIndex)
                            intent.putExtra("mediaId", it.categoryid)
                            intent.putExtra("imdb", it.imdbID)
                            intent.putExtra("image", it.image)
                            intent.putExtra("animeTitle", it.mediaName)
                            intent.putExtra("isHistory", true)
                            intent.putExtra("currentSource", it.currentSourceName)
                            intent.putExtra("isSeries", it.isSeries)
                            requireContext().startActivity(intent)
                        }
                    }
                }

        } else {
            showEmptyState()
        }
    }

    private fun clearHistory() {
        viewLifecycleOwner.lifecycleScope.launch {
            model.clearAllHistory()
        }
    }

    private fun showEmptyState() {
        if (!isAdded) return
        // Nothing in the placeholder is focusable, so an empty history really has no
        // target on this page and the rail is the honest place to land. But ONLY if
        // the D-pad was here to begin with: this fired on every empty result, so a
        // user still navigating the rail — or anywhere else in the content pane — got
        // yanked back to the rail the moment the history read returned nothing.
        val focusWasHere = binding.root.findFocus() != null
        binding.placeHolder.root.visibility = View.VISIBLE
        binding.historyGroup.visibility = View.GONE
        if (!focusWasHere) return
        // Posted: the view that held focus is being hidden in this same frame.
        binding.root.post {
            if (isAdded) requireActivity().findViewById<View>(R.id.profileRv)?.requestFocus()
        }
    }
}