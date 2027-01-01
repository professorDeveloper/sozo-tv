package com.saikou.sozo_tv.data.repository

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.data.remote.device.ApiResult
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.remote.history.HistorySyncItem
import com.saikou.sozo_tv.data.remote.history.WatchHistorySyncClient
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import com.saikou.sozo_tv.data.extensions.ExtProvider
import com.saikou.sozo_tv.parser.sources.AnimeSources
import com.saikou.sozo_tv.parser.sources.ExtensionParser
import com.saikou.sozo_tv.domain.player.EpisodeMatch
import com.saikou.sozo_tv.domain.player.HistoryIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class WatchHistorySyncRepository internal constructor(
    private val prefs: android.content.SharedPreferences,
    private val client: WatchHistorySyncClient,
    private val local: WatchHistoryRepository,
    private val profileStore: ActiveProfileStore,
    private val gson: Gson = Gson(),
    /** The server sources this TV has, or null when they cannot be listed right now. */
    private val serverSources: suspend () -> List<ExtProvider>? = { emptyList() },
) {

    constructor(
        context: Context,
        client: WatchHistorySyncClient,
        local: WatchHistoryRepository,
        profileStore: ActiveProfileStore,
        gson: Gson = Gson(),
        serverSources: suspend () -> List<ExtProvider>?,
    ) : this(context.getSharedPreferences(FILE, Context.MODE_PRIVATE), client, local, profileStore, gson, serverSources)
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tombstoneType = object : TypeToken<Map<String, String>>() {}.type

    private fun key(value: String, namespace: String? = profileStore.namespace()): String =
        namespace?.let { "profile_${it}__$value" } ?: value

    val hasSynced: Boolean get() = prefs.getString(key(KEY_CURSOR), null) != null

    suspend fun sync(): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val captured = profileStore.snapshot()
            val revision = captured.revision
            val profile = captured.profile
            val namespace = profile?.localNamespace
            val storage = local.snapshot(namespace)
            fun scoped(value: String) = key(value, namespace)
            var cursor = prefs.getString(scoped(KEY_CURSOR), null)
            var complete = true
            val needsMigration = prefs.getInt(scoped(KEY_IDENTITY_VERSION), 0) < IDENTITY_VERSION
            val requestScope = com.saikou.sozo_tv.data.remote.profiles.ProfileRequestScope(profile?.id)
            // Pull retained tombstones before replaying old rows under a canonical name. A null
            // cursor omits tombstones on the API; epoch explicitly requests them during migration.
            if (needsMigration) {
                if (revision != profileStore.revision) return@withContext false
                when (val pull = client.sync(emptyList(), isoOf(0), requestScope)) {
                    is ApiResult.Ok -> {
                        if (revision != profileStore.revision) return@withContext false
                        complete = applyRemote(pull.body.items, storage, namespace)
                        cursor = pull.body.serverTime ?: cursor
                    }
                    else -> return@withContext false
                }
            }
            val tombstones = readTombstones(namespace)
            val remoteDeleted = readDeleted(namespace)
            val outgoing = buildList {
                val floor = if (needsMigration) 0L else prefs.getLong(scoped(KEY_PUSHED_AT), 0L)
                // The key has no season, so rows of two seasons can share one: the server keeps one
                // row per key, and that is the episode watched last.
                storage.getAllHistory().groupBy { it.syncKey() }.forEach { (key, rows) ->
                    val row = rows.maxBy { it.watchedAt }
                    if (key != null && row.watchedAt > floor && row.watchedAt > (remoteDeleted[key] ?: 0L) &&
                        HistoryIdentity.awaited(row.session) == null
                    ) add(row.toSyncItem())
                }
                tombstones.forEach { (key, deletedAt) ->
                    add(HistorySyncItem(provider = "", key = key, deletedAt = deletedAt, watchedAt = deletedAt))
                }
            }

            if (revision != profileStore.revision) return@withContext false
            when (val result = client.sync(outgoing, cursor, requestScope)) {
                is ApiResult.Ok -> {
                    // Sign-out/profile switch invalidates this response; retry from its old cursor later.
                    if (revision != profileStore.revision) return@withContext false
                    complete = applyRemote(result.body.items, storage, namespace) && complete
                    prefs.edit()
                        .apply {
                            // Otherwise the rows left out would never be sent again.
                            if (complete) {
                                putString(scoped(KEY_CURSOR), result.body.serverTime ?: cursor)
                                putInt(scoped(KEY_IDENTITY_VERSION), IDENTITY_VERSION)
                            }
                        }
                        .putLong(scoped(KEY_PUSHED_AT), outgoing.maxOfOrNull { parseIso(it.watchedAt) } ?: prefs.getLong(scoped(KEY_PUSHED_AT), 0L))
                        .remove(scoped(KEY_TOMBSTONES))
                        .apply()
                    true
                }
                else -> false
            }
        }
    }

    /** [after]: a row still being written, which this sync is meant to send. */
    fun syncAsync(after: Job? = null): Job = scope.launch {
        after?.join()
        runCatching { sync() }
    }

    suspend fun rememberDeleted(entity: WatchHistoryEntity) {
        val namespace = profileStore.namespace()
        val keys = entity.syncKeys()
        if (keys.isEmpty()) return
        mutex.withLock {
            val now = nowIso()
            writeTombstones(readTombstones(namespace) + keys.associateWith { now }, namespace)
        }
    }

    suspend fun rememberClearedAll() {
        val namespace = profileStore.namespace()
        val keys = local.snapshot(namespace).getAllHistory().flatMap { it.syncKeys() }
        if (keys.isEmpty()) return
        mutex.withLock {
            val now = nowIso()
            writeTombstones(readTombstones(namespace) + keys.associateWith { now }, namespace)
        }
    }

    fun clear() = prefs.edit().clear().apply()

    /**
     * Sign-out. The sync state AND the local rows belong to the account that is leaving: rows left
     * in Room were pushed into the next account on its first sync. Runs on this repository's own
     * scope because sign-out relaunches the task and tears down the caller's ViewModel.
     */
    fun forgetAccount(): Job {
        val storage = local.snapshot(profileStore.namespace())
        clear()
        return scope.launch {
            mutex.withLock { runCatching { storage.clearAllHistory() } }
        }
    }

    /** @return false when some rows have to be asked for again, because the sources could not be listed. */
    private suspend fun applyRemote(items: List<HistorySyncItem>, storage: WatchHistoryRepository, namespace: String?): Boolean {
        val deleted = readDeleted(namespace).toMutableMap()
        // Local pending deletes also block an old live alias until the server acknowledges them.
        readTombstones(namespace).forEach { (legacy, at) ->
            val key = HistoryIdentity.canonicalKey(legacy)
            deleted[key] = maxOf(deleted[key] ?: 0L, parseIso(at))
        }
        // Delete before processing live rows, and retain the deletion watermark across later pulls.
        for (item in items.filter { it.deletedAt != null }) {
            val key = item.key?.let(HistoryIdentity::canonicalKey) ?: continue
            val at = parseIso(item.deletedAt)
            // Applied before, or this TV's own delete coming back: a row still here is another season's.
            if (at <= (deleted[key] ?: 0L)) continue
            deleted[key] = at
            val rows = storage.getAllHistory().filter {
                it.syncKey() == key && it.watchedAt <= at && EpisodeMatch.sameEpisode(it.label(), item.label())
            }
            if (EpisodeMatch.allSame(rows.map { it.label() })) rows.forEach { storage.removeHistory(it.session) }
        }
        val sources = SourceList()
        var complete = true
        for (item in items.filter { it.deletedAt == null }) {
            val key = item.key?.let(HistoryIdentity::canonicalKey) ?: continue
            if (parseIso(item.watchedAt) <= (deleted[key] ?: -1L)) continue
            val session = item.session()
            val matches = storage.getAllHistory().filter { it.syncKey() == key }.let { rows ->
                rows.filter { it.session == session }
                    .ifEmpty { rows.filter { EpisodeMatch.sameEpisode(it.label(), item.label()) } }
            }
            if (matches.isNotEmpty()) {
                // Nothing says which of two seasons' episodes this is about; guessing would move the other's.
                if (!EpisodeMatch.allSame(matches.map { it.label() })) continue
                val existing = matches.maxBy { it.watchedAt }
                if (item.watchedAtMillis() > existing.watchedAt) storage.addHistory(existing.copy(
                    lastPosition = item.positionMs,
                    totalDuration = if (item.durationMs > 0) item.durationMs else existing.totalDuration,
                    watchedAt = item.watchedAtMillis(),
                ))
                continue
            }
            val restored = if (session != null) item.toEntity(session) else {
                if (':' in item.provider || item.provider.isBlank()) continue
                val known = sources.get()
                if (known == null) complete = false
                known?.firstOrNull { it.id == "sv:${item.provider}" }?.let { item.watchedElsewhere(it) }
            } ?: continue
            if (restored.syncKey() == key && storage.getWatchHistoryById(restored.session) == null)
                storage.addHistory(restored)
        }
        val bounded = deleted.entries.sortedByDescending { it.value }.take(300).associate { it.toPair() }
        prefs.edit().putString(key(KEY_REMOTE_DELETED, namespace), gson.toJson(bounded)).apply()
        return complete
    }

    /** Listed at most once a pull, and only for a row that needs it. */
    private inner class SourceList {
        private var asked = false
        private var list: List<ExtProvider>? = null
        suspend fun get(): List<ExtProvider>? {
            if (!asked) list = serverSources()
            asked = true
            return list
        }
    }

    private fun HistorySyncItem.session(): String? = (extra?.get(EXTRA_SESSION) as? String)
        ?.let { HistoryIdentity.currentSession(it, extra["categoryid"] as? String) }

    private fun HistorySyncItem.label(): String? =
        episodeLabel ?: (extra?.get("title") as? String)?.let(::savedLabel)

    private fun WatchHistoryEntity.label(): String? = episodeLabel ?: savedLabel(title)

    /** Older rows have the source's label only inside the title: "Pilot — Episode 1". */
    private fun savedLabel(title: String): String? = title.substringBeforeLast(" — ", "").ifEmpty { null }

    /**
     * A row the phone wrote about a title of [source]. The episode's reference is not in it, so the
     * row waits for one until the title is opened; a film is named by its page and needs none.
     */
    private fun HistorySyncItem.watchedElsewhere(source: ExtProvider): WatchHistoryEntity? {
        // Set only for what was read, not watched.
        if (extra?.get("mediaType") != null) return null
        val url = (contentUrl ?: contentId)?.takeIf { it.isNotBlank() } ?: return null
        val link = ExtensionParser.encodeLink(source.id, url)
        val name = title.orEmpty()
        val number = (episodeNumber ?: episodeIndex).takeIf { isSerial }
        val label = episodeLabel?.takeIf { isSerial && it.isNotBlank() }
        val position = (episodeIndex ?: ((number ?: 1) - 1)).coerceAtLeast(0)
        return WatchHistoryEntity(
            session = if (isSerial) HistoryIdentity.awaitedSession(source.id, url, number, label)
                else ExtensionParser.encodeLink(source.id, HistoryIdentity.filmReference(url)),
            title = label ?: name,
            mediaName = name,
            image = thumbnail.orEmpty(),
            categoryProperty = null,
            categoryid = link,
            country = null,
            description = null,
            language = null,
            rating = null,
            page = position / ExtensionParser.EPISODE_PAGE_SIZE + 1,
            release_year = null,
            videoUrl = "",
            totalDuration = durationMs,
            lastPosition = positionMs,
            watchedAt = watchedAtMillis(),
            imdbID = link,
            epIndex = position % ExtensionParser.EPISODE_PAGE_SIZE,
            currentQualityIndex = 0,
            isAnime = source.category == "anime",
            isSeries = isSerial,
            source = AnimeSources.EXTENSION,
            currentSourceName = source.name,
            providerId = source.id,
            episodeNumber = number,
            episodeLabel = label,
        )
    }

    private fun readDeleted(namespace: String?): Map<String, Long> {
        val raw = prefs.getString(key(KEY_REMOTE_DELETED, namespace), null) ?: return emptyMap()
        val type = object : TypeToken<Map<String, Long>>() {}.type
        return runCatching { gson.fromJson<Map<String, Long>>(raw, type) }.getOrNull().orEmpty()
    }

    private fun readTombstones(namespace: String?): Map<String, String> {
        val raw = prefs.getString(key(KEY_TOMBSTONES, namespace), null) ?: return emptyMap()
        return runCatching { gson.fromJson<Map<String, String>>(raw, tombstoneType) }
            .getOrNull() ?: emptyMap()
    }

    private fun writeTombstones(all: Map<String, String>, namespace: String?) {
        prefs.edit().putString(key(KEY_TOMBSTONES, namespace), gson.toJson(all)).apply()
    }

    private fun WatchHistoryEntity.toSyncItem(): HistorySyncItem {
        val content = syncContent()
        // Rows from before [isSeries] was kept say "film" of everything; those stay this TV's own.
        val portable = content.migrated &&
            (isSeries || HistoryIdentity.filmUrl(session.substringAfter('\u0001')) != null)
        return HistorySyncItem(
            provider = content.provider,
            contentId = content.content,
            contentUrl = if (content.migrated) content.content else videoUrl,
            title = mediaName.ifBlank { title },
            thumbnail = image,
            isSerial = isSeries,
            episodeIndex = listPosition()?.minus(1)?.takeIf { isSeries },
            episodeNumber = syncNumber().takeIf { isSeries },
            episodeLabel = label().takeIf { isSeries },
            positionMs = lastPosition,
            durationMs = totalDuration,
            watchedAt = isoOf(watchedAt),
            // The phone takes a row with anything of its own in here for one it cannot open.
            extra = if (portable) null else wholeRow(),
        )
    }

    private fun WatchHistoryEntity.wholeRow(): Map<String, Any?> = mapOf(
        EXTRA_SESSION to session,
        "title" to title,
        "mediaName" to mediaName,
        "image" to image,
        "categoryProperty" to categoryProperty,
        "categoryid" to categoryid,
        "country" to country,
        "description" to description,
        "language" to language,
        "rating" to rating,
        "page" to page,
        "release_year" to release_year,
        "videoUrl" to videoUrl,
        "isEpisode" to isEpisode,
        "imdbID" to imdbID,
        "epIndex" to epIndex,
        "currentQualityIndex" to currentQualityIndex,
        "isAnime" to isAnime,
        "isSeries" to isSeries,
        "source" to source,
        "currentSourceName" to currentSourceName,
        "providerId" to providerId,
    )

    private fun HistorySyncItem.toEntity(session: String): WatchHistoryEntity? {
        val e = extra ?: return null
        fun str(k: String) = e[k] as? String
        fun num(k: String) = (e[k] as? Number)
        return WatchHistoryEntity(
            session = session,
            title = str("title") ?: title.orEmpty(),
            mediaName = str("mediaName") ?: title.orEmpty(),
            image = str("image") ?: thumbnail.orEmpty(),
            categoryProperty = str("categoryProperty"),
            categoryid = str("categoryid") ?: contentId,
            country = str("country"),
            description = str("description"),
            language = str("language"),
            rating = num("rating")?.toDouble(),
            page = num("page")?.toInt(),
            release_year = str("release_year"),
            videoUrl = str("videoUrl") ?: contentUrl.orEmpty(),
            totalDuration = durationMs,
            lastPosition = positionMs,
            watchedAt = watchedAtMillis(),
            isEpisode = e["isEpisode"] as? Boolean ?: true,
            imdbID = str("imdbID") ?: "-1",
            epIndex = num("epIndex")?.toInt() ?: -1,
            currentQualityIndex = num("currentQualityIndex")?.toInt() ?: -1,
            isAnime = e["isAnime"] as? Boolean ?: true,
            isSeries = e["isSeries"] as? Boolean ?: false,
            source = str("source").orEmpty(),
            currentSourceName = str("currentSourceName").orEmpty(),
            providerId = str("providerId").orEmpty(),
            episodeLabel = episodeLabel,
        )
    }

    private fun HistorySyncItem.watchedAtMillis(): Long =
        parseIso(watchedAt).takeIf { it > 0 } ?: System.currentTimeMillis()

    private fun WatchHistoryEntity.syncProvider(): String =
        providerId.ifBlank { source.ifBlank { currentSourceName } }.trim()

    /**
     * 1-based place in the whole series. [WatchHistoryEntity.epIndex] is relative to its 100-episode
     * part, so episode 1 and episode 101 shared a key and overwrote each other.
     */
    private fun WatchHistoryEntity.listPosition(): Int? {
        if (epIndex < 0) return null
        val part = (page ?: 1).coerceAtLeast(1)
        return (part - 1) * ExtensionParser.EPISODE_PAGE_SIZE + epIndex + 1
    }

    /** The phone's number where the row has it, so both apps write one key; else the place in the list. */
    private fun WatchHistoryEntity.syncNumber(): Int? = episodeNumber ?: listPosition()

    private fun WatchHistoryEntity.syncContent() = HistoryIdentity.content(syncProvider(),
        categoryid?.takeIf { it.isNotBlank() } ?: videoUrl)

    private fun WatchHistoryEntity.syncKey(): String? = HistoryIdentity.key(syncProvider(),
        categoryid?.takeIf { it.isNotBlank() } ?: videoUrl, isSeries, syncNumber())

    private fun WatchHistoryEntity.syncKeys(): Set<String> = setOfNotNull(syncKey(),
        HistoryIdentity.legacyKey(syncProvider(), categoryid?.takeIf { it.isNotBlank() } ?: videoUrl,
            isSeries, syncNumber()))

    private companion object {
        const val FILE = "sozo_history_sync"
        const val KEY_CURSOR = "cursor"
        const val KEY_PUSHED_AT = "pushed_at"
        const val KEY_TOMBSTONES = "tombstones"
        const val EXTRA_SESSION = "session"
        const val KEY_IDENTITY_VERSION = "identity_version"
        const val KEY_REMOTE_DELETED = "remote_deleted"
        /** Raised when rows already pulled would be read differently: everything is pulled once more. */
        const val IDENTITY_VERSION = 2

        private fun formatter() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }

        fun nowIso(): String = formatter().format(Date())
        fun isoOf(millis: Long): String = formatter().format(Date(millis))
        fun parseIso(value: String?): Long =
            value?.let { runCatching { formatter().parse(it)?.time }.getOrNull() } ?: 0L
    }
}
