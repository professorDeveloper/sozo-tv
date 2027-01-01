package com.saikou.sozo_tv.engine.player

import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The player as the media session sees it. It holds one episode at a time, so on its own "next" has
 * nowhere to go and "previous" starts the same episode over; here both mean the neighbouring episode.
 */
@OptIn(UnstableApi::class)
class EpisodeKeysPlayer(player: Player, private val onStep: (Int) -> Unit) : ForwardingSimpleBasePlayer(player) {

    override fun getState(): State = super.getState().let { state ->
        state.buildUpon()
            .setAvailableCommands(state.availableCommands.buildUpon().addAll(*COMMANDS).build())
            .build()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val step = stepOfCommand(seekCommand) ?: return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        onStep(step)
        return Futures.immediateVoidFuture()
    }

    companion object {
        private val COMMANDS = intArrayOf(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        )

        fun stepOfCommand(seekCommand: Int): Int? = when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> 1
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> -1
            else -> null
        }

        fun stepOfKey(keyCode: Int): Int? = when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> 1
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> -1
            else -> null
        }
    }
}
