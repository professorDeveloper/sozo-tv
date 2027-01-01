package com.saikou.sozo_tv.presentation.viewmodel

import android.util.Log
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MimeTypes
import com.saikou.sozo_tv.aniskip.AniSkip
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.data.model.SubTitle
import com.saikou.sozo_tv.data.model.VodMovieResponse
import com.saikou.sozo_tv.data.repository.WatchHistorySyncRepository
import com.saikou.sozo_tv.domain.player.RecoveryLadder
import com.saikou.sozo_tv.domain.player.SourceReason
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import com.saikou.sozo_tv.parser.models.EpisodeData
import com.saikou.sozo_tv.parser.models.ShowResponse
import com.saikou.sozo_tv.parser.models.VideoOption
import com.saikou.sozo_tv.parser.sources.ExtensionParser
import com.saikou.sozo_tv.parser.sources.AnimeSources
import com.saikou.sozo_tv.parser.sources.SourceManager
import com.saikou.sozo_tv.utils.Resource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

class PlayAnimeViewModel(
    private val watchHistoryRepository: WatchHistoryRepository,
    private val historySync: WatchHistorySyncRepository,
) : ViewModel() {

    companion object {
        private const val TAG = "PlayAnimeViewModel"
    }

    private val torrentEngine by lazy {
        com.saikou.sozo_tv.engine.torrent.TorrentEngine(com.saikou.sozo_tv.app.MyApp.context)
    }
    private var torrentHash: String? = null
    private var requestedEpisodeNumber: Int? = null
    override fun onCleared() {
        torrentHash?.let { hash ->
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { torrentEngine.drop(hash) }
        }
        super.onCleared()
    }

    var contentIsSeries: Boolean? = null
    var contentIsAnime: Boolean? = null
    var contentYear: Int? = null
    private val playbackPreferences by lazy {
        com.saikou.sozo_tv.app.MyApp.context.getSharedPreferences("playback_quality", android.content.Context.MODE_PRIVATE)
    }

    val timeStamps = MutableLiveData<List<AniSkip.Stamp>?>()
    private val timeStampsMap: MutableMap<Int, List<AniSkip.Stamp>?> = mutableMapOf()

    private var episodeJob: Job? = null
    private var qualityJob: Job? = null
    private var stampsJob: Job? = null
    var currentEpIndex: Int = -1
    /** The 100-episode part on screen, and how many there are. -1 until the player sets it. */
    var currentPart: Int = -1
    var lastPart: Int = 1
    var currentSubEpIndex: Int = 0

    val videoOptionsData = MutableLiveData<List<VideoOption>>()
    val videoOptions = ArrayList<VideoOption>()
    var currentSelectedVideoOptionIndex: Int = 0

    val recovery = RecoveryLadder()

    var isWatched: Boolean = false
    val isWatchedLiveData = MutableLiveData<Boolean>()
    var getWatchedHistoryEntity: WatchHistoryEntity? = null

    /** An episode's reference today, with the row it was saved in under an older one. */
    var reissued: Pair<String, WatchHistoryEntity>? = null

    var parser = AnimeSources.getCurrent()
    private var activeAnimeSourceKey: String? = null

    val currentEpisodeData = MutableLiveData<Resource<VodMovieResponse>>(Resource.Idle)
    val currentQualityEpisode = MutableLiveData<Resource<VodMovieResponse>>(Resource.Idle)
    var seriesResponse: VodMovieResponse? = null

    val allEpisodeData = MutableLiveData<Resource<EpisodeData>>(Resource.Idle)

    val episodeProgress = MutableLiveData<Map<String, Pair<Long, Long>>>(emptyMap())

    fun loadEpisodeProgress(sessions: List<String>) {
        if (sessions.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val wanted = sessions.toHashSet()
                watchHistoryRepository.getAllHistory()
                    .filter { it.session in wanted && it.totalDuration > 0 && it.lastPosition > 0 }
                    .associate { it.session to (it.lastPosition to it.totalDuration) }
            }.onSuccess { episodeProgress.postValue(it) }
        }
    }

    fun getAllEpisodeByPage(
        page: Int,
        mediaId: String,
        showResponse: ShowResponse,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            allEpisodeData.postValue(Resource.Loading)
            runCatching {
                parser.loadEpisodes(id = mediaId, page = page, showResponse)
            }.onSuccess { data ->
                if (data != null) {
                    (parser as? ExtensionParser)?.contentKind(mediaId)?.let {
                        contentIsSeries = it.isSeries
                        contentIsAnime = it.isAnime
                        contentYear = it.year
                    }
                    allEpisodeData.postValue(Resource.Success(data))
                } else {
                    allEpisodeData.postValue(Resource.Error(NoSuchElementException("No episodes returned")))
                }
            }.onFailure { e ->
                allEpisodeData.postValue(Resource.Error(asException(e)))
            }
        }
    }

    fun stampsFor(episodeNum: Int?): List<AniSkip.Stamp>? {
        if (episodeNum == null) return null
        return timeStampsMap[episodeNum]
    }

    fun loadTimeStamps(
        malId: Int?,
        episodeNum: Int?,
        duration: Long,
    ) {
        if (malId == null || episodeNum == null) return

        if (timeStampsMap.containsKey(episodeNum)) {
            timeStamps.postValue(timeStampsMap[episodeNum])
            return
        }

        stampsJob?.cancel()
        stampsJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                AniSkip.getResult(malId, episodeNum, duration)
            }.onSuccess { result ->
                timeStampsMap[episodeNum] = result
                timeStamps.postValue(result)
            }.onFailure { e ->
                Log.w(TAG, "loadTimeStamps failed: ${e.message}", e)
                timeStampsMap[episodeNum] = null
                timeStamps.postValue(null)
            }
        }
    }

    fun loadWatched(session: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                getWatchedHistoryEntity = watchHistoryRepository.getWatchHistoryById(session)
                watchHistoryRepository.isWatched(session)
            }.onSuccess { watched ->
                isWatchedLiveData.postValue(watched)
            }.onFailure {
                isWatchedLiveData.postValue(false)
            }
        }
    }

    suspend fun addHistory(history: WatchHistoryEntity) {
        watchHistoryRepository.addHistory(history)
    }

    private var saving: Job? = null

    fun persistHistory(history: WatchHistoryEntity) {
        val replaced = reissued?.takeIf { it.first == history.session }?.second
        saving = viewModelScope.launch(Dispatchers.IO + NonCancellable) {
            runCatching {
                watchHistoryRepository.addHistory(history)
                replaced?.let { watchHistoryRepository.removeHistory(it.session) }
            }
                .onFailure { Log.e(TAG, "persistHistory failed: ${it.message}", it) }
        }
    }

    suspend fun removeHistory(videoUrl: String) {
        watchHistoryRepository.getWatchHistoryById(videoUrl)?.let { historySync.rememberDeleted(it) }
        watchHistoryRepository.removeHistory(videoUrl)
    }

    suspend fun updateHistory(history: WatchHistoryEntity) {
        watchHistoryRepository.addHistory(history)
    }

    suspend fun getAllWatchHistory(): List<WatchHistoryEntity> {
        return watchHistoryRepository.getAllHistory()
    }

    /**
     * Returns once the local rows are gone, so the caller can re-read an empty list. It used to
     * return immediately and the History page re-read the table before the delete had run, which
     * made clearing look like it had failed. The server push still runs in the background.
     */
    suspend fun clearAllHistory() {
        // On viewModelScope so a caller torn down mid-clear cannot leave the tombstone without its sync.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                historySync.rememberClearedAll()
                watchHistoryRepository.clearAllHistory()
            }
            viewModelScope.launch(Dispatchers.IO) { runCatching { historySync.sync() } }
        }.join()
    }

    /** Not on viewModelScope: leaving the player ends that while the request is still on its way. */
    fun syncHistory() {
        historySync.syncAsync(after = saving)
    }

    suspend fun syncHistoryNow(): Boolean =
        runCatching { historySync.sync() }.getOrDefault(false)

    /** [fallback] off: this link or none, for a pick made while another one is playing well. */
    fun updateQualityByIndex(rememberChoice: Boolean = true, fallback: Boolean = true) {
        val options = videoOptions.toList()
        if (options.isEmpty()) return

        openLink {
            val sourceKey = activeAnimeSourceKey ?: SourceManager().getCurrentSourceKey()
            val option = options[currentSelectedVideoOptionIndex.coerceIn(0, options.lastIndex)]
            val vod = if (fallback) buildVodWithFallback(options, sourceKey) else buildVodFromOption(option, sourceKey)
            // A server that would not open must not be the first one tried from now on.
            if (rememberChoice && options.getOrNull(currentSelectedVideoOptionIndex) === option) {
                playbackPreferences.edit().putString(sourceKey,
                    com.saikou.sozo_tv.domain.player.SourceSelection.label(option)).apply()
            }
            vod
        }
    }

    /** Asks the source again for the episode's links; the ones it gave before may have expired. */
    fun refreshLinks(episodeId: String, mediaId: String, episodeNum: Int?) {
        requestedEpisodeNumber = episodeNum
        openLink {
            com.saikou.sozo_tv.engine.player.UrlSigner.clearCache()
            val sourceKey = activeAnimeSourceKey ?: SourceManager().getCurrentSourceKey()
            val options = resolveOptions(episodeId, mediaId, episodeNum)
            currentSelectedVideoOptionIndex = recovery.adopt(options, maxHeight())
            buildVodWithFallback(options, sourceKey)
        }
    }

    private fun openLink(build: suspend () -> VodMovieResponse) {
        episodeJob?.cancel()
        qualityJob?.cancel()
        qualityJob = viewModelScope.launch(Dispatchers.IO) {
            currentQualityEpisode.postValue(Resource.Loading)
            runCatching { build() }.onSuccess { vod ->
                ensureActive()
                seriesResponse = vod
                currentQualityEpisode.deliver(Resource.Success(vod))
            }.onFailure { e ->
                ensureActive()
                currentQualityEpisode.deliver(Resource.Error(asException(e)))
            }
        }
    }

    fun getCurrentEpisodeVodAnime(
        episodeId: String,
        mediaId: String,
        isHistory: Boolean = false,
        episodeNum: Int?
    ) {
        requestedEpisodeNumber = episodeNum
        episodeJob?.cancel()
        qualityJob?.cancel()
        recovery.reset()
        // Until the new ones arrive, a server picked here would open the last episode's video.
        videoOptions.clear()
        videoOptionsData.value = emptyList()
        episodeJob = viewModelScope.launch(Dispatchers.IO) {
            currentEpisodeData.postValue(Resource.Loading)
            runCatching {
                val saved = watchHistoryRepository.getWatchHistoryByVideoUrl(episodeId)
                    ?: reissued?.takeIf { it.first == episodeId }?.second?.copy(session = episodeId)
                getWatchedHistoryEntity = saved
                isWatched = saved != null
                currentSelectedVideoOptionIndex = saved?.currentQualityIndex ?: 0

                val sourceKey = if (!isHistory) SourceManager().getCurrentSourceKey()
                else getWatchedHistoryEntity?.source ?: SourceManager().getCurrentSourceKey()

                activeAnimeSourceKey = sourceKey
                parser = AnimeSources.getSourceById(sourceKey)

                val options = resolveOptions(episodeId, mediaId, episodeNum)
                currentSelectedVideoOptionIndex =
                    com.saikou.sozo_tv.domain.player.SourceSelection.initial(options,
                        playbackPreferences.getString(sourceKey, null), currentSelectedVideoOptionIndex,
                        maxHeight())

                buildVodWithFallback(options, sourceKey)
            }.onSuccess { vod ->
                ensureActive()
                seriesResponse = vod
                currentEpisodeData.deliver(Resource.Success(vod))
            }.onFailure { e ->
                ensureActive()
                currentEpisodeData.deliver(Resource.Error(asException(e)))
            }
        }
    }

    /** A posted value still arrives after its job was cancelled, as the next episode's video. */
    private suspend fun MutableLiveData<Resource<VodMovieResponse>>.deliver(result: Resource<VodMovieResponse>) =
        withContext(Dispatchers.Main) { value = result }

    private suspend fun resolveOptions(
        episodeId: String, mediaId: String, episodeNum: Int?
    ): List<VideoOption> {
        val options = parser.getEpisodeVideo(
            id = mediaId,
            epId = episodeId,
            epNum = episodeNum ?: -1
        )
        currentCoroutineContext().ensureActive()
        if (options.isEmpty()) throw IllegalStateException("${SourceReason.NO_PLAYER}: the source named no link")

        (parser as? ExtensionParser)?.contentKind(mediaId)?.let {
            contentIsSeries = it.isSeries
            contentIsAnime = it.isAnime
            contentYear = it.year
        }
        videoOptionsData.postValue(options)
        videoOptions.clear()
        videoOptions.addAll(options)
        return options
    }

    private fun maxHeight(): Int? =
        playbackPreferences.getString("preferred_resolution", "auto").let { if (it == "lowest") -1 else it?.toIntOrNull() }

    private suspend fun buildVodWithFallback(options: List<VideoOption>, sourceKey: String): VodMovieResponse {
        while (true) {
            val index = currentSelectedVideoOptionIndex
            try { return buildVodFromOption(options[index], sourceKey) }
            catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                currentSelectedVideoOptionIndex = recovery.unresolved(options, index) ?: throw error
            }
        }
    }

    /**
     * Every source is an extension now — [ExtensionParser] is the only parser — so every option is
     * built the same way, whatever [sourceKey] a history row happened to store. The key used to pick
     * a branch, and a row saved before the "extension" sentinel existed (or with it blank) fell into
     * a fallback that dropped the option's headers, subtitles, proxy and sniff directives.
     */
    @Suppress("UNUSED_PARAMETER")
    private suspend fun buildVodFromOption(
        option: VideoOption, sourceKey: String
    ): VodMovieResponse {
        torrentHash?.let { torrentEngine.drop(it) }
        torrentHash = null
        var url = option.videoUrl
        var torrentSource = false
        if (option.streamType == "torrent" || url.startsWith("magnet:")) {
            val torrent = torrentEngine.resolve(url, requestedEpisodeNumber)
            torrentHash = torrent.hash
            url = torrent.url
            torrentSource = true
        }
        var headers = option.headers
        // Signed by the player on every start, so a retry after the token expires gets a new one.
        var signer = option.signer
        var mime = if (torrentSource) MimeTypes.VIDEO_MP4 else option.mimeTypes.ifEmpty { MimeTypes.APPLICATION_M3U8 }

        if (option.useWebViewSniff ||
            com.saikou.sozo_tv.engine.player.WebViewStreamExtractor.needsExtraction(url, option.streamType)
        ) {
            if (signer != null) {
                url = withContext(Dispatchers.IO) {
                    com.saikou.sozo_tv.engine.player.UrlSigner.signedOrSelf(signer, url, headers)
                }
                signer = null
            }
            val directive = parseSniff(option.sniff)
            val sniffed = com.saikou.sozo_tv.engine.player.WebViewStreamExtractor.extract(
                context = com.saikou.sozo_tv.app.MyApp.context,
                pageUrl = url,
                pageHeaders = option.headers + directive.headers,
                timeoutMs = directive.timeoutMs,
                patterns = directive.patterns,
                blockHosts = directive.blockHosts,
            )
            if (sniffed == null) throw IllegalStateException("${SourceReason.NO_PLAYER}: no playable stream was found in the embedded player")
            run {
                url = sniffed.url
                headers = sniffed.headers
                url = applyRewrite(directive.rewrite, url, headers)
                mime = when (sniffed.playType) {
                    "hls" -> MimeTypes.APPLICATION_M3U8
                    "dash" -> MimeTypes.APPLICATION_MPD
                    else -> MimeTypes.VIDEO_MP4
                }
            }
        }

        return VodMovieResponse(
            authInfo = "",
            subtitleList = option.tracks.map { SubTitle(it.file, it.label ?: "", headers = it.headers, cipher = it.cipher) },
            urlobj = url,
            header = headers,
            type = mime,
            thumbnail = option.thumbnail ?: "",
            useLocalProxy = option.useLocalProxy || com.saikou.sozo_tv.engine.player.StreamRequestRules.needsManifestProxy(url),
            localProxyJson = option.localProxy,
            requestTransformJson = option.requestTransform,
            dropSegments = option.dropSegments,
            signerJson = signer,
            audioTracks = option.audioTracks,
            drm = option.drm,
        )
    }

    private data class SniffDirective(
        val timeoutMs: Long,
        val patterns: List<String>,
        val blockHosts: List<String>,
        val headers: Map<String, String>,
        val rewrite: UrlRewrite? = null,
    )

    private data class UrlRewrite(
        val pattern: String,
        val replace: String,
        val verify: Boolean,
    )

    private fun parseSniff(sniffJson: String?): SniffDirective {
        val fallback = SniffDirective(20_000L, emptyList(), emptyList(), emptyMap())
        if (sniffJson.isNullOrBlank()) return fallback
        return runCatching {
            val o = org.json.JSONObject(sniffJson)
            SniffDirective(
                timeoutMs = o.optLong("timeoutMs", fallback.timeoutMs).coerceIn(5_000L, 45_000L),
                patterns = o.optJSONArray("patterns").strings(),
                blockHosts = o.optJSONArray("blockHosts").strings(),
                headers = o.optJSONObject("headers")?.let { h ->
                    h.keys().asSequence().mapNotNull { k ->
                        h.optString(k).takeIf { v -> v.isNotEmpty() }?.let { v -> k to v }
                    }.toMap()
                } ?: emptyMap(),
                rewrite = o.optJSONObject("rewrite")?.let { r ->
                    val pattern = r.optString("pattern")
                    val replace = r.optString("replace")
                    if (pattern.isEmpty()) null
                    else UrlRewrite(pattern, replace, r.optBoolean("verify", true))
                },
            )
        }.getOrDefault(fallback)
    }

    private suspend fun applyRewrite(
        rule: UrlRewrite?,
        url: String,
        headers: Map<String, String>,
    ): String = withContext(Dispatchers.IO) {
        if (rule == null) return@withContext url
        val candidate = runCatching {
            val re = Regex(rule.pattern)
            if (!re.containsMatchIn(url)) null else re.replaceFirst(url, rule.replace)
        }.getOrNull()
        if (candidate.isNullOrEmpty() || candidate == url) return@withContext url
        if (!rule.verify) return@withContext candidate

        runCatching {
            val client = okhttp3.OkHttpClient.Builder()
                .callTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val b = okhttp3.Request.Builder().url(candidate)
            headers.forEach { (k, v) -> b.header(k, v) }
            client.newCall(b.build()).execute().use { res ->
                val head = res.body?.source()?.peek()?.readUtf8Line().orEmpty()
                if (res.isSuccessful && head.trimStart().startsWith("#EXTM3U")) candidate else url
            }
        }.getOrDefault(url)
    }

    private fun org.json.JSONArray?.strings(): List<String> {
        val arr = this ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optString(i).takeIf { it.isNotEmpty() }
        }
    }

    private fun asException(t: Throwable): Exception = (t as? Exception) ?: Exception(t)
}
