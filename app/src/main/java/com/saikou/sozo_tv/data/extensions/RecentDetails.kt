package com.saikou.sozo_tv.data.extensions

import android.os.SystemClock

/**
 * The titles opened in the last few minutes. The title's own screen, the episode screen and each
 * of its tabs ask for the same page, and a long series is dozens of requests every time.
 */
internal class RecentDetails(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private class Kept(val detail: ExtDetail, val at: Long)

    private val kept = object : LinkedHashMap<String, Kept>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Kept>?) = size > MAX
    }

    @Synchronized
    fun get(provider: String, url: String): ExtDetail? =
        kept[key(provider, url)]?.takeIf { now() - it.at < KEEP_MS }?.detail

    /** Only a page with something to play: anything less may be a source having a bad minute. */
    @Synchronized
    fun keep(provider: String, url: String, detail: ExtDetail) {
        if (detail.episodes.isEmpty() || detail.episodesError != null || !detail.playable) return
        kept[key(provider, url)] = Kept(detail, now())
    }

    @Synchronized
    fun forget() = kept.clear()

    private fun key(provider: String, url: String) = "$provider|$url"

    companion object {
        const val KEEP_MS = 5 * 60_000L
        const val MAX = 4
    }
}
