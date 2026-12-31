package com.saikou.sozo_tv.player

import com.saikou.sozo_tv.domain.player.PlayerErrorPolicy.Kind
import com.saikou.sozo_tv.domain.player.RecoveryLadder
import com.saikou.sozo_tv.domain.player.RecoveryLadder.Step
import com.saikou.sozo_tv.parser.models.AudioType
import com.saikou.sozo_tv.parser.models.VideoOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryLadderTest {

    private var now = 0L
    private val ladder = RecoveryLadder { now }

    private fun option(url: String, server: String = "A", quality: String = "1080p") =
        VideoOption(url, server, quality, AudioType.SUB, quality, false, fullText = quality)

    private val links = listOf(option("a1", "A"), option("b1", "B"), option("c1", "C"))
    private fun fresh() = listOf(option("a2", "A"), option("b2", "B"), option("c2", "C"))

    @Test
    fun `every kind of failure tries the other links, then fresh ones, then gives up`() {
        for (kind in listOf(Kind.SOURCE, Kind.NETWORK, Kind.GENERIC)) {
            val ladder = RecoveryLadder { now }
            assertEquals(Step.OtherLink(1), ladder.failed(kind, links, 0, online = true))
            assertEquals(Step.OtherLink(2), ladder.failed(kind, links, 1, online = true))
            assertEquals(Step.FreshLinks, ladder.failed(kind, links, 2, online = true))

            val again = fresh()
            assertEquals("the link the viewer had comes first", 0, ladder.adopt(again, null))
            assertEquals(Step.OtherLink(1), ladder.failed(kind, again, 0, online = true))
            assertEquals(Step.OtherLink(2), ladder.failed(kind, again, 1, online = true))
            assertEquals(Step.GiveUp, ladder.failed(kind, again, 2, online = true))
        }
    }

    @Test
    fun `the only link is asked for again before giving up`() {
        val one = listOf(option("a1"))
        assertEquals(Step.FreshLinks, ladder.failed(Kind.NETWORK, one, 0, online = true))
        assertEquals(0, ladder.adopt(listOf(option("a2")), null))
        assertEquals(Step.GiveUp, ladder.failed(Kind.NETWORK, listOf(option("a2")), 0, online = true))
    }

    @Test
    fun `nothing is switched or used up while the device is offline`() {
        repeat(20) { assertEquals(Step.Offline, ladder.failed(Kind.NETWORK, links, 0, online = false)) }
        assertEquals(Step.OtherLink(1), ladder.failed(Kind.NETWORK, links, 0, online = true))
    }

    @Test
    fun `a host that answered was reached, whatever the system says about the network`() {
        assertEquals(Step.OtherLink(1), ladder.failed(Kind.SOURCE, links, 0, online = false))
    }

    @Test
    fun `fresh links bring back the viewer's own choice wherever it now stands`() {
        ladder.failed(Kind.NETWORK, links, 1, online = true)
        ladder.failed(Kind.NETWORK, links, 0, online = true)
        ladder.failed(Kind.NETWORK, links, 2, online = true)
        val reordered = listOf(option("c2", "C"), option("a2", "A"), option("b2", "B"))
        assertEquals(2, ladder.adopt(reordered, null))
    }

    @Test
    fun `when the choice is gone its server is kept at another quality`() {
        ladder.failed(Kind.NETWORK, listOf(option("d1", "Dub", "1080p")), 0, online = true)
        val offered = listOf(option("s2", "Sub", "1080p"), option("d2", "Dub", "720p"))
        assertEquals(1, ladder.adopt(offered, null))
    }

    @Test
    fun `a server that sends the same dead links again cannot start a loop`() {
        var index = 0
        var steps = 0
        while (true) {
            val step = ladder.failed(Kind.SOURCE, links, index, online = true)
            assertTrue("endless", ++steps < 20)
            index = when (step) {
                is Step.OtherLink -> step.index
                Step.FreshLinks -> ladder.adopt(links, null)
                else -> break
            }
        }
        assertEquals(4, steps)
    }

    @Test
    fun `a long list is not tried to its end`() {
        val many = List(40) { option("u$it", "S$it") }
        var index = 0
        var switches = 0
        while (true) {
            val step = ladder.failed(Kind.SOURCE, many, index, online = true)
            if (step is Step.OtherLink) { index = step.index; switches++ } else break
        }
        assertEquals(RecoveryLadder.MAX_SWITCHES, switches)
    }

    @Test
    fun `slow failures run out of time before they run out of links`() {
        assertEquals(Step.OtherLink(1), ladder.failed(Kind.NETWORK, links, 0, online = true))
        now += RecoveryLadder.MAX_SEARCH_MS
        assertEquals(Step.FreshLinks, ladder.failed(Kind.NETWORK, links, 1, online = true))
        assertEquals(Step.GiveUp, ladder.failed(Kind.NETWORK, fresh(), 0, online = true))
    }

    @Test
    fun `time spent watching is not time spent searching`() {
        assertEquals(Step.OtherLink(1), ladder.failed(Kind.NETWORK, links, 0, online = true))
        repeat(90) {
            now += 1_000
            ladder.played(1_000)
        }
        assertEquals(Step.OtherLink(2), ladder.failed(Kind.NETWORK, links, 1, online = true))
    }

    @Test
    fun `a format this TV cannot decode is not asked for again`() {
        val hevc = listOf(option("a1", "A", "2160p"))
        assertEquals(Step.GiveUp, ladder.failed(Kind.CODEC, hevc, 0, online = true))
    }

    @Test
    fun `an undecodable link stays out of the fresh set`() {
        assertEquals(Step.OtherLink(1), ladder.failed(Kind.CODEC, links, 0, online = true))
        assertEquals(Step.OtherLink(2), ladder.failed(Kind.NETWORK, links, 1, online = true))
        assertEquals(Step.FreshLinks, ladder.failed(Kind.NETWORK, links, 2, online = true))
        val again = fresh()
        assertTrue(ladder.adopt(again, null) != 0)
        ladder.failed(Kind.NETWORK, again, 1, online = true)
        assertEquals(Step.GiveUp, ladder.failed(Kind.NETWORK, again, 2, online = true))
    }

    @Test
    fun `a pressed Retry is the fresh set and keeps the choice`() {
        ladder.failed(Kind.NETWORK, links, 1, online = true)
        ladder.failed(Kind.NETWORK, links, 0, online = true)
        ladder.retry(links, 2)
        val again = fresh()
        assertEquals("the link from before the trouble, not the last one tried", 1, ladder.adopt(again, null))
        assertEquals(Step.OtherLink(0), ladder.failed(Kind.NETWORK, again, 1, online = true))
        assertEquals(Step.OtherLink(2), ladder.failed(Kind.NETWORK, again, 0, online = true))
        assertEquals(Step.GiveUp, ladder.failed(Kind.NETWORK, again, 2, online = true))
    }

    @Test
    fun `only a long healthy stretch makes a failure a new problem`() {
        val one = listOf(option("a1"))
        assertEquals(Step.FreshLinks, ladder.failed(Kind.NETWORK, one, 0, online = true))
        ladder.played(RecoveryLadder.HEALTHY_MS - 1_000)
        assertEquals(Step.GiveUp, ladder.failed(Kind.NETWORK, one, 0, online = true))
        ladder.played(1_000)
        assertEquals("the stretch starts over", Step.GiveUp, ladder.failed(Kind.NETWORK, one, 0, online = true))
        ladder.played(RecoveryLadder.HEALTHY_MS)
        assertEquals(Step.FreshLinks, ladder.failed(Kind.NETWORK, one, 0, online = true))
    }

    @Test
    fun `a page that gave no stream is skipped now and later`() {
        assertEquals(1, ladder.unresolved(links, 0))
        assertEquals(2, ladder.unresolved(links, 1))
        assertNull(ladder.unresolved(links, 2))
        assertEquals(Step.FreshLinks, ladder.failed(Kind.NETWORK, links, 2, online = true))
    }
}
