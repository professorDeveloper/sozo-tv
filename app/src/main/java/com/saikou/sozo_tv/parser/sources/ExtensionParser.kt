package com.saikou.sozo_tv.parser.sources

import android.util.Log
import com.saikou.sozo_tv.data.model.AudioTrackRef
import androidx.media3.common.MimeTypes
import com.saikou.sozo_tv.data.extensions.ExtensionEngine
import com.saikou.sozo_tv.data.model.hianime.MegaTrack
import com.saikou.sozo_tv.data.repository.HistoryEpisodes
import com.saikou.sozo_tv.domain.player.EpisodePlace
import com.saikou.sozo_tv.domain.player.Following
import com.saikou.sozo_tv.parser.base.BaseParser
import com.saikou.sozo_tv.parser.models.AudioType
import com.saikou.sozo_tv.parser.models.Data
import com.saikou.sozo_tv.parser.models.EpisodeData
import com.saikou.sozo_tv.parser.models.ShowResponse
import com.saikou.sozo_tv.parser.models.Video
import com.saikou.sozo_tv.parser.models.VideoOption
import com.saikou.sozo_tv.utils.LocalData
import org.koin.core.context.GlobalContext

/**
 * Adapts the Aniyomi/CloudStream [ExtensionEngine] to the app's [BaseParser]
 * contract, so the existing episode screen + series player drive extension content
 * without any UI changes:
 *
 *  - [search]          -> engine.search    -> ShowResponse(link = "<provider>+<url>")
 *  - [loadEpisodes]    -> engine.load       -> EpisodeData(session = "<provider>+<mediaRef>")
 *  - [getEpisodeVideo] -> engine.loadLinks  -> one VideoOption per quality
 *
 * **Provider is encoded into every id** (show link + episode session). This makes
 * the id self-describing, so playback resolves the *content's own* provider rather
 * than the globally-active one. Without this, continue-watching an item from
 * provider A after switching the active source to B would call B with A's mediaRef
 * and fail. The active provider is only a fallback for legacy/un-encoded ids.
 */
class ExtensionParser : BaseParser() {

    override val name: String = "Extensions"

    data class ContentKind(val isSeries: Boolean, val isAnime: Boolean, val year: Int? = null)
    private val contentKinds = object : LinkedHashMap<String, ContentKind>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ContentKind>?): Boolean = size > 64
    }
    fun contentKind(id: String): ContentKind? = synchronized(contentKinds) { contentKinds[id] }

    private val engine get() = ExtensionEngine.shared
    private fun activeProvider(): String? = engine.getActiveProvider()

    private fun tag(provider: String?, value: String): String =
        if (provider.isNullOrEmpty()) value else "$provider$SEP$value"

    /** Returns (provider?, value) — provider is null for legacy un-encoded ids. */
    private fun untag(value: String): Pair<String?, String> {
        val i = value.indexOf(SEP)
        return if (i >= 0) value.substring(0, i) to value.substring(i + SEP.length) else null to value
    }

    override suspend fun search(query: String): List<ShowResponse> {
        val page = engine.search(null, query) ?: return emptyList()
        return page.items.map {
            ShowResponse(
                name = it.title,
                link = tag(it.provider, it.contentUrl),
                coverUrl = it.thumbnail ?: LocalData.anime404,
            )
        }
    }

    override suspend fun loadEpisodes(id: String, page: Int, showResponse: ShowResponse): EpisodeData? {
        val (encoded, url) = untag(id)
        val p = encoded ?: activeProvider() ?: return null
        val detail = engine.load(p, url) ?: return null
        if (detail.episodes.isEmpty()) detail.episodesError?.let { throw it }
        synchronized(contentKinds) {
            contentKinds[id] = ContentKind(detail.isSerial, p.startsWith("an:") || detail.type?.contains("anime", true) == true, detail.year?.takeIf { it > 0 })
        }
        val server = p.startsWith("sv:")
        if (server) runCatching { GlobalContext.get().get<HistoryEpisodes>().settle(id, detail) }
            .onFailure { Log.w("ExtensionParser", "saved rows of $id not matched: ${it.message}") }
        // Paged here, not by the source. The engine hands over the whole list —
        // a long-running series is a thousand episodes — and returning it as one
        // page meant the screen hid its part tabs (`last_page = 1`) and left the
        // viewer to D-pad through the lot. Chunking restores the tabs that are
        // already built for exactly this.
        val all = detail.episodes
        val lastPage = ((all.size + EPISODE_PAGE_SIZE - 1) / EPISODE_PAGE_SIZE).coerceAtLeast(1)
        val current = page.coerceIn(1, lastPage)
        val fromIndex = (current - 1) * EPISODE_PAGE_SIZE
        val toIndex = (fromIndex + EPISODE_PAGE_SIZE).coerceAtMost(all.size)
        val slice = if (fromIndex >= all.size) emptyList() else all.subList(fromIndex, toIndex)
        val numbers = Following.numbers(p, all)
        val places = EpisodePlace.ofShow(all)
        val following = Following.ofShow(numbers, all, places, detail.isSerial)
        val list = slice.mapIndexed { index, ep ->
            Data(
                episode = if (ep.episode > 0) ep.episode else fromIndex + index + 1,
                episode2 = ep.episode,
                title = ep.label,
                session = tag(p, ep.mediaRef),
                snapshot = ep.image ?: detail.thumbnail ?: LocalData.anime404,
                season = ep.season ?: 0,
                serverId = p,
                historyNumber = if (server) numbers[fromIndex + index] else null,
                place = places?.get(fromIndex + index),
                following = following[fromIndex + index],
            )
        }
        return EpisodeData(
            current_page = current,
            data = list,
            from = fromIndex + 1,
            last_page = lastPage,
            next_page_url = null,
            per_page = EPISODE_PAGE_SIZE,
            prev_page_url = null,
            to = fromIndex + list.size,
            total = all.size,
            playable = detail.playable,
            playableReason = detail.playableReason,
            voices = detail.voices.map { it.key to it.episodes.size },
            voice = detail.voice,
        )
    }

    override suspend fun getEpisodeVideo(id: String, epId: String, epNum: Int): List<VideoOption> {
        val (encoded, mediaRef) = untag(epId)
        val p = encoded ?: activeProvider() ?: return emptyList()
        val media = engine.loadLinks(p, mediaRef)
        val tracks = media.subtitles.map { MegaTrack(it.file, it.label, "captions", it.headers, it.cipher) }
        return media.sources.map { s ->
            VideoOption(
                videoUrl = s.videoUrl,
                drm = s.drm,
                streamType = s.type,
                fansub = s.host ?: "",
                resolution = s.quality,
                audioType = AudioType.SUB,
                quality = s.quality,
                isActive = s.isDefault,
                // "dash" used to fall in with everything else and be played as a
                // progressive file, so a .mpd source never opened. The extension
                // hosts emit the type; honour all three.
                mimeTypes = when (s.type) {
                    "hls" -> MimeTypes.APPLICATION_M3U8
                    "dash" -> MimeTypes.APPLICATION_MPD
                    else -> MimeTypes.VIDEO_MP4
                },
                fullText = s.quality,
                tracks = tracks,
                // Merge media-level headers (Referer/User-Agent the extractor often sets globally)
                // with the per-source ones (source overrides). Using only s.headers dropped the
                // media-level headers and caused HTTP 403 on hosts that gate on Referer.
                headers = media.headers + s.headers,
                thumbnail = media.thumbnails,
                useLocalProxy = s.useLocalProxy,
                localProxy = s.localProxy,
                requestTransform = s.requestTransform,
                dropSegments = s.dropSegments,
                signer = s.signer,
                useWebViewSniff = s.useWebViewSniff,
                sniff = s.sniff,
                audioTracks = s.audioTracks.map { AudioTrackRef(it.url, media.headers + it.headers) },
            )
        }
    }

    override suspend fun extractVideo(url: String): Video = Video(url, arrayListOf(), emptyMap())

    companion object {
        /** Episodes per part tab. Also what the tab labels are numbered from. */
        const val EPISODE_PAGE_SIZE = 100

        // Separator between the encoded provider id and the value. U+0001 (SOH)
        // never appears in URLs / mediaRefs, so the split is collision-free. Built
        // from the char code to avoid an invisible control char in the source file.
        private val SEP: String = Char(1).toString()

        /** Build the provider-encoded content link that [loadEpisodes] decodes, so a
         *  caller holding an exact (provider, url) can open it directly without a search. */
        fun encodeLink(provider: String, url: String): String =
            if (provider.isEmpty()) url else "$provider$SEP$url"

        /** The provider and url [encodeLink] made [link] from, or null when it names no provider. */
        fun decodeLink(link: String): Pair<String, String>? =
            link.substringBefore(SEP, "").takeIf { it.isNotEmpty() }?.let { it to link.substringAfter(SEP) }
    }
}
