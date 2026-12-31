package com.saikou.sozo_tv.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.remote.device.ApiResult
import com.saikou.sozo_tv.data.remote.lists.ListFolder
import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.data.remote.lists.UserListKind
import com.saikou.sozo_tv.data.remote.lists.UserListsClient
import com.saikou.sozo_tv.data.remote.profiles.ProfileRequestScope
import com.saikou.sozo_tv.domain.lists.ListChange
import com.saikou.sozo_tv.domain.lists.ListRules
import com.saikou.sozo_tv.domain.lists.ListRules.holds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * My List and the title statuses, kept here first and on the account when there is one.
 *
 * An edit lands in the cache and in a stored queue at once, then the account is told. What it
 * could not be told stays queued and is laid back over every copy fetched from the server, so
 * neither a dead network nor a refresh can undo an edit. Signed out, the same queue holds what
 * the next sign-in brings along.
 *
 * The cache is a JSON blob in SharedPreferences rather than a Room table on purpose: adding
 * entities to `AppDatabase` means a schema version bump, and a missing migration is a
 * crash-on-launch for every existing install. These lists are small, bounded server-side, and
 * only ever read whole.
 *
 * @param account the signed-in user's id, or null when nobody is.
 * @param bookmarks the titles this TV bookmarked before its lists had an account, newest first.
 */
class UserListsRepository internal constructor(
    private val prefs: SharedPreferences,
    private val client: UserListsClient,
    private val profileStore: ActiveProfileStore,
    private val gson: Gson = Gson(),
    private val account: () -> String? = { "" },
    private val bookmarks: suspend (namespace: String?) -> List<UserListItem> = { emptyList() },
) {

    constructor(
        context: Context,
        client: UserListsClient,
        profileStore: ActiveProfileStore,
        account: () -> String?,
        bookmarks: suspend (namespace: String?) -> List<UserListItem>,
    ) : this(
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE),
        client, profileStore, Gson(), account, bookmarks,
    )

    /** One conversation with the server at a time; edits do not wait for it. */
    private val network = Mutex()
    private val guard = Any()
    private val accountGeneration = AtomicLong()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var retry: Job? = null
    @Volatile private var askedAt: Long? = null

    private val itemsType = object : TypeToken<List<UserListItem>>() {}.type
    private val changesType = object : TypeToken<List<ListChange>>() {}.type

    private val foldersType = object : TypeToken<List<ListFolder>>() {}.type

    private val _revision = MutableStateFlow(0L)

    /** Moves whenever any list may read differently. */
    val revision: StateFlow<Long> get() = _revision

    val isSignedIn: Boolean get() = account() != null

    fun cached(kind: UserListKind): List<UserListItem> = cached(kind, profileStore.namespace())

    /** [cached], with the old bookmarks already taken in. */
    suspend fun items(kind: UserListKind): List<UserListItem> = withContext(Dispatchers.IO) {
        adoptBookmarks(profileStore.namespace())
        cached(kind)
    }

    /** The folders of My List, as the account last gave them. */
    fun folders(): List<ListFolder> = read(key(FOLDERS, profileStore.namespace()), foldersType)

    /** False when nothing new was learnt: signed out, no answer, or a server without folders. */
    suspend fun refreshFolders(): Boolean = withContext(Dispatchers.IO) {
        val user = account() ?: return@withContext false
        val profile = profileStore.current()
        val generation = accountGeneration.get()
        val answer = client.folders(ProfileRequestScope(profile?.id)) as? ApiResult.Ok ?: return@withContext false
        synchronized(guard) {
            if (generation != accountGeneration.get() || account() != user || profileStore.profileId() != profile?.id) {
                return@withContext false
            }
            prefs.edit().putString(key(FOLDERS, profile?.localNamespace), gson.toJson(answer.body)).apply()
        }
        true
    }

    /** The lists that hold a title known by any of [urls]. */
    fun holding(urls: Collection<String?>): Set<UserListKind> =
        UserListKind.entries.filterTo(mutableSetOf()) { kind ->
            val items = cached(kind)
            urls.any { items.holds(it) }
        }

    /** The url a title known by any of [urls] is saved under, looked for in [kind] first. */
    fun savedAs(kind: UserListKind, urls: Collection<String?>): String? =
        (listOf(kind) + UserListKind.entries).firstNotNullOfOrNull { list ->
            cached(list).firstOrNull { item -> urls.any { ListRules.same(item.contentUrl, it) } }?.contentUrl
        }

    suspend fun add(kind: UserListKind, item: UserListItem) = edit(kind, item, added = true)

    suspend fun remove(kind: UserListKind, contentUrl: String) =
        edit(kind, UserListItem(contentUrl = contentUrl), added = false)

    /** False when the account could not be read; the cached copy still stands. */
    suspend fun refresh(kind: UserListKind): Boolean = exchange(setOf(kind))

    suspend fun sync(): Boolean {
        askedAt = System.nanoTime()
        return exchange(UserListKind.entries.toSet()).also { reached -> if (!reached) askedAt = null }
    }

    /** [sync], unless the account was read a moment ago: it only answers so many times a minute. */
    suspend fun freshen() {
        val last = askedAt
        if (last == null || System.nanoTime() - last > FRESH_NS) sync()
    }

    /** Runs for as long as the app does: every sign-in and profile switch starts from the account. */
    suspend fun follow(sessions: Flow<String?>) {
        combine(sessions, profileStore.active) { session, profile -> session to profile?.id }
            .distinctUntilChanged()
            .collectLatest { (session, _) ->
                if (session == null) return@collectLatest
                // Signing out clears the profile a moment before the session.
                delay(SETTLE_MS)
                sync()
            }
    }

    /** Sign-out must not leave another account's lists on the box. */
    fun clear() {
        synchronized(guard) {
            accountGeneration.incrementAndGet()
            retry?.cancel()
            // The old bookmarks go with the account that is leaving. Forgetting they were taken
            // in would hand them to whoever signs in next.
            val adopted = prefs.all.keys.filter { it.endsWith(ADOPTED) } +
                key(ADOPTED, null) + key(ADOPTED, profileStore.namespace())
            val editor = prefs.edit().clear()
            adopted.forEach { editor.putBoolean(it, true) }
            editor.apply()
        }
        changed()
    }

    private suspend fun edit(kind: UserListKind, item: UserListItem, added: Boolean) {
        val url = item.contentUrl?.takeIf { it.isNotBlank() } ?: return
        val namespace = profileStore.namespace()
        // Leaving the page must not cut off what the viewer just asked for.
        withContext(Dispatchers.IO + NonCancellable) {
            adoptBookmarks(namespace)
            synchronized(guard) {
                val known = UserListKind.entries.firstNotNullOfOrNull { list ->
                    cached(list, namespace).firstOrNull { ListRules.same(it.contentUrl, url) }
                }
                // The server matches urls exactly, so a title keeps the spelling it was saved with.
                val change = ListChange(kind, added, item.copy(contentUrl = known?.contentUrl ?: url), account())
                write(namespace, listOf(change))
            }
            changed()
            exchange(emptySet())
        }
    }

    private fun write(namespace: String?, edits: List<ListChange>) {
        storeChanges(edits.fold(changes(namespace), ListRules::record), namespace)
        for (list in UserListKind.entries) {
            val before = cached(list, namespace)
            val after = ListRules.overlay(list, before, edits)
            if (after != before) store(list, after, namespace)
        }
    }

    /**
     * The bookmarks from before the account lists, taken in once per profile as a guest's edits:
     * they join the account the first time it can be reached.
     */
    private suspend fun adoptBookmarks(namespace: String?) {
        val done = key(ADOPTED, namespace)
        if (prefs.getBoolean(done, false)) return
        val generation = accountGeneration.get()
        val rows = runCatching { bookmarks(namespace) }.getOrNull() ?: return
        synchronized(guard) {
            if (generation != accountGeneration.get() || prefs.getBoolean(done, false)) return
            write(namespace, rows.asReversed().map { ListChange(UserListKind.FAVORITES, true, it) })
            prefs.edit().putBoolean(done, true).apply()
        }
        if (rows.isNotEmpty()) changed()
    }

    /** Reads the lists [asked] for, then tells the account what it has not heard. */
    private suspend fun exchange(asked: Set<UserListKind>): Boolean = network.withLock {
        withContext(Dispatchers.IO) { talk(asked) }
    }

    private suspend fun talk(asked: Set<UserListKind>): Boolean {
        val user = account() ?: return false
        val profile = profileStore.current()
        val namespace = profile?.localNamespace
        val generation = accountGeneration.get()
        val request = ProfileRequestScope(profile?.id)
        fun current() = generation == accountGeneration.get() &&
            profileStore.profileId() == profile?.id && account() == user

        adoptBookmarks(namespace)
        synchronized(guard) {
            if (!current()) return false
            val all = changes(namespace)
            val own = all.filter { it.account == null || it.account == user }
            if (own.size != all.size) storeChanges(own, namespace)
        }

        // A guest's edit is weighed against everything the account already says about the title.
        val wanted = if (changes(namespace).any { it.account == null }) UserListKind.entries else asked
        val held = mutableMapOf<UserListKind, List<UserListItem>>()
        for (kind in wanted) {
            when (val result = client.get(kind, request)) {
                is ApiResult.Ok -> held[kind] = result.body
                is ApiResult.Http -> if (result.code !in REFUSED) return stopped(result, namespace)
                is ApiResult.Network -> return stopped(result, namespace)
            }
        }
        synchronized(guard) {
            if (!current()) return false
            val open = ListRules.settle(changes(namespace), held, user)
            storeChanges(open, namespace)
            held.forEach { (kind, items) -> store(kind, ListRules.overlay(kind, items, open), namespace) }
        }
        if (held.isNotEmpty()) changed()

        val tried = mutableSetOf<ListChange>()
        while (current()) {
            val change = changes(namespace)
                .firstOrNull { it !in tried && it.account == user } ?: break
            tried += change
            val result = if (change.added) client.add(change.kind, change.item, request)
            else client.remove(change.kind, change.item.contentUrl.orEmpty(), request)
            when (result) {
                is ApiResult.Ok -> synchronized(guard) {
                    if (!current()) return false
                    storeChanges(changes(namespace) - change, namespace)
                }
                is ApiResult.Http -> if (result.code !in REFUSED) return stopped(result, namespace)
                is ApiResult.Network -> return stopped(result, namespace)
            }
        }
        return asked.all { it in held }
    }

    private fun stopped(result: ApiResult<*>, namespace: String?): Boolean {
        val wait = when {
            result is ApiResult.Http && result.code == 429 -> (result.retryAfterSec ?: 0) * 1000L
            result is ApiResult.Http && result.code < 500 -> return false
            else -> RETRY_MS
        }
        synchronized(guard) {
            if (changes(namespace).isEmpty()) return false
            retry?.cancel()
            retry = scope.launch {
                delay(wait.coerceAtLeast(MIN_RETRY_MS))
                exchange(emptySet())
            }
        }
        return false
    }

    private fun changed() = _revision.update { it + 1 }

    private fun cached(kind: UserListKind, namespace: String?): List<UserListItem> =
        read<UserListItem>(key(kind.slug, namespace), itemsType).filter { !it.contentUrl.isNullOrBlank() }

    private fun store(kind: UserListKind, items: List<UserListItem>, namespace: String?) {
        prefs.edit().putString(key(kind.slug, namespace), gson.toJson(items)).apply()
    }

    @Suppress("SENSELESS_COMPARISON")
    private fun changes(namespace: String?): List<ListChange> =
        read<ListChange>(key(CHANGES, namespace), changesType).filter { it.kind != null && it.item != null }

    private fun storeChanges(changes: List<ListChange>, namespace: String?) {
        prefs.edit().putString(key(CHANGES, namespace), gson.toJson(changes)).apply()
    }

    private fun <T> read(key: String, type: java.lang.reflect.Type): List<T> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching { gson.fromJson<List<T?>>(raw, type) }.getOrNull().orEmpty().filterNotNull()
    }

    private fun key(name: String, namespace: String?): String =
        namespace?.let { "profile_${it}__$name" } ?: name

    private companion object {
        const val FILE = "sozo_user_lists"
        const val CHANGES = "__changes"
        const val FOLDERS = "__folders"
        const val ADOPTED = "__bookmarks_adopted"
        const val SETTLE_MS = 500L
        const val FRESH_NS = 5 * 60 * 1_000_000_000L
        const val RETRY_MS = 60_000L
        const val MIN_RETRY_MS = 1_000L

        /** The server will say the same however often it is asked; the rest of the queue goes on. */
        val REFUSED = setOf(400, 409, 413, 422)
    }
}
