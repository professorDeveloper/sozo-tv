package com.saikou.sozo_tv.presentation.viewmodel

import android.os.SystemClock
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saikou.sozo_tv.data.extensions.ExtensionContentRegistry
import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.data.remote.lists.UserListKind
import com.saikou.sozo_tv.data.repository.TrailerRepository
import com.saikou.sozo_tv.data.repository.UserListsRepository
import com.saikou.sozo_tv.domain.lists.AccountSource
import com.saikou.sozo_tv.domain.model.Cast
import com.saikou.sozo_tv.domain.model.DetailCategory
import com.saikou.sozo_tv.domain.model.DetailModel
import com.saikou.sozo_tv.domain.model.MainModel
import com.saikou.sozo_tv.domain.repository.DetailRepository
import com.saikou.sozo_tv.utils.LocalData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DetailViewModel(
    private val repo: DetailRepository,
    private val lists: UserListsRepository,
    private val trailers: TrailerRepository,
) : ViewModel() {

    /** Where the title stands: in My List or not, and in at most one of the status lists. */
    data class Standing(val saved: Boolean = false, val status: UserListKind? = null)

    val detailData = MutableLiveData<DetailCategory>()
    val relationsData = MutableLiveData<List<MainModel>>()
    val castResponseData = MutableLiveData<List<Cast>>()

    /** The YouTube id of the title's trailer, posted only when there is one. */
    val trailerData = MutableLiveData<String>()
    val standing = MutableLiveData(Standing())
    val errorData = MutableLiveData<String>()

    /** [SystemClock.elapsedRealtime] at the start of the load being waited for. */
    var loadStartedAt = SystemClock.elapsedRealtime()
        private set

    private var contentId: Int? = null

    /** The title as its card had it, for a page that never loaded. */
    val cardTitle: String?
        get() = contentId?.let(ExtensionContentRegistry::resolve)?.title?.takeIf { it.isNotBlank() }

    private var retryAction: (() -> Unit)? = null
    private var trailerJob: Job? = null
    private val loads = mutableListOf<Job>()
    private val reading = Mutex()

    init {
        viewModelScope.launch { lists.revision.collect { readStanding() } }
    }

    /** Sets the action re-run by the detail screen's Retry button (reloads detail + cast + relations). */
    fun setRetry(action: () -> Unit) {
        retryAction = action
    }

    /** Starts the load again from nothing, whether the last one failed or is still running. */
    fun retry() {
        cancelLoad()
        loadStartedAt = SystemClock.elapsedRealtime()
        retryAction?.invoke()
    }

    /** Stops whatever is still being loaded. */
    fun cancelLoad() {
        loads.forEach { it.cancel() }
        loads.clear()
        contentId?.let(repo::cancelLoad)
    }

    private fun load(block: suspend () -> Unit) {
        loads += viewModelScope.launch { block() }
    }

    /** Follows where the title [id] stands in the viewer's lists. */
    fun checkBookmark(id: Int) {
        contentId = id
        viewModelScope.launch {
            lists.items(UserListKind.FAVORITES)
            readStanding()
            lists.freshen()
        }
    }

    fun toggleSaved() = toggle(UserListKind.FAVORITES)

    /** Puts the title in [kind], or takes it out when it is already there. */
    fun toggle(kind: UserListKind) {
        val content = detailData.value?.content ?: return
        val now = standing.value ?: Standing()
        val held = if (kind == UserListKind.FAVORITES) now.saved else now.status == kind
        viewModelScope.launch(Dispatchers.IO) {
            val item = content.toListItem(lists.savedAs(kind, urls())) ?: return@launch
            if (held) lists.remove(kind, item.contentUrl.orEmpty()) else lists.add(kind, item)
        }
    }

    private suspend fun readStanding() = reading.withLock {
        val known = urls()
        if (known.isEmpty()) return@withLock
        val holding = withContext(Dispatchers.IO) { lists.holding(known) }
        standing.value = Standing(
            saved = UserListKind.FAVORITES in holding,
            status = UserListKind.STATUSES.firstOrNull { it in holding },
        )
    }

    /** The page's own address and the one its card carried: a source may answer with another. */
    private fun urls(): List<String> = listOfNotNull(
        detailData.value?.content?.contentUrl,
        contentId?.let(ExtensionContentRegistry::resolve)?.url,
    ).filter { it.isNotBlank() }.distinct()

    private fun DetailModel.toListItem(savedAs: String?): UserListItem? {
        val card = ExtensionContentRegistry.resolve(id)
        val source = provider.ifBlank { card?.provider.orEmpty() }
        val url = savedAs ?: urls().firstOrNull()
        if (source.isBlank() || url == null) return null
        return UserListItem(
            provider = AccountSource.onAccount(source),
            contentUrl = url,
            title = title,
            thumbnail = coverImage.large.takeIf { it != LocalData.anime404 } ?: card?.thumbnail,
        )
    }

    fun loadAnimeById(id: Int) {
        contentId = id
        load {
            val result = repo.loadAnimeDetail(id)
            if (result.isSuccess) detailData.postValue(DetailCategory(content = result.getOrNull()!!))
            else errorData.postValue(result.exceptionOrNull()?.message)
        }
    }

    fun loadSeriesById(id: Int) {
        load {
            val result = repo.loadSeriesDetail(id)
            if (result.isSuccess) detailData.postValue(DetailCategory(content = result.getOrNull()!!))
            else errorData.postValue(result.exceptionOrNull()?.message)
        }
    }

    fun loadRelations(id: Int) {
        load {
            val result = repo.loadAnimeRelations(id)
            if (result.isSuccess) {
                val list = result.getOrNull().orEmpty()
                        relationsData.postValue(list)
            } else errorData.postValue(result.exceptionOrNull()?.message)
        }
    }

    fun loadRelationsMovieOrSeries(id: Int, isMovie: Boolean) {
        load {
            val result = repo.loadMovieOrSeriesRelations(id, isMovie)
            if (result.isSuccess) {
                val list = result.getOrNull().orEmpty()
                if (list.size > 5) relationsData.postValue(list)
            } else errorData.postValue(result.exceptionOrNull()?.message)
        }
    }

    fun loadCast(id: Int) {
        load {
            val result = repo.loadCast(id)
            // Post an empty list (not errorData) on failure so the cast row terminates its loader
            // and collapses. Cast is non-critical and unsupported by extension providers — treating
            // a miss as a hard error is what left the spinner running forever.
            castResponseData.postValue(if (result.isSuccess) result.getOrNull().orEmpty() else emptyList())
        }
    }

    fun loadCastSeriesOrMovie(id: Int, isMovie: Boolean) {
        load {
            val result = repo.loadCastMovieSeries(id, isMovie)
            castResponseData.postValue(if (result.isSuccess) result.getOrNull().orEmpty() else emptyList())
        }
    }

    /** Looks for a trailer, once a page; silent when there is none. */
    fun loadTrailer(content: DetailModel) {
        if (trailerJob != null) return
        trailerJob = viewModelScope.launch {
            trailers.find(content.title, content.seasonYear, content.isSeries)
                ?.let { trailerData.postValue(it) }
        }
    }
}
