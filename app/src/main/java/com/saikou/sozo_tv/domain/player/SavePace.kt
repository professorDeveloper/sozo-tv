package com.saikou.sozo_tv.domain.player

import kotlin.math.abs

/** When to write the viewer's place down during playback, so that a power cut costs seconds. */
class SavePace {

    private var positionMs = 0L
    private var atMs = 0L

    fun saved(positionMs: Long, nowMs: Long) {
        this.positionMs = positionMs
        atMs = nowMs
    }

    /** A jump along the time bar is due at once, but a run of jumps is written only now and then. */
    fun due(positionMs: Long, nowMs: Long): Boolean =
        abs(positionMs - this.positionMs) >= STEP_MS && nowMs - atMs >= GAP_MS

    private companion object {
        const val STEP_MS = 20_000L
        const val GAP_MS = 5_000L
    }
}
