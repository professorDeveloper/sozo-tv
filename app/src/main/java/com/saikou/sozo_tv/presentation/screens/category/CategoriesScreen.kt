package com.saikou.sozo_tv.presentation.screens.category

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.saikou.sozo_tv.utils.humanError
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import com.saikou.sozo_tv.databinding.CategoriesScreenBinding
import com.saikou.sozo_tv.domain.model.CategoryChip
import com.saikou.sozo_tv.domain.model.MainModel
import com.saikou.sozo_tv.presentation.activities.PlayerActivity
import com.saikou.sozo_tv.presentation.screens.category.dialog.FilterDialog
import com.saikou.sozo_tv.presentation.viewmodel.CategoriesViewModel
import com.saikou.sozo_tv.presentation.viewmodel.SettingsViewModel
import com.saikou.sozo_tv.utils.LocalData
import com.saikou.sozo_tv.utils.UiState
import com.saikou.sozo_tv.utils.gone
import com.saikou.sozo_tv.utils.setupGridLayoutForCategories
import com.saikou.sozo_tv.utils.visible
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel

class CategoriesScreen : Fragment() {
    private var _binding: CategoriesScreenBinding? = null

    private val binding get() = _binding!!
    private val pageAdapter by lazy { CategoriesPageAdapter(isDetail = false) }
    private val model: CategoriesViewModel by viewModel()
    private val settingViewModel: SettingsViewModel by activityViewModel()
    private var focusTitles = false
    private var selectedSort: String? = null
    private var selectedYear: String? = null
    private var selectedRating: String? = null


    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = CategoriesScreenBinding.inflate(inflater, container, false)
        return binding.root
    }

    @SuppressLint("SetTextI18n")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingViewModel.seasonalTheme.collect { theme ->
                    binding.seasonalBackground.setTheme(theme)
                }
            }
        }
        binding.topContainer.adapter = pageAdapter
        binding.topContainer.setupGridLayoutForCategories(pageAdapter)
        // Initial content + chips are provider-driven and load asynchronously (see the
        // genreChips observer below), so nothing is fetched here anymore. Eagerly searching
        // "Action" returned nothing for server (sv:) providers and left the grid empty.
        pageAdapter.setClickDetail {
            val intent = Intent(binding.root.context, PlayerActivity::class.java)
            intent.putExtra("model", it.id)
            intent.putExtra("isMovie", !it.isSeries)
            binding.root.context.startActivity(intent)

        }

        // The tab row is rebuilt whenever the view is: the retained ViewModel redelivers its chips.
        model.genreChips.observe(viewLifecycleOwner) { chips ->
            setupTabs(chips ?: emptyList())
        }
        binding.isLoadingContainer.gIsLoadingRetry.isGone = true
        binding.isLoadingContainer.root.isVisible = true
        model.loadGenreChips()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.titles.collect(::showTitles)
            }
        }

        pageAdapter.setCategoriesPageInterface(object :
            CategoriesPageAdapter.CategoriesPageInterface {
            override fun onCategorySelected(category: MainModel, position: Int) = model.loadMore()
        })
    }

    private fun showTitles(state: UiState<List<MainModel>>) {
        if (state is UiState.Idle) return
        binding.isLoadingContainer.root.isVisible = state is UiState.Loading
        binding.placeHolder.root.isVisible = state is UiState.Error
        binding.topContainer.isVisible = state is UiState.Success
        pageAdapter.submit((state as? UiState.Success)?.data.orEmpty())
        if (state is UiState.Success && focusTitles) {
            focusTitles = false
            binding.topContainer.requestFocus()
        }
        if (state is UiState.Error) {
            focusTitles = false
            binding.tabRv.requestFocus()
            binding.placeHolder.placeholderTxt.text = requireContext().humanError(state)
            binding.placeHolder.placeHolderImg.setImageResource(R.drawable.ic_place_holder_search)
        }
    }

    /**
     * Builds the chip row and fires the content load once chips have resolved. Runs on every
     * genreChips emission (see the observer). [providerChips] come from the active provider's
     * real catalog (engine.genres -> home sections); when empty we fall back to the hardcoded
     * local lists so the default AniList / TMDB experience is preserved.
     */
    @SuppressLint("SetTextI18n")
    private fun setupTabs(providerChips: List<CategoryChip>) {
        val preference = PreferenceManager()
        val isAnime = preference.isModeAnimeEnabled()
        // Screen owns blank-filtering so chip positions line up with finalChips indices.
        val finalChips = providerChips.ifEmpty { buildFallbackChips(isAnime) }
            .filter { it.name.isNotBlank() }

        if (finalChips.isEmpty()) {
            binding.isLoadingContainer.root.isVisible = false
            binding.topContainer.gone()
            binding.placeHolder.root.visible()
            binding.placeHolder.placeholderTxt.text = getString(R.string.empty_no_categories)
            binding.placeHolder.placeHolderImg.setImageResource(R.drawable.ic_place_holder_search)
            return
        }

        // Anime prepends a "Filter" chip at position 0, so real chips start at index 1.
        val dataOffset = if (isAnime) 1 else 0
        val remembered = finalChips.indexOfFirst { it.name == LocalData.currentCategory }
        val selectedDataIndex = if (remembered >= 0) remembered else 0
        val selectedPos = selectedDataIndex + dataOffset

        binding.tabRv.adapter = CategoryTabAdapter(isFiltered = isAnime).apply {
            submitList(ArrayList(finalChips.map { it.name }))
            setFocusedItemListener { name, position ->
                LocalData.currentCategory = name
                finalChips.getOrNull(position - dataOffset)?.let(model::open)
            }
            if (isAnime) setLastItemClickListener { showFilterDialog() }
            setSelectedPosition(selectedPos)
        }
        binding.tabRv.scrollToPosition(selectedPos)

        model.keepOrOpen(finalChips[selectedDataIndex])

        // Guarantee an initial D-pad focus target: the grid loads async, so the tab row is
        // the first focusable view and must claim focus once it's populated.
        _binding?.tabRv?.post { _binding?.tabRv?.requestFocus() }
    }

    private fun buildFallbackChips(isAnime: Boolean): List<CategoryChip> =
        if (isAnime) LocalData.genres.map { CategoryChip(it, null) }
        else LocalData.genreTmdb.map { CategoryChip(it.title.toString(), null) }

    private fun applyFilters(country: String?, year: String?, rating: String?) {
        selectedSort = country
        selectedYear = year
        selectedRating = rating
        focusTitles = true
        model.filter(country, year, rating)
    }

    private fun showFilterDialog() {
        val dialog: FilterDialog =
            FilterDialog.newInstance(selectedYear, selectedSort, selectedRating)
        dialog.onFiltersApplied = { country, year, rating ->
            applyFilters(country, year, rating)
        }
        dialog.show(parentFragmentManager, "FilterDialog")
    }
}