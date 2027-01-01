package com.saikou.sozo_tv.presentation.viewmodel

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saikou.sozo_tv.domain.model.CategoryChip
import com.saikou.sozo_tv.domain.model.MainModel
import com.saikou.sozo_tv.domain.repository.CategoriesRepository
import com.saikou.sozo_tv.utils.UiState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class CategoriesViewModel(private val repo: CategoriesRepository) : ViewModel() {
    val genreChips: MutableLiveData<List<CategoryChip>> = MutableLiveData()

    private val pages = TitlePages(viewModelScope, repo::loadByGenre)
    val titles: StateFlow<UiState<List<MainModel>>> get() = pages.state

    /**
     * Loads the filter-row chips from the active provider's real catalog
     * (genres -> home sections -> empty for the local fallback). Posts to [genreChips].
     */
    fun loadGenreChips() {
        if (!genreChips.value.isNullOrEmpty()) return
        viewModelScope.launch {
            val res = repo.loadGenres()
            genreChips.postValue(res.getOrNull().orEmpty())
        }
    }

    fun open(chip: CategoryChip) = pages.open(pages.chosen.copy(genre = chip.name, slug = chip.slug))

    /** [open], unless the titles of [chip] are here or on their way: this tab outlives its page. */
    fun keepOrOpen(chip: CategoryChip) {
        val held = pages.chosen.genre == chip.name && pages.chosen.slug == chip.slug
        if (!held || titles.value is UiState.Error) open(chip)
    }

    fun loadMore() = pages.more()

    fun filter(sort: String?, year: String?, rating: String?) = pages.open(
        pages.chosen.copy(
            tag = sort.orEmpty(),
            year = year?.toIntOrNull() ?: -1,
            avgScore = rating?.toIntOrNull() ?: -1,
        )
    )
}
