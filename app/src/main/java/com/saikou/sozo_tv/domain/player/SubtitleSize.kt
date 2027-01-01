package com.saikou.sozo_tv.domain.player

import kotlin.math.roundToInt

/** Subtitle size as a percentage of what the player draws when nothing was chosen. */
object SubtitleSize {

    const val DEFAULT = 100
    const val LEAST = 40
    const val MOST = 200

    fun percentOf(textPx: Float, defaultPx: Float): Int =
        (textPx / defaultPx * DEFAULT).roundToInt().coerceIn(LEAST, MOST)
}
