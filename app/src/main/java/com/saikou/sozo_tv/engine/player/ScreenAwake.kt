package com.saikou.sozo_tv.engine.player

import android.view.Window
import android.view.WindowManager
import androidx.media3.common.Player

/**
 * Holds off the screensaver only while a video plays or is about to. A paused picture, an error
 * page or the end card left on overnight would burn into the panel.
 */
class ScreenAwake(private val window: Window) : Player.Listener {

    override fun onEvents(player: Player, events: Player.Events) {
        if (!events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED)) return
        if (needed(player.playWhenReady, player.playbackState)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    companion object {
        fun needed(playWhenReady: Boolean, state: Int): Boolean =
            playWhenReady && (state == Player.STATE_READY || state == Player.STATE_BUFFERING)
    }
}
