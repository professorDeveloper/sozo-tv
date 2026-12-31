package com.saikou.sozo_tv.presentation.viewmodel

import android.util.Log
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import com.saikou.sozo_tv.domain.model.BannerModel
import com.saikou.sozo_tv.domain.model.Category
import com.saikou.sozo_tv.domain.model.CategoryChannel
import com.saikou.sozo_tv.domain.model.CategoryGenre
import com.saikou.sozo_tv.domain.model.CategoryGenreItem
import com.saikou.sozo_tv.domain.model.GenreModel
import com.saikou.sozo_tv.domain.model.HistoryHome
import com.saikou.sozo_tv.domain.model.HistoryHomeItem
import com.saikou.sozo_tv.domain.player.HistoryShelf
import com.saikou.sozo_tv.domain.repository.HomeRepository
import com.saikou.sozo_tv.domain.repository.TMDBHomeRepository
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import com.saikou.sozo_tv.manager.FirebaseChannelsManager
import com.saikou.sozo_tv.presentation.screens.home.HomeAdapter
import com.saikou.sozo_tv.utils.Resource
import com.saikou.sozo_tv.utils.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch


class HomeViewModel(
    private val repo: HomeRepository,
    private val imdbRepo: TMDBHomeRepository,
    private val historyRepository: WatchHistoryRepository
) : ViewModel() {
    val preferenceManager = PreferenceManager()

    private val _bannersState = MutableStateFlow<UiState<BannerModel>>(UiState.Idle)
    val bannersState: StateFlow<UiState<BannerModel>> get() = _bannersState
    private val _categoriesState = MutableStateFlow<UiState<List<Category>>>(UiState.Idle)
    val categoriesState: StateFlow<UiState<List<Category>>> get() = _categoriesState

    val genresState = MutableStateFlow<UiState<CategoryGenre>>(UiState.Idle)
    private val channelsFlow: Flow<CategoryChannel?> = if (preferenceManager.isChannelEnabled()) {
        FirebaseChannelsManager.getChannelsFlow()
    } else {
        flowOf(null)
    }

    private val homeShown = MutableStateFlow(false)

    /** The row follows the history while Home is on screen, and is read afresh when it comes back. */
    fun setHomeShown(shown: Boolean) {
        homeShown.value = shown
    }

    private val historyFlow: Flow<HistoryHome?> = continueWatching(homeShown) {
        if (!preferenceManager.isHistoryEnabled()) flowOf(null)
        else historyRepository.observeHistory().map { rows ->
            val anime = preferenceManager.isModeAnimeEnabled()
            HistoryHome(list = HistoryShelf.titles(rows.filter { it.isAnime == anime })
                .map { HistoryHomeItem(content = it.row, place = it.place) })
        }.flowOn(Dispatchers.Default)
    }

    val homeDataState: StateFlow<UiState<List<HomeAdapter.HomeData>>> = combine(
        bannersState, categoriesState, genresState, channelsFlow, historyFlow
    ) { bannerState, categoryState, genresState, channelsData, historyData ->
        when {
            bannerState is UiState.Loading || categoryState is UiState.Loading || genresState is UiState.Loading -> {
                UiState.Loading
            }

            bannerState is UiState.Error -> {
                Log.d("GGG", "bannerState: ${bannerState.message}")
                bannerState
            }

            categoryState is UiState.Error -> {
                Log.d("GGG", "categoryState: ${categoryState.message}")
                categoryState
            }

            genresState is UiState.Error -> {
                Log.d("GGG", "genresState: ${genresState.message}")
                genresState
            }

            bannerState is UiState.Success && categoryState is UiState.Success && genresState is UiState.Success -> {
                val preferenceManager = PreferenceManager()
                val homeDataList = mutableListOf<HomeAdapter.HomeData>()
                homeDataList.add(bannerState.data)
                // Only show the Genres row when the active provider actually returns genres.
                // An empty row renders a bare "Genres" title with an empty list that traps
                // D-pad focus, so hide it entirely when empty.
                if (genresState.data.list.isNotEmpty()) {
                    homeDataList.add(genresState.data)
                }
                if (preferenceManager.isChannelEnabled() && channelsData != null) {
                    homeDataList.add(channelsData)
                }
                if (preferenceManager.isHistoryEnabled() && historyData != null && historyData.list.isNotEmpty()) {
                    homeDataList.add(
                        historyData
                    )
                }
                // Same focus-trap guard for content rows: drop any empty category.
                homeDataList.addAll(categoryState.data.filter { it.list.isNotEmpty() })
                UiState.Success(homeDataList)
            }


            else -> UiState.Idle
        }
    }.stateIn(
        viewModelScope, SharingStarted.Lazily, UiState.Idle
    )

    val aniId = MutableLiveData<Resource<Int>>(Resource.Idle)

    fun getMalId(id: Int) {
        viewModelScope.launch {
            val result = repo.convertMalId(id)
            if (result.isSuccess) {
                aniId.value = Resource.Success(result.getOrNull()!!)
            } else {
                aniId.value = Resource.Error(
                    result.exceptionOrNull() ?: Exception("Failed to resolve title")
                )
            }
        }
    }

    init {
        retry()
    }

    /**
     * The home state is a combine of three loads, and any one of them failing
     * shows the error. Retry only re-ran two of them, so a genres failure left
     * genresState on Error forever and the button could never clear the screen
     * it was offered on. Whatever is retried has to be everything the state is
     * built from.
     */
    fun retry() {
        loadBanners()
        loadCategories()
        loadGenres()
    }

    fun loadBanners() {
        viewModelScope.launch {
            _bannersState.value = UiState.Loading
            if (preferenceManager.isModeAnimeEnabled()) {
                val result = repo.getTopBannerAnime()
                _bannersState.value = if (result.isSuccess) {
                    UiState.Success(result.getOrNull()!!)
                } else {
                    UiState.Error(result.exceptionOrNull()?.message ?: "Unknown error", result.exceptionOrNull())
                }
            } else {
                val result = imdbRepo.loadBanner()
                _bannersState.value = if (result.isSuccess) {
                    UiState.Success(result.getOrNull()!!)
                } else {
                    UiState.Error(result.exceptionOrNull()?.message ?: "Unknown error", result.exceptionOrNull())
                }
            }
        }
    }

    fun loadCategories() {
        viewModelScope.launch {
            _categoriesState.value = UiState.Loading
            val result =
                if (preferenceManager.isModeAnimeEnabled()) repo.loadCategories() else imdbRepo.loadCategories()
            _categoriesState.value = when {
                result.isSuccess -> UiState.Success(result.getOrNull()!!)
                result.isFailure -> UiState.Error(
                    result.exceptionOrNull()?.message ?: "Unknown error", result.exceptionOrNull()
                )

                else -> UiState.Idle
            }
        }
    }

    private fun loadGenres() {
        viewModelScope.launch {
            genresState.value = UiState.Loading
            if (preferenceManager.isModeAnimeEnabled()) {
                val result = repo.loadGenres()
                genresState.value = when {
                    result.isSuccess -> UiState.Success(
                        CategoryGenre("Genres", result.getOrNull()!!.map {
                            CategoryGenreItem(
                                content = GenreModel(
                                    it.title, it.image
                                )
                            )
                        })
                    )

                    result.isFailure -> {
                        Log.d("GGG", "loadGenres:${result.exceptionOrNull()?.message} ")
                        UiState.Error(
                            result.exceptionOrNull()?.message ?: "Unknown error", result.exceptionOrNull()
                        )
                    }

                    else -> {
                        UiState.Idle
                    }
                }
            } else {
                val result = imdbRepo.loadGenres()
                genresState.value = when {
                    result.isSuccess -> UiState.Success(
                        CategoryGenre("Genres", result.getOrNull()!!.map {
                            CategoryGenreItem(
                                content = GenreModel(
                                    it.title, it.image
                                )
                            )
                        })
                    )

                    result.isFailure -> {
                        Log.d("GGG", "loadGenres:${result.exceptionOrNull()?.message} ")
                        UiState.Error(
                            result.exceptionOrNull()?.message ?: "Unknown error", result.exceptionOrNull()
                        )
                    }

                    else -> {
                        UiState.Idle
                    }
                }
            }
        }
    }
}

/** The row as [read] gives it while [shown], and the last one seen while it is not. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> continueWatching(shown: Flow<Boolean>, read: () -> Flow<T?>): Flow<T?> =
    shown.distinctUntilChanged()
        .flatMapLatest { if (it) read().catch { emit(null) } else emptyFlow() }
        .distinctUntilChanged()
