package com.saikou.sozo_tv.download

import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.engine.download.DownloadMetadata
import com.saikou.sozo_tv.engine.download.DownloadRules
import org.junit.Assert.*
import org.junit.Test

class DownloadRulesTest {
    @Test fun directSourcesAllowedButTemporaryAndProtectedSourcesRejected() {
        assertNull(DownloadRules.rejectReason("https://media.example/video.m3u8", null, false))
        assertNotNull(DownloadRules.rejectReason("http://127.0.0.1:8900/hls/session/file", null, false))
        assertNotNull(DownloadRules.rejectReason("magnet:?xt=urn:btih:123", null, false))
        assertNotNull(DownloadRules.rejectReason("https://media.example/video.mpd", "widevine", false))
        assertNotNull(DownloadRules.rejectReason("https://media.example/video.mp4", null, true))
        assertNotNull(DownloadRules.rejectReason("javascript:alert(1)", null, false))
    }

    @Test fun queuesAreScopedToHouseholdOwnerAndStableAcrossProcessRestart() {
        val first = DownloadRules.id("account-a:profile-a", "https://media.example/video.mp4")
        assertEquals(first, DownloadRules.id("account-a:profile-a", "https://media.example/video.mp4"))
        assertNotEquals(first, DownloadRules.id("account-b:profile-a", "https://media.example/video.mp4"))
        assertNotEquals(first, DownloadRules.id("account-a:profile-b", "https://media.example/video.mp4"))
    }

    @Test fun metadataPreservesHeadersAndTransformsForResume() {
        val metadata = DownloadMetadata("Episode 2 — Title", "account:profile", "https://media.example/video.m3u8?token=a%2Fb", "application/x-mpegURL",
            mapOf("Referer" to "https://embed.example/", "Cookie" to "session=value"), "{\"type\":\"proxy\"}", "{\"key\":\"test\"}")
        assertEquals(metadata, DownloadMetadata.decode(metadata.encode()))
        assertEquals(metadata.copy(localProxy = null, transform = null), DownloadMetadata.decode(metadata.copy(localProxy = null, transform = null).encode()))
    }

    @Test fun aDownloadKnowsItsEpisodeAndAnOlderOneStillOpens() {
        val episode = WatchHistoryEntity("sv:p\u0001ref", "Pilot — Episode 1", "Show", "https://a.test/i.jpg", "", "sv:p\u0001https://a.test/show",
            "", "", "", 0.0, 2, "", "https://media.example/video.mp4", 0, 0, 0, imdbID = "sv:p\u0001https://a.test/show", epIndex = 4,
            currentQualityIndex = 1, isAnime = false, isSeries = true, source = "extension", currentSourceName = "P",
            providerId = "sv:p", episodeNumber = 105, episodeLabel = "Pilot")
        val metadata = DownloadMetadata("Show · 105", "account:profile", "https://media.example/video.mp4", "video/mp4", emptyMap(), episode = episode)
        assertEquals(episode, DownloadMetadata.decode(metadata.encode()).episode)
        val bare = metadata.copy(episode = episode.copy(page = null, episodeNumber = null, episodeLabel = null))
        assertEquals(bare, DownloadMetadata.decode(bare.encode()))

        val older = """{"title":"Show","owner":"account:profile","url":"https://media.example/video.mp4","mime":"video/mp4","headers":{}}"""
        assertNull(DownloadMetadata.decode(older.toByteArray()).episode)
    }
}
