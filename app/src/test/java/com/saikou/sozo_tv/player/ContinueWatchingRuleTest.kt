package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.data.extensions.ExtEpisode
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.domain.player.EpisodePlace
import com.saikou.sozo_tv.domain.player.Following
import com.saikou.sozo_tv.domain.player.HistoryCard
import com.saikou.sozo_tv.domain.player.HistoryShelf
import com.saikou.sozo_tv.domain.player.followedBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The first four are the phone's own cases, from its continue_watching_test.dart. */
class ContinueWatchingRuleTest {

    private val minute = 60_000L

    private fun row(link: String, minutes: Int, of: Int, at: Long, series: Boolean, title: String, index: Int) =
        WatchHistoryEntity(
            session = "sv:p\u0001$link-$index", title = title, mediaName = link, image = "", categoryProperty = "",
            categoryid = "sv:p\u0001$link", country = "", description = "", language = "", rating = 0.0, page = 1,
            release_year = "", videoUrl = "", totalDuration = of * minute, lastPosition = minutes * minute,
            watchedAt = at, epIndex = index, isSeries = series, providerId = "sv:p",
        )

    private fun episode(
        link: String, number: Int, at: Long, minutes: Int = 10, of: Int = 24, next: Int? = null, finale: Boolean = false,
    ) = row(link, minutes, of, at, true, "S1E$number · Name — Episode $number", number - 1).copy(
        episodeNumber = number, nextEpisode = next, isFinale = finale,
        nextSeason = next?.let { 2 }, nextInSeason = next?.let { 1 },
    )

    private fun film(link: String, minutes: Int, at: Long = 1) =
        row(link, minutes, 100, at, false, link, 0)

    private fun offered(vararg rows: WatchHistoryEntity): List<HistoryCard> =
        HistoryShelf.continueWatching(rows.toList())

    @Test fun `one row a title, newest first, on its latest episode`() {
        val cards = offered(episode("a", 1, at = 1), episode("b", 3, at = 2), episode("a", 2, at = 3))
        assertEquals(listOf("a" to 2, "b" to 3), cards.map { it.row.mediaName to it.row.episodeNumber })
        assertTrue(cards.all { it.next == null })
    }

    @Test fun `left during the credits, it offers the next episode`() {
        val card = offered(episode("a", 4, at = 1, minutes = 23, next = 5)).single()
        assertEquals(5, card.next)
        assertEquals(EpisodePlace(2, 1), card.place)
    }

    @Test fun `a finished series and a finished film leave the shelf`() {
        assertTrue(offered(episode("a", 12, at = 1, minutes = 24, finale = true), film("f", 97)).isEmpty())
        assertEquals(1, offered(film("f", 40)).size)
    }

    @Test fun `a short clip is not over just because little of it is left`() {
        assertFalse(HistoryShelf.isOver(episode("a", 1, at = 1, minutes = 4, of = 5)))
    }

    @Test fun `an episode nothing is known after offers the number that follows`() {
        val card = offered(episode("a", 4, at = 1, minutes = 24)).single()
        assertEquals(5 to EpisodePlace(null, 5), card.next to card.place)
        // Saved before the number was kept: the source calls the third in the list 12.
        val old = row("a", 24, 24, 1, true, "Name — Episode 12", 2)
        assertEquals(4 to EpisodePlace(null, 13), offered(old).single().let { it.next to it.place })
    }

    @Test fun `a length that is not known finishes nothing`() {
        assertNull(offered(episode("a", 4, at = 1, minutes = 24, of = 0)).single().next)
        assertEquals(1, offered(film("f", 40).copy(totalDuration = 0)).size)
    }

    private fun source(vararg episodes: Pair<Int?, Int>) = episodes.map { (season, number) ->
        ExtEpisode(number, "", "ref$season-$number", null, season, null, null, null)
    }

    private fun following(provider: String, episodes: List<ExtEpisode>, serial: Boolean = true): List<Following> {
        val numbers = Following.numbers(provider, episodes)
        return Following.ofShow(numbers, episodes, EpisodePlace.ofShow(episodes), serial)
    }

    @Test fun `after the last of a season comes the first of the next one`() {
        val all = following("sv:p", source(1 to 1, 1 to 2, 2 to 1))
        assertEquals(Following(3, EpisodePlace(2, 1)), all[1])
        assertEquals(Following(last = true), all[2])
    }

    @Test fun `a list with the newest first is followed in the order of its numbers`() {
        val all = following("sv:p", source(null to 3, null to 2, null to 1))
        assertEquals(listOf(null, 3, 2), all.map { it.number })
        assertTrue(all[0].last)
    }

    @Test fun `a plugin's list is followed by place and shown by number`() {
        val all = following("cs:Plugin", source(null to 7, null to 9))
        assertEquals(Following(2, EpisodePlace(null, 9)), all[0])
    }

    @Test fun `a single episode and a film are no finale`() {
        assertEquals(listOf(Following()), following("sv:p", source(null to 1)))
        assertEquals(listOf(Following(2, EpisodePlace(null, 2)), Following()),
            following("sv:p", source(null to 1, null to 2), serial = false))
    }

    @Test fun `a row keeps what it knew while the list is not there yet`() {
        val known = episode("a", 4, at = 1).followedBy(Following(5, EpisodePlace(null, 5)))
        assertEquals(5, known.followedBy(null).nextEpisode)
        assertTrue(known.followedBy(Following(last = true)).run { isFinale && nextEpisode == null })
    }
}
