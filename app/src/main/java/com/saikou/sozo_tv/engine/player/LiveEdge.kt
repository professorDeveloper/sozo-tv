package com.saikou.sozo_tv.engine.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player

/** Keeps a live channel on what is being broadcast now. */
class LiveEdge(private val player: Player) {

    private var rejoined = false

    fun onReady() {
        rejoined = false
    }

    /** Home and standby stop the player, and a stopped one ignores play until it is prepared again. */
    fun play() {
        if (player.playbackState == Player.STATE_IDLE) {
            if (player.isCurrentMediaItemLive) player.seekToDefaultPosition()
            player.prepare()
        }
        player.play()
    }

    /** True when the channel only ran on while it was paused, so there is nothing to tell the viewer. */
    fun rejoin(error: PlaybackException): Boolean {
        if (error.errorCode != PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW || rejoined) return false
        rejoined = true
        player.seekToDefaultPosition()
        player.prepare()
        return true
    }
}
