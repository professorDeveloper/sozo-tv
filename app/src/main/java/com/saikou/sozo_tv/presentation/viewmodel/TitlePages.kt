package com.saikou.sozo_tv.presentation.viewmodel

import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.domain.model.MainModel
import com.saikou.sozo_tv.domain.model.SearchResults
import com.saikou.sozo_tv.utils.AppFailure
import com.saikou.sozo_tv.utils.UiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The titles of one choice, page after page. One request at a time: a new choice ends the one before. */
class TitlePages(
    private val scope: CoroutineScope,
    private val load: suspend (SearchResults) -> Result<SearchResults>,
) {
    private val _state = MutableStateFlow<UiState<List<MainModel>>>(UiState.Idle)
    val state: StateFlow<UiState<List<MainModel>>> get() = _state

    var chosen = SearchResults(hasNextPage = false, currentPage = 1, genre = null, results = null)
        private set
    private var nextPage: Int? = null
    private var job: Job? = null

    fun open(choice: SearchResults) {
        job?.cancel()
        chosen = choice
        nextPage = null
        _state.value = UiState.Loading
        job = scope.launch {
            val loaded = load(choice.copy(currentPage = 1))
            ensureActive()
            val titles = loaded.getOrNull()?.results.orEmpty().distinctBy { it.id }
            nextPage = 2.takeIf { loaded.getOrNull()?.hasNextPage == true }
            val cause = loaded.exceptionOrNull() ?: AppFailure(
                R.string.category_empty, "nothing in ${choice.genre}", choice.genre.orEmpty(),
            ).takeIf { titles.isEmpty() }
            _state.value =
                if (cause == null) UiState.Success(titles) else UiState.Error(cause.message.orEmpty(), cause)
        }
    }

    fun more() {
        val page = nextPage ?: return
        val shown = (_state.value as? UiState.Success)?.data ?: return
        if (job?.isActive == true) return
        job = scope.launch {
            val loaded = load(chosen.copy(currentPage = page)).getOrNull()
            ensureActive()
            if (loaded == null) return@launch
            val titles = (shown + loaded.results.orEmpty()).distinctBy { it.id }
            nextPage = (page + 1).takeIf { loaded.hasNextPage && titles.size > shown.size }
            _state.value = UiState.Success(titles)
        }
    }
}
