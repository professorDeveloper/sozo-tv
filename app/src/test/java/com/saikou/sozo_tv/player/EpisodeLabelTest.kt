package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.data.extensions.ExtEpisode
import com.saikou.sozo_tv.domain.player.EpisodeLabel
import com.saikou.sozo_tv.domain.player.EpisodePlace
import com.saikou.sozo_tv.parser.models.Data
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeLabelTest {

    private fun ext(number: Int, label: String = "Episode $number", season: Int? = null) =
        ExtEpisode(number, label, "ref-$season-$number-$label", null, season, null, null, null)

    /** One page of a show, the way the parser cuts it. */
    private fun page(show: List<ExtEpisode>, from: Int, to: Int): List<Data> {
        val places = EpisodePlace.ofShow(show)
        return show.subList(from, to).mapIndexed { i, e ->
            Data(episode = e.episode, title = e.label, season = e.season ?: 0, place = places?.get(from + i))
        }
    }

    private fun titleOf(label: String?, number: Int = 5) =
        EpisodeLabel.of(listOf(Data(episode = number, title = label), Data(episode = 99, title = "x"))).first().title

    @Test
    fun `the same number in two seasons is told apart`() {
        val show = listOf(ext(1, season = 1), ext(2, season = 1), ext(1, season = 2))
        val labels = EpisodeLabel.of(page(show, 0, 3))
        assertEquals(listOf(1 to 1, 1 to 2, 2 to 1), labels.map { it.season to it.number })
    }

    @Test
    fun `a show with one season keeps a plain number`() {
        val show = (1..3).map { ext(it, "S1E$it · Name $it", 1) }
        val labels = EpisodeLabel.of(page(show, 0, 3))
        assertEquals(listOf(null, null, null), labels.map { it.season })
        assertEquals(listOf(1, 2, 3), labels.map { it.number })
        assertEquals("Name 2", labels[1].title)
    }

    @Test
    fun `a page that holds only the last season still names it`() {
        val show = (1..100).map { ext(it, season = 1) } + (1..8).map { ext(it, season = 2) }
        val labels = EpisodeLabel.of(page(show, 100, 108))
        assertEquals(2 to 1, labels.first().season to labels.first().number)
        assertEquals(2 to 8, labels.last().season to labels.last().number)
    }

    @Test
    fun `a page that opens inside a season counts from where the season began`() {
        val show = (1..90).map { ext(it, season = 1) } + (91..120).map { ext(it, season = 2) }
        assertEquals(2 to 11, EpisodeLabel.of(page(show, 100, 120)).first().let { it.season to it.number })
    }

    @Test
    fun `a label that only repeats the number is not a title`() {
        listOf(
            null, "", " ", "5", "05", "Episode 5", "Episode 05", "EP 5", "Ep. 5", "E05", "5-qism", "1-fasl 5-qism",
            "5 серия", "Серия 5", "1 сезон 5 серия", "S1E5", "S1 E5", "S01E05", "1x05", "Season 1 Episode 5",
            "Folge 5", "5. Bölüm", "Episodio 5", "Épisode 5", "Naruto Episode 5", "Play", "Movie",
        ).forEach { assertNull("«$it»", titleOf(it)) }
    }

    @Test
    fun `a real title is shown without the number in front of it`() {
        mapOf(
            "S1E5 · Gray Matter" to "Gray Matter",
            "S1 E5 - Gray Matter" to "Gray Matter",
            "Ep 5 · Gray Matter" to "Gray Matter",
            "Episode 5: Gray Matter" to "Gray Matter",
            "Episode 5 (Sub)" to "(Sub)",
            "5. Gray Matter" to "Gray Matter",
            "Gray Matter" to "Gray Matter",
            "Eleven" to "Eleven",
            "Seasons of Love" to "Seasons of Love",
        ).forEach { (label, title) -> assertEquals(title, titleOf(label)) }
    }

    @Test
    fun `a number that belongs to the title stays`() {
        listOf("24 Hours", "Episode 1-2", "Episode 3 and 4", "Episode 5.5", "7. Sinf").forEach {
            assertEquals(it, titleOf(it))
        }
        assertEquals("24 Hours", titleOf("S1E5 · 24 Hours"))
    }

    @Test
    fun `a film has nothing to number`() {
        assertTrue(EpisodeLabel.of(listOf(Data(episode = 1, title = "Movie"))).single().single)
        assertTrue(EpisodeLabel.of(listOf(Data(episode = 1, title = "Дюна"))).single().single)
        assertFalse(EpisodeLabel.of(listOf(Data(episode = 1, title = "Episode 1"))).single().single)
        assertFalse(EpisodeLabel.of(listOf(Data(episode = 101, title = "Finale"))).single().single)
    }

    @Test
    fun `an episode without a number is counted by its place in the list`() {
        val labels = EpisodeLabel.of(listOf(Data(title = "One"), Data(episode = 0, title = "Two")))
        assertEquals(listOf(1, 2), labels.map { it.number })
    }
}
