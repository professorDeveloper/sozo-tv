package com.saikou.sozo_tv.presentation.viewmodel

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.saikou.sozo_tv.data.extensions.ExtensionContentRegistry
import com.saikou.sozo_tv.data.extensions.ExtensionEngine
import com.saikou.sozo_tv.data.local.dao.ChannelDao
import com.saikou.sozo_tv.data.local.entity.AnimeBookmark
import com.saikou.sozo_tv.data.local.entity.ChannelsEntity
import com.saikou.sozo_tv.data.local.entity.CharacterEntity
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.remote.lists.ListFolder
import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.data.remote.lists.UserListKind
import com.saikou.sozo_tv.data.repository.OldBookmarks
import com.saikou.sozo_tv.data.repository.UserListsRepository
import com.saikou.sozo_tv.domain.lists.AccountSource
import com.saikou.sozo_tv.domain.repository.CharacterBookmarkRepository
import com.saikou.sozo_tv.utils.LocalData
import com.saikou.sozo_tv.utils.SearchRelevance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class BookmarkViewModel(
    private val lists: UserListsRepository,
    private val oldBookmarks: OldBookmarks,
    private val profiles: ActiveProfileStore,
    private val engine: ExtensionEngine,
    val characterRepo: CharacterBookmarkRepository,
    val channelDao: ChannelDao
) : ViewModel() {

    /** @property reached whether the account answered; null while it is being asked. */
    data class SavedTitles(
        val kind: UserListKind,
        val items: List<UserListItem>,
        val signedIn: Boolean,
        val reached: Boolean?,
        val folders: List<ListFolder> = emptyList(),
    ) {
        val asking get() = signedIn && reached == null
    }

    val savedTitles = MutableLiveData<SavedTitles>()
    private var kind = UserListKind.FAVORITES
    private var reached: Boolean? = null
    private var opening: Job? = null
    private val showing = Mutex()

    init {
        viewModelScope.launch { lists.revision.collect { showTitles() } }
    }

    /** Shows what is kept here at once, then what the account says. */
    fun openList(kind: UserListKind) {
        this.kind = kind
        reached = null
        opening?.cancel()
        opening = viewModelScope.launch {
            showTitles()
            reached = lists.refresh(kind)
            showTitles()
            if (kind == UserListKind.FAVORITES && lists.refreshFolders()) showTitles()
        }
    }

    private suspend fun showTitles() = showing.withLock {
        val shown = kind
        val items = withContext(Dispatchers.IO) {
            val saved = lists.items(shown).filterNot { AccountSource.isReader(it.provider) }
            if (shown == UserListKind.FAVORITES) withOrphans(saved) else saved
        }
        val folders = if (shown == UserListKind.FAVORITES && lists.isSignedIn) lists.folders() else emptyList()
        if (shown == kind) savedTitles.value = SavedTitles(shown, items, lists.isSignedIn, reached, folders)
    }

    private suspend fun withOrphans(saved: List<UserListItem>): List<UserListItem> {
        val orphans = runCatching { oldBookmarks.load(profiles.namespace()).orphans }.getOrNull().orEmpty()
        return saved + unsaved(orphans, saved)
    }

    /**
     * The page behind [item], or null when its source is not on this TV and only a search by
     * name can find it.
     */
    suspend fun pageId(item: UserListItem): Int? = withContext(Dispatchers.IO) {
        val url = item.contentUrl?.takeIf { it.isNotBlank() } ?: return@withContext null
        val source = item.provider?.takeIf { it.isNotBlank() } ?: return@withContext null
        val provider = AccountSource.onTv(source)
        if (!AccountSource.isServer(provider) && !engine.hasProvider(provider)) return@withContext null
        ExtensionContentRegistry.encode(
            provider = provider,
            url = url,
            isAnime = provider.startsWith("an:"),
            thumbnail = item.thumbnail,
            title = item.title,
        )
    }

    val characterData = MutableLiveData<List<CharacterEntity>>()
    fun getAllCharacterBookmarks() {
        viewModelScope.launch {
            characterData.postValue(
                characterRepo.getAllBookmarks()
                    .filter { if (LocalData.isAnimeEnabled) it.isAnime else !it.isAnime })
        }
    }

    val channelData = MutableLiveData<List<ChannelsEntity>>()
    fun getAllChannelBookmarks() {
        viewModelScope.launch {
            channelData.postValue(channelDao.getAllBookmarks())
        }
    }

    companion object {
        /** Old bookmarks with no page left, minus those saved again since. They carry no url. */
        fun unsaved(orphans: List<AnimeBookmark>, saved: List<UserListItem>): List<UserListItem> {
            val names = saved.mapTo(mutableSetOf()) { SearchRelevance.normalize(it.title.orEmpty()) }
            return orphans
                .filterNot { row ->
                    row.title.isBlank() ||
                        SearchRelevance.normalize(row.title).let { it.isNotEmpty() && it in names }
                }
                .map { UserListItem(title = it.title, thumbnail = it.image) }
        }
    }
}
