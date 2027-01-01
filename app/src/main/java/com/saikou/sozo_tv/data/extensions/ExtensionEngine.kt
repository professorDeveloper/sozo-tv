package com.saikou.sozo_tv.data.extensions

import android.content.Context
import android.util.Log
import com.saikou.sozo_tv.app.MyApp
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import com.saikou.sozo_tv.engine.aniyomi.AniyomiHost
import com.saikou.sozo_tv.engine.aniyomi.AniyomiRepoManager
import com.saikou.sozo_tv.engine.cloudstream.PluginHost
import com.saikou.sozo_tv.engine.cloudstream.RepoManager
import com.saikou.sozo_tv.engine.server.ServerHost
import com.saikou.sozo_tv.parser.sources.AnimeSources
import com.saikou.sozo_tv.utils.LocalData
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ExtensionEngine(private val appContext: Context = MyApp.context) {

    private val TAG = "ExtensionEngine"

    private val aniyomiHost by lazy { AniyomiHost(appContext) }
    private val aniyomiRepos by lazy { AniyomiRepoManager(appContext, aniyomiHost) }
    private val csHost by lazy { PluginHost(appContext) }
    private val csRepos by lazy { RepoManager(appContext, csHost) }
    private val serverHost by lazy { ServerHost(appContext) }

    private val backends: Map<String, ExtBackend> by lazy {
        mapOf(
            ExtGroup.ANIYOMI to AniyomiBackend(aniyomiHost, aniyomiRepos),
            ExtGroup.CLOUDSTREAM to CloudStreamBackend(csHost, csRepos),
            ExtGroup.SERVER to ServerBackend(serverHost),
        )
    }

    private val prefs by lazy { appContext.getSharedPreferences("ext_engine", Context.MODE_PRIVATE) }
    private val KEY_DEFAULTS_DONE = "defaults_installed"

    // First-launch repo installation must survive the splash finishing — see installDefaultsAsync.
    private val installScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Only real content is kept, so a transient or empty answer can still be retried.
    private val homes = SharedFetch<ExtHome>(installScope) { it.banner.isNotEmpty() || it.sections.isNotEmpty() }
    private val genreLists = SharedFetch<List<ExtGenre>>(installScope) { it.isNotEmpty() }
    private val recentDetails = RecentDetails()

    /** Applied to what [load] returns, so every screen sees the same list of a title. */
    val voices by lazy { EpisodeVoices(appContext.getSharedPreferences("episode_voices", Context.MODE_PRIVATE)) }

    @Volatile private var defaultsInstall: Deferred<Unit>? = null

    fun getActiveGroup(): String = prefs.getString(KEY_GROUP, ExtGroup.ANIYOMI) ?: ExtGroup.ANIYOMI

    fun getActiveProvider(): String? = prefs.getString(KEY_PROVIDER, null)?.ifEmpty { null }

    fun setActiveProvider(id: String, group: String, name: String? = null) {
        prefs.edit()
            .putString(KEY_PROVIDER, id)
            .putString(KEY_GROUP, group)
            .putString(KEY_PROVIDER_NAME, name?.ifEmpty { null } ?: deriveName(id))
            .apply()
        // The episode screen and player still read the legacy source key, and only a manual pick
        // used to write it — so a source activated automatically on first launch left a fresh
        // install at "no source, go install one". Every activation goes through here.
        PreferenceManager().putString(LocalData.SOURCE, AnimeSources.EXTENSION)
        // Switching source invalidates what Home was built from.
        homes.forget()
        genreLists.forget()
    }

    /** Human-readable name of the active provider (e.g. "AnimeOnsen"), not the sentinel. */
    fun getActiveProviderName(): String? {
        prefs.getString(KEY_PROVIDER_NAME, null)?.ifEmpty { null }?.let { return it }
        return getActiveProvider()?.let { deriveName(it) }
    }

    /** What the viewer knows [id] as, active or not. */
    suspend fun providerName(id: String): String {
        if (id == getActiveProvider()) getActiveProviderName()?.let { return it }
        val listed = runCatching { providers(groupForProvider(id)) }.getOrDefault(emptyList())
        return listed.firstOrNull { it.id == id }?.name?.ifBlank { null } ?: deriveName(id)
    }

    private fun deriveName(id: String): String = id.substringAfter(':', id)

    private fun providerFor(id: String?): String? = id?.ifEmpty { null } ?: getActiveProvider()

    private fun groupForProvider(provider: String): String = when {
        provider.startsWith("an:") -> ExtGroup.ANIYOMI
        provider.startsWith("cs:") -> ExtGroup.CLOUDSTREAM
        provider.startsWith("sv:") -> ExtGroup.SERVER
        else -> ExtGroup.CLOUDSTREAM
    }

    private fun backendForProvider(provider: String): ExtBackend? = backends[groupForProvider(provider)]

    private fun backendForGroup(group: String): ExtBackend? = backends[group]

    suspend fun ensureLoaded(group: String) = withContext(Dispatchers.IO) {
        backendForGroup(group)?.ensureLoaded()
        Unit
    }

    /**
     * First-launch setup: install the curated default repos for [groups] that aren't already
     * present, then activate the first available provider if none is active yet. Idempotent —
     * a no-op once the defaults are installed and a source is active. [progress] reports
     * (repo name, current, total) while a repo downloads.
     */
    suspend fun ensureDefaultsInstalled(
        groups: List<String> = listOf(ExtGroup.SERVER, ExtGroup.ANIYOMI, ExtGroup.CLOUDSTREAM),
        progress: ((name: String, current: Int, total: Int) -> Unit)? = null,
    ): Unit = withContext(Dispatchers.IO) {
        // Activate a source as early as possible so Home has content instantly. Our own server
        // catalog (SERVER) needs no repo download — it comes straight from /contents/providers —
        // so trying it first gives a working Home immediately (like soplay), before the heavier
        // CloudStream/Aniyomi repos finish installing.
        if (getActiveProvider() == null) {
            groups.firstNotNullOfOrNull { group ->
                runCatching { providers(group).firstOrNull() }.getOrNull()
            }?.let { setActiveProvider(it.id, it.group, it.name) }
        }
        // Install the curated default repos for any repo-backed group missing them. SERVER has
        // no repos (empty ShortcodeRegistry entries) so it's a no-op there.
        var allInstalled = true
        for (group in groups) {
            val installed = runCatching { listRepos(group).map { it.url }.toSet() }
                .getOrDefault(emptySet())
            ShortcodeRegistry.entries(group)
                .filter { it.url !in installed }
                .forEach { entry ->
                    runCatching {
                        addRepo(group, entry.url) { c, t -> progress?.invoke(entry.name, c, t) }
                    }.onFailure {
                        allInstalled = false
                        Log.e(TAG, "default repo ${entry.name} (${entry.url}) failed: ${it.message}")
                    }.onSuccess { sources ->
                        // A repo that returns without throwing but adds no selectable source is
                        // not installed in any sense the user can see. Marking the defaults done
                        // on that basis is what stopped the app ever trying them again.
                        if (sources <= 0) {
                            allInstalled = false
                            Log.e(TAG, "default repo ${entry.name} (${entry.url}) added no sources")
                        }
                    }
                }
        }
        if (allInstalled) prefs.edit().putBoolean(KEY_DEFAULTS_DONE, true).apply()
        // Fallback: if the server was unreachable, activate the first provider that did install.
        if (getActiveProvider() == null) {
            groups.firstNotNullOfOrNull { group ->
                runCatching { providers(group).firstOrNull() }.getOrNull()
            }?.let { setActiveProvider(it.id, it.group, it.name) }
        }
    }

    /**
     * Start — or join — the single first-launch installation, running on a scope that outlives
     * whatever screen kicked it off. Each HTTP call inside [ensureDefaultsInstalled] is capped,
     * but the aggregate (3 groups x N repos x M plugins) runs for minutes on a slow link, so no
     * UI may block on the whole of it. Await the returned [Deferred] with a timeout: abandoning
     * the await leaves the installation running instead of cancelling it.
     */
    fun installDefaultsAsync(progress: ((String, Int, Int) -> Unit)? = null): Deferred<Unit> =
        defaultsInstall ?: synchronized(this) {
            defaultsInstall ?: installScope
                .async { ensureDefaultsInstalled(progress = progress) }
                .also { defaultsInstall = it }
        }

    /** See [ExtBackend.retryMissing]. Waits until the viewer has had Home to themselves for a while. */
    fun retryMissingAsync() {
        installScope.launch {
            delay(RETRY_AFTER_MS)
            backendForGroup(ExtGroup.CLOUDSTREAM)?.run { ensureLoaded(); retryMissing() }
        }
    }

    /** True once a source has been picked — used to decide whether first-launch setup is needed. */
    fun hasActiveProvider(): Boolean = getActiveProvider() != null

    /**
     * True once every curated default repo has actually installed. Distinct from
     * [hasActiveProvider]: our own SERVER catalogue activates a provider within a second,
     * long before the CloudStream/Aniyomi repos finish downloading, so an active source is
     * no evidence that the rest ever landed.
     */
    fun defaultsInstalled(): Boolean = prefs.getBoolean(KEY_DEFAULTS_DONE, false)

    suspend fun providers(group: String): List<ExtProvider> = withContext(Dispatchers.IO) {
        val b = backendForGroup(group) ?: return@withContext emptyList()
        b.ensureLoaded()
        val all = ExtParser.providers(b.providersJson())
        if (nsfwAllowed()) all else all.filterNot { it.nsfw }
    }

    /** Whether a provider with exactly this id is installed and selectable on this TV. */
    suspend fun hasProvider(id: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { providers(groupForProvider(id)).any { it.id == id } }.getOrDefault(false)
    }

    private fun nsfwAllowed(): Boolean =
        runCatching { PreferenceManager().isNsfwEnabled() }.getOrDefault(false)

    suspend fun listRepos(group: String): List<ExtRepo> = withContext(Dispatchers.IO) {
        val b = backendForGroup(group) ?: return@withContext emptyList()
        ExtParser.repos(b.listReposJson())
    }

    /**
     * Plugins of [group] that failed to load this session, name -> one-line reason.
     *
     * Read after [providers], which is the call that loads them: a failed plugin contributes no
     * row to that list, so this is the only thing that names it.
     */
    fun loadErrors(group: String): Map<String, String> =
        backendForGroup(group)?.let { ExtParser.loadErrors(it.loadErrorsJson()) } ?: emptyMap()

    /**
     * Installs a repo and answers with the number of SELECTABLE SOURCES it added.
     *
     * It used to answer with the plugin count, which is not the same number: a CloudStream
     * plugin that downloads but registers no provider — every plugin in the repo, while the
     * classes they link against were missing — counted as a success, so a repo that put
     * nothing at all in the list was indistinguishable from one that worked.
     */
    suspend fun addRepo(group: String, url: String, progress: ((Int, Int) -> Unit)? = null): Int =
        withContext(Dispatchers.IO) {
            recentDetails.forget()
            val b = backendForGroup(group) ?: return@withContext 0
            val result = b.addRepo(url, progress)
            result.optJSONArray("providers")?.length()
                ?: result.optInt("sourceCount", result.optInt("pluginCount", 0))
        }

    suspend fun removeRepo(group: String, url: String) = withContext(Dispatchers.IO) {
        recentDetails.forget()
        backendForGroup(group)?.removeRepo(url)
        Unit
    }

    /** Updates one engine's repos. Only the tab the user is looking at is touched. */
    suspend fun checkUpdates(
        group: String,
        progress: ((Int, Int) -> Unit)? = null,
    ): Int = withContext(Dispatchers.IO) {
        recentDetails.forget()
        backendForGroup(group)?.checkUpdates(progress)?.optInt("count", 0) ?: 0
    }

    // The home screen fires banner + categories (+ genres) loads at once, each of which
    // calls home(). Without deduping, that's 2-3 independent getMainPage fetches that can
    // disagree (one empty, one not → blank banner / flaky first load). So they share one, and
    // the last non-empty result is kept.
    suspend fun home(provider: String? = null, page: Int = 1): ExtHome? = withContext(Dispatchers.IO) {
        val p = providerFor(provider) ?: return@withContext null
        val b = backendForProvider(p) ?: return@withContext null
        homes.get("$p:$page") {
            b.ensureLoaded()
            // Cap the fetch: a provider whose getMainPage hangs (e.g. an auth/region-gated
            // mirror like NetMirror's Hotstar) would otherwise freeze the home forever. On
            // timeout, fall back to empty so the UI shows an error/Retry instead of hanging.
            withTimeoutOrNull(HOME_TIMEOUT_MS) {
                ExtParser.home(b.getMainPageJson(p, page))
            } ?: ExtHome(p, emptyList(), emptyList())
        }
    }

    suspend fun section(provider: String?, slug: String, page: Int = 1): ExtPage? =
        withContext(Dispatchers.IO) {
            val p = providerFor(provider) ?: return@withContext null
            val b = backendForProvider(p) ?: return@withContext null
            b.ensureLoaded()
            ExtParser.page(b.getSectionJson(p, slug, page))
        }

    suspend fun genres(provider: String? = null): List<ExtGenre> = withContext(Dispatchers.IO) {
        val p = providerFor(provider) ?: return@withContext emptyList()
        val b = backendForProvider(p) ?: return@withContext emptyList()
        genreLists.get(p) {
            b.ensureLoaded()
            ExtParser.genres(b.getGenresJson(p))
        }
    }

    /**
     * Asks for what Home shows while the intro plays, instead of after it. Only from our own
     * catalogue: a plugin keeps the activity it is loaded with, and the intro's is about to close.
     */
    fun warmHomeAsync() {
        installScope.launch { ExtensionContentRegistry.warm() }
        if (getActiveProvider()?.let(::groupForProvider) != ExtGroup.SERVER) return
        installScope.launch { runCatching { home() } }
        installScope.launch { runCatching { genres() } }
    }

    suspend fun search(provider: String?, query: String): ExtPage? = withContext(Dispatchers.IO) {
        val p = providerFor(provider) ?: return@withContext null
        val b = backendForProvider(p) ?: return@withContext null
        b.ensureLoaded()
        ExtParser.page(b.searchJson(p, query))
    }

    /**
     * "All sources", emitted INCREMENTALLY: one item per provider, the moment
     * that provider answers.
     *
     * The previous version awaited every provider before returning anything, so
     * a single dead mirror held the whole screen blank for the full timeout even
     * when eight sources had already replied in under a second. On a TV, where
     * there is no spinner worth watching and no way to peek at partial results,
     * that reads as "search is broken".
     *
     * Four bounds, all load-bearing — a CloudStream repo alone can install
     * dozens of providers:
     *   - [maxProviders] is an optional caller limit; by default every installed source is queried;
     *   - [concurrency] caps how many run AT ONCE. The old fan-out launched all
     *     twelve together, and each one may dex-load an extension APK; on a
     *     low-end box that is a thundering herd that slows every leg down;
     *   - [perProviderTimeoutMs] caps each leg independently, so one stalled
     *     source costs its own slot and nothing else;
     *   - cancelling the flow stops scheduling further work.
     *
     * The active provider is queried FIRST so its hits arrive first — that is
     * the source the user already chose.
     *
     * Every leg reports a [SearchLegStatus] rather than being silently dropped.
     * "This source is down" and "no match here" look identical to a user
     * otherwise, and only one of them is worth retrying.
     */
    fun searchAllFlow(
        query: String,
        maxProviders: Int = MAX_GLOBAL_PROVIDERS,
        concurrency: Int = GLOBAL_SEARCH_CONCURRENCY,
        perProviderTimeoutMs: Long = GLOBAL_SEARCH_TIMEOUT_MS,
    ): Flow<SearchLeg> = channelFlow {
        val q = query.trim()
        if (q.isEmpty()) return@channelFlow

        val active = getActiveProvider()
        val available = listOf(ExtGroup.SERVER, ExtGroup.ANIYOMI, ExtGroup.CLOUDSTREAM)
            .flatMap { g -> runCatching { providers(g) }.getOrDefault(emptyList()) }
        val candidates = searchCandidates(available, active, maxProviders)

        if (candidates.isEmpty()) return@channelFlow

        val next = AtomicInteger(0)
        val workers = minOf(concurrency, candidates.size).coerceAtLeast(1)

        coroutineScope {
            repeat(workers) {
                launch(Dispatchers.IO) {
                    while (isActive) {
                        val i = next.getAndIncrement()
                        if (i >= candidates.size) return@launch
                        send(searchOne(candidates[i], q, perProviderTimeoutMs))
                    }
                }
            }
        }
    }

    private suspend fun searchOne(
        provider: ExtProvider,
        query: String,
        timeoutMs: Long,
    ): SearchLeg = try {
        val items = withTimeoutOrNull(timeoutMs) {
            search(provider.id, query)?.items.orEmpty()
        }
        when {
            items == null -> SearchLeg(provider, emptyList(), SearchLegStatus.TIMEOUT)
            items.isEmpty() -> SearchLeg(provider, emptyList(), SearchLegStatus.EMPTY)
            else -> SearchLeg(provider, items, SearchLegStatus.OK)
        }
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        Log.w("ExtensionEngine", "search failed on ${provider.id}: ${t.message}")
        SearchLeg(provider, emptyList(), SearchLegStatus.ERROR)
    }

    suspend fun searchAll(
        query: String,
        maxProviders: Int = MAX_GLOBAL_PROVIDERS,
        perProviderTimeoutMs: Long = GLOBAL_SEARCH_TIMEOUT_MS,
    ): List<ExtCard> {
        val seen = HashSet<String>()
        return searchAllFlow(query, maxProviders, perProviderTimeoutMs = perProviderTimeoutMs)
            .toList()
            .flatMap { it.items }
            .filter { seen.add("${it.provider}|${it.contentUrl}") }
    }

    suspend fun load(provider: String, url: String): ExtDetail? =
        loadWhole(provider, url)?.let { voices.applyTo(it, provider, url) }

    /**
     * Bounded like home() and searchOne(), which this was the only catalog call not to be. A
     * dead host held the detail screen on its spinner until the user gave up on it.
     */
    private suspend fun loadWhole(provider: String, url: String): ExtDetail? = withContext(Dispatchers.IO) {
        recentDetails.get(provider, url)?.let { return@withContext it }
        val started = System.currentTimeMillis()
        val detail = withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
            val b = backendForProvider(provider) ?: return@withTimeoutOrNull null
            b.ensureLoaded()
            ExtParser.detail(b.loadJson(provider, url))
        }
        // A null here reads the same to the caller whether the source has no
        // such title or the load simply ran out of time — and the screen says
        // "could not load" either way. The elapsed time is what tells them
        // apart in a bug report.
        if (detail == null) {
            val ms = System.currentTimeMillis() - started
            Log.w(
                "ExtensionEngine",
                "detail load returned nothing after ${ms}ms " +
                    "(timeout=${DETAIL_TIMEOUT_MS}ms) provider=$provider url=$url",
            )
        } else {
            recentDetails.keep(provider, url, detail)
        }
        detail
    }

    suspend fun loadLinks(provider: String, mediaRef: String): ExtMedia = withContext(Dispatchers.IO) {
        val b = backendForProvider(provider)
            ?: return@withContext ExtMedia(null, null, emptyMap(), emptyList(), emptyList())
        b.ensureLoaded()
        var playable = false
        try {
            ExtParser.media(b.loadLinksJson(provider, mediaRef)).also { playable = it.sources.isNotEmpty() }
        } finally {
            // The reference may be one the source no longer knows: trying again starts from its page.
            if (!playable) recentDetails.forget()
        }
    }

    /** What another device can resolve in place of [mediaRef]: a film's reference here is this TV's own. */
    fun sharedReference(provider: String, mediaRef: String): String =
        if (groupForProvider(provider) == ExtGroup.SERVER) serverHost.serverReference(provider, mediaRef) else mediaRef

    suspend fun aniyomiConfigurable(provider: String): ConfigurableAnimeSource? =
        withContext(Dispatchers.IO) {
            recentDetails.forget() // the source's own settings are about to change
            aniyomiRepos.ensureLoaded()
            aniyomiHost.configurable(provider.removePrefix("an:"))
        }

    companion object {
        private const val KEY_GROUP = "active_group"
        private const val KEY_PROVIDER = "active_provider"
        private const val KEY_PROVIDER_NAME = "active_provider_name"
        private const val HOME_TIMEOUT_MS = 25_000L
        private const val RETRY_AFTER_MS = 15_000L

        // 45s, not 20s: a long-running series is one page with a thousand
        // episodes on it, and parsing that on a TV box legitimately takes
        // longer than a season of twelve. One Piece and Slime failed on
        // AnimeKai for no reason other than this ceiling, while the same
        // titles loaded on the phone.
        const val DETAIL_TIMEOUT_MS = 45_000L

        private const val MAX_GLOBAL_PROVIDERS = Int.MAX_VALUE

        private const val GLOBAL_SEARCH_CONCURRENCY = 4

        private const val GLOBAL_SEARCH_TIMEOUT_MS = 40_000L

        val shared: ExtensionEngine by lazy { ExtensionEngine() }
    }
}
