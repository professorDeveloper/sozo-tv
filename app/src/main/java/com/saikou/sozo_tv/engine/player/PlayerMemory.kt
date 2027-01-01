package com.saikou.sozo_tv.engine.player

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl

/**
 * The player keeps what it has downloaded on the app's own heap, and its default limit of about
 * 140 MB is more than the whole heap of a 1 GB box.
 */
@OptIn(UnstableApi::class)
object PlayerMemory {

    private const val MB = 1024 * 1024
    private const val LEAST_MB = 24
    private const val MOST_MB = 128

    fun loadControl(context: Context): DefaultLoadControl.Builder = DefaultLoadControl.Builder()
        .setTargetBufferBytes(bufferBytes(context.getSystemService(ActivityManager::class.java).memoryClass))

    /** A third of the heap: the rest is for the screens, the pictures and the plugins. */
    internal fun bufferBytes(memoryClassMb: Int): Int =
        (memoryClassMb / 3).coerceIn(LEAST_MB, MOST_MB) * MB
}
