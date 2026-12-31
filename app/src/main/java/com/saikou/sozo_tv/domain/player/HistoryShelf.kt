package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.parser.models.Data
import com.saikou.sozo_tv.parser.sources.ExtensionParser

/** A watched entry and where it stands in its show; [place] is null for a film. */
data class HistoryCard(val row: WatchHistoryEntity, val place: EpisodePlace?)

/** What the history rows look like to a viewer: which show, which episode of it. */
object HistoryShelf {
    private const val SEPARATOR = '\u0001'
    private val NUMBER = Regex("""\d{1,5}""")

    /** Every row, newest first. */
    fun all(rows: List<WatchHistoryEntity>): List<HistoryCard> {
        val cards = rows.sortedByDescending { it.watchedAt }.map { HistoryCard(it, place(it)) }
        // One row cannot tell whether season 1 is the only one; a later season among the rows can.
        val seasoned = cards.filter { (it.place?.season ?: 1) > 1 }.mapTo(mutableSetOf()) { titleKey(it.row) }
        return cards.map { card ->
            if (titleKey(card.row) in seasoned) card
            else card.copy(place = card.place?.copy(season = null))
        }
    }

    /** One card per title: the episode watched last. */
    fun titles(rows: List<WatchHistoryEntity>): List<HistoryCard> = all(rows).distinctBy { titleKey(it.row) }

    /** An Aniyomi source saved without its name leaves only a numeric id, which tells a viewer nothing. */
    fun sourceName(row: WatchHistoryEntity): String? =
        row.currentSourceName.trim().takeIf { name -> name.any { !it.isDigit() } }

    /** The row of the title at [link] that was watched last. */
    fun lastWatched(rows: List<WatchHistoryEntity>, link: String): WatchHistoryEntity? {
        val key = titleKey(link, "")
        return rows.filter { titleKey(it) == key }.maxByOrNull { it.watchedAt }
    }

    fun titleKey(row: WatchHistoryEntity): String =
        row.categoryid?.takeIf { it.isNotBlank() }?.let { titleKey(it, row.providerId) } ?: row.session

    /** The same title is "sv:p<SOH>url" in rows saved here and "url" with provider "p" in synced ones. */
    private fun titleKey(link: String, provider: String): String {
        val owner = if (SEPARATOR in link) link.substringBefore(SEPARATOR) else provider.trim()
        return owner.removePrefix("sv:") + "|" + link.substringAfter(SEPARATOR)
    }

    private fun place(row: WatchHistoryEntity): EpisodePlace? {
        val position = ((row.page ?: 1).coerceAtLeast(1) - 1) * ExtensionParser.EPISODE_PAGE_SIZE + row.epIndex + 1
        if (!row.isSeries && position <= 1) return null
        // A row that only carries the show's name says nothing about the episode.
        val title = row.title.takeIf { it != row.mediaName }
        val said = saidNumbers(title.orEmpty())
        if (said.size == 2) return EpisodePlace(said[0], said[1])
        val number = said.singleOrNull() ?: position.takeIf { it > 0 }
        return EpisodePlace.of(listOf(Data(episode = number, title = title))).single()
    }

    /** The player saves a title as "<episode title> — Episode 9", in the language of the moment. */
    private fun saidNumbers(title: String): List<Int> {
        val tail = title.substringAfterLast(" — ", "")
        if (tail.none(Char::isLetter)) return emptyList()
        return NUMBER.findAll(tail).map { it.value.toInt() }.toList()
    }
}
