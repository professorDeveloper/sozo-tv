package com.saikou.sozo_tv.engine.player

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer

/**
 * Subtitle timing for tracks inside the video. A subtitle file is shifted while it is prepared; a
 * track in the stream can only be shifted while it is drawn.
 */
@UnstableApi
class DelayedTextRenderer(
    renderer: Renderer,
    private val delayMs: () -> Long,
) : ForwardingRenderer(renderer) {

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) =
        super.render(positionUs - delayMs() * 1_000, elapsedRealtimeUs)

    // The player tells only a bare TextRenderer where the video ends. Behind this wrapper, a
    // subtitle file longer than the video would keep the episode from ever ending.
    override fun isEnded(): Boolean = super.isEnded() || hasReadStreamToEnd()
}
