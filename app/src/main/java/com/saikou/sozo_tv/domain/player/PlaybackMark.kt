package com.saikou.sozo_tv.domain.player

/**
 * Where the viewer is. The player forgets it as soon as a dead link is taken out, which is exactly
 * when the next link needs it, and when leaving would otherwise save nothing.
 */
class PlaybackMark {

    var positionMs = 0L
        private set
    var durationMs = 0L
        private set

    /** Another episode: nothing of the last one may be saved under it. */
    fun clear() {
        positionMs = 0
        durationMs = 0
    }

    /** The viewer sought, or a link is opened at [positionMs]. Zero is a real answer here. */
    fun moveTo(positionMs: Long) {
        this.positionMs = positionMs.coerceAtLeast(0)
    }

    /** What the player reports; an empty player reports zero, which says nothing. */
    fun seen(positionMs: Long, durationMs: Long) {
        if (positionMs > 0) this.positionMs = positionMs
        if (durationMs > 0) this.durationMs = durationMs
    }
}
