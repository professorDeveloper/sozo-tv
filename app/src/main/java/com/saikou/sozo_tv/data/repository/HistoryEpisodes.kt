package com.saikou.sozo_tv.data.repository

import com.saikou.sozo_tv.data.extensions.ExtDetail
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.domain.player.EpisodeMatch
import com.saikou.sozo_tv.domain.player.Following
import com.saikou.sozo_tv.domain.player.HistoryIdentity
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import com.saikou.sozo_tv.parser.sources.ExtensionParser

/** Ties the saved rows of a server title to the episodes that title has now. */
class HistoryEpisodes(
    private val local: WatchHistoryRepository,
    private val profile: () -> String? = { null },
    private val load: suspend (provider: String, url: String) -> ExtDetail?,
) {
    /** Where an episode is played from: its reference, its part and its place in that part. */
    data class Opening(val session: String, val page: Int, val index: Int)

    /** The episode the row [session] of the title at [link] is about, or null when the title has none like it. */
    suspend fun open(session: String, link: String): Opening? {
        val page = page(link) ?: return null
        // Pinned before the request: the viewer may change profile while it runs.
        val rows = local.snapshot(profile())
        val detail = load(page.provider, page.url) ?: return null
        val row = rows.getWatchHistoryById(session)
        val index = indexOf(session, row, page.provider, detail) ?: return null
        settle(link, detail, rows)
        return opening(page.provider, detail, index)
    }

    private fun opening(provider: String, detail: ExtDetail, index: Int) = Opening(
        session = reference(provider, detail, index),
        page = index / ExtensionParser.EPISODE_PAGE_SIZE + 1,
        index = index % ExtensionParser.EPISODE_PAGE_SIZE,
    )

    /** The episode of the title at [link] counted as [number], as [Following] counts, or the first after it. */
    suspend fun next(link: String, number: Int): Opening? {
        val (provider, url) = ExtensionParser.decodeLink(link) ?: return null
        val detail = load(provider, url) ?: return null
        val numbers = Following.numbers(provider, detail.episodes)
        val index = numbers.indices.filter { numbers[it] >= number }.minByOrNull { numbers[it] } ?: return null
        return opening(provider, detail, index)
    }

    /** Gives every row of the title at [link] the reference its episode has in [detail]. */
    suspend fun settle(link: String, detail: ExtDetail) = settle(link, detail, local.snapshot(profile()))

    private suspend fun settle(link: String, detail: ExtDetail, rows: WatchHistoryRepository) {
        val provider = page(link)?.provider ?: return
        for (row in rows.getAllHistory().filter { it.categoryid == link }) {
            val index = indexOf(row.session, row, provider, detail) ?: continue
            val session = reference(provider, detail, index)
            if (session == row.session) continue
            val there = rows.getWatchHistoryById(session)
            if (there == null || there.watchedAt < row.watchedAt) {
                rows.addHistory((there ?: row).copy(
                    session = session,
                    totalDuration = row.totalDuration.takeIf { it > 0 } ?: there?.totalDuration ?: 0,
                    lastPosition = row.lastPosition,
                    watchedAt = row.watchedAt,
                    page = index / ExtensionParser.EPISODE_PAGE_SIZE + 1,
                    epIndex = index % ExtensionParser.EPISODE_PAGE_SIZE,
                    isSeries = detail.isSerial,
                    episodeNumber = row.episodeNumber ?: there?.episodeNumber,
                    episodeLabel = detail.episodes[index].label,
                ))
            }
            rows.removeHistory(row.session)
        }
    }

    private fun indexOf(session: String, row: WatchHistoryEntity?, provider: String, detail: ExtDetail): Int? {
        val listed = detail.episodes.indices.firstOrNull { reference(provider, detail, it) == session }
        if (listed != null) return listed
        if (!detail.isSerial && detail.episodes.size == 1) return 0
        val awaited = HistoryIdentity.awaited(session)
        val number = row?.episodeNumber ?: awaited?.number ?: return null
        val position = row?.takeIf { it.epIndex >= 0 }?.let {
            ((it.page ?: 1).coerceAtLeast(1) - 1) * ExtensionParser.EPISODE_PAGE_SIZE + it.epIndex
        }
        return EpisodeMatch.find(detail.episodes, number, row?.episodeLabel ?: awaited?.label, position)
    }

    private fun reference(provider: String, detail: ExtDetail, index: Int) =
        ExtensionParser.encodeLink(provider, detail.episodes[index].mediaRef)

    private data class Page(val provider: String, val url: String)

    private fun page(link: String): Page? {
        val provider = link.substringBefore('\u0001', "")
        val content = HistoryIdentity.content(provider, link)
        return if (content.migrated) Page(provider, content.content) else null
    }
}
