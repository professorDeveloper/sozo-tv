package com.saikou.sozo_tv.domain.player

/**
 * A link may be ready, or a question answered, after Home or standby. Nothing may sound from behind
 * another screen, so until the viewer is back it is only remembered that the episode should play.
 */
class PlayOnReturn {

    private var inFront = false

    var waiting = false
        private set

    /** Whether the player may play right now. */
    fun start(play: Boolean): Boolean {
        if (!inFront) waiting = play
        return inFront && play
    }

    /** [wanted]: it played, or was about to. An episode the viewer paused stays paused. */
    fun left(wanted: Boolean) {
        inFront = false
        waiting = wanted
    }

    fun back(): Boolean {
        inFront = true
        return waiting.also { waiting = false }
    }
}
