package com.saikou.sozo_tv.presentation.viewmodel

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saikou.sozo_tv.data.extensions.ExtensionContentRegistry
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import com.saikou.sozo_tv.parser.base.BaseParser
import com.saikou.sozo_tv.parser.models.EpisodeData
import com.saikou.sozo_tv.parser.models.ShowResponse
import com.saikou.sozo_tv.parser.sources.AnimeSources
import com.saikou.sozo_tv.parser.sources.ExtensionParser
import com.saikou.sozo_tv.utils.LocalData
import com.saikou.sozo_tv.utils.Resource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class EpisodeViewModel(
    private val watchHistoryRepository: WatchHistoryRepository,
) : ViewModel() {
    val episodeData: MutableLiveData<Resource<EpisodeData>> =
        MutableLiveData<Resource<EpisodeData>>(Resource.Idle)
    val dataFound: MutableLiveData<Resource<ShowResponse>> = MutableLiveData()

    var parser: BaseParser = AnimeSources.getCurrent()
    private var partJob: Job? = null

    /** The block of episodes on screen or on its way, counted from 0. -1 until one is asked for. */
    var part = -1
        private set

    fun history(): Flow<List<WatchHistoryEntity>> = watchHistoryRepository.observeHistory()

    fun loadPart(index: Int, media: ShowResponse) {
        part = index
        // The part asked for last wins, whichever answers last.
        partJob?.cancel()
        episodeData.value = Resource.Loading
        partJob = viewModelScope.launch {
            episodeData.value = try {
                val result = withContext(Dispatchers.IO) { parser.loadEpisodes(media.link, index + 1, media) }
                result?.current_page?.let { part = it - 1 }
                result?.let { Resource.Success(it) } ?: Resource.Error(Exception())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Resource.Error(e)
            }
        }
    }

    /** A film with one thing to play has nothing to choose from. */
    fun isLoneFilm(media: ShowResponse, episodes: EpisodeData): Boolean =
        isLoneFilm((parser as? ExtensionParser)?.contentKind(media.link)?.isSeries, episodes)

    /** The source the title at [mediaId] belongs to, or null for one saved before ids carried it. */
    fun providerOf(mediaId: Int): String? =
        ExtensionContentRegistry.resolve(mediaId)?.provider?.takeIf { it.isNotEmpty() }

    /**
     * Open the EXACT media the user selected. [mediaId] is the registry id that carries the
     * content's own (provider, url), so we load that directly instead of searching by title
     * (which could match the wrong entry). Falls back to a title search only for legacy ids
     * that have no registry entry.
     */
    fun loadMedia(mediaId: Int, fallbackTitle: String) {
        viewModelScope.launch {
            dataFound.value = Resource.Loading
            val entry = ExtensionContentRegistry.resolve(mediaId)
            if (entry != null && entry.provider.isNotEmpty() && entry.url.isNotEmpty()) {
                dataFound.value = Resource.Success(
                    ShowResponse(
                        name = entry.title ?: fallbackTitle,
                        link = ExtensionParser.encodeLink(entry.provider, entry.url),
                        coverUrl = entry.thumbnail ?: LocalData.anime404,
                    )
                )
            } else {
                val media = runCatching { parser.search(fallbackTitle).firstOrNull() }
                dataFound.value = media.getOrNull()?.let { Resource.Success(it) }
                    ?: Resource.Error(media.exceptionOrNull() ?: NoSuchElementException())
            }
        }
    }
}

internal fun isLoneFilm(isSeries: Boolean?, episodes: EpisodeData): Boolean =
    isSeries == false && episodes.data?.size == 1 && (episodes.last_page ?: 1) <= 1
