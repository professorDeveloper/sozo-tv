package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.parser.models.VideoOption

/**
 * What the player does by itself when a video fails: the episode's other links, then one fresh
 * set of links from the source, then the error card.
 *
 * Every link is tried once per set and the whole search is bounded in count and in time. Only the
 * viewer's own choice, a new episode or a long healthy stretch starts it over.
 */
class RecoveryLadder(private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 }) {

    sealed class Step {
        data class OtherLink(val index: Int) : Step()
        object FreshLinks : Step()
        object Offline : Step()
        object GiveUp : Step()
    }

    private val deadUrls = mutableSetOf<String>()

    /** Formats this TV cannot decode stay out even when a fresh link to them arrives. */
    private val undecodable = mutableSetOf<String>()

    private var wantedKey: String? = null
    private var wantedLabel: String? = null
    private var begunAt: Long? = null
    private var switches = 0
    private var refreshed = false
    private var linkTrouble = false
    private var playedMs = 0L

    @Synchronized
    fun failed(
        kind: PlayerErrorPolicy.Kind,
        options: List<VideoOption>,
        index: Int,
        online: Boolean,
    ): Step {
        playedMs = 0
        val codec = kind == PlayerErrorPolicy.Kind.CODEC
        // A host's answer or a decoder's refusal did reach the TV, whatever the system reports.
        if (!online && !codec && kind != PlayerErrorPolicy.Kind.SOURCE) return Step.Offline
        remember(options, index)
        if (begunAt == null) begunAt = clockMs()
        options.getOrNull(index)?.let {
            deadUrls += it.videoUrl
            if (codec) undecodable += keyOf(options, index)
        }
        if (!codec) linkTrouble = true

        if (switches < MAX_SWITCHES && !outOfTime()) {
            SourceSelection.next(options, index, deadUrls, codec)?.let {
                switches++
                return Step.OtherLink(it)
            }
        }
        if (linkTrouble && !refreshed) {
            refreshed = true
            return Step.FreshLinks
        }
        return Step.GiveUp
    }

    /** A link that never became a stream (a dead page, a refused torrent): the one to try instead. */
    @Synchronized
    fun unresolved(options: List<VideoOption>, index: Int): Int? {
        remember(options, index)
        options.getOrNull(index)?.let { deadUrls += it.videoUrl }
        linkTrouble = true
        return if (outOfTime()) null else SourceSelection.next(options, index, deadUrls, false)
    }

    /** Fresh links arrived: the one the viewer had if it is still offered, else the closest. */
    @Synchronized
    fun adopt(fresh: List<VideoOption>, maxHeight: Int?): Int {
        fresh.indices.filter { keyOf(fresh, it) in undecodable }
            .forEach { deadUrls += fresh[it].videoUrl }
        val index = fresh.indices.firstOrNull { keyOf(fresh, it) == wantedKey }
            ?: SourceSelection.initial(fresh, wantedLabel, 0, maxHeight)
        if (fresh.isEmpty() || keyOf(fresh, index) !in undecodable) return index
        return SourceSelection.next(fresh, index, deadUrls, true) ?: index
    }

    /** The viewer pressed Retry, which itself asks for fresh links; no second refresh follows it. */
    @Synchronized
    fun retry(options: List<VideoOption>, index: Int) {
        val key = wantedKey
        val label = wantedLabel
        reset()
        wantedKey = key
        wantedLabel = label
        remember(options, index)
        refreshed = true
        linkTrouble = true
    }

    /** Called while the video really plays: after a long stretch a failure is a new problem. */
    @Synchronized
    fun played(ms: Long) {
        if (wantedKey == null) return
        playedMs += ms
        begunAt = begunAt?.plus(ms)
        if (playedMs >= HEALTHY_MS) reset()
    }

    @Synchronized
    fun reset() {
        deadUrls.clear()
        undecodable.clear()
        wantedKey = null
        wantedLabel = null
        begunAt = null
        switches = 0
        refreshed = false
        linkTrouble = false
        playedMs = 0
    }

    private fun remember(options: List<VideoOption>, index: Int) {
        if (wantedKey != null || index !in options.indices) return
        wantedKey = keyOf(options, index)
        wantedLabel = SourceSelection.label(options[index])
    }

    private fun outOfTime(): Boolean = begunAt?.let { clockMs() - it >= MAX_SEARCH_MS } ?: false

    /** Addresses change with every resolve; the label and its place among equals do not. */
    private fun keyOf(options: List<VideoOption>, index: Int): String {
        val label = SourceSelection.label(options[index])
        return "$label#${(0 until index).count { SourceSelection.label(options[it]) == label }}"
    }

    companion object {
        const val MAX_SWITCHES = 8
        const val MAX_SEARCH_MS = 60_000L
        const val HEALTHY_MS = 120_000L
    }
}
