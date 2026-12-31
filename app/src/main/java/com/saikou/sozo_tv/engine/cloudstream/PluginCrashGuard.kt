package com.saikou.sozo_tv.engine.cloudstream

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Keeps an extension's own posted work from closing the app.
 *
 * [PluginHost] catches what a plugin throws while it is being called. What a plugin posts to the
 * main thread, or runs on a thread of its own, throws with nobody above it: StreamBoost did so
 * twenty seconds after every launch.
 */
object PluginCrashGuard {
    private const val TAG = "PluginCrashGuard"
    private val loaders = CopyOnWriteArrayList<WeakReference<ClassLoader>>()

    fun watch(loader: ClassLoader) {
        loaders.removeAll { it.get() == null }
        loaders.add(WeakReference(loader))
    }

    /** Call once, after the crash reporter has put its own handler in place. */
    fun install() {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        val main = Looper.getMainLooper().thread
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (thread !== main && isFromPlugin(error)) Log.e(TAG, "extension thread ${thread.name} failed", error)
            else next?.uncaughtException(thread, error)
        }
        Handler(Looper.getMainLooper()).post {
            while (true) {
                try {
                    Looper.loop()
                    return@post
                } catch (error: Throwable) {
                    if (!isFromPlugin(error)) throw error
                    Log.e(TAG, "extension failed on the main thread", error)
                }
            }
        }
    }

    /** Whether an extension's code is on the stack of [error] or of what caused it. */
    internal fun isFromPlugin(error: Throwable): Boolean {
        if (error is OutOfMemoryError) return false
        val alive = loaders.mapNotNull { it.get() }
        if (alive.isEmpty()) return false
        return generateSequence(error) { it.cause }.take(8)
            .flatMap { it.stackTrace.asSequence() }
            .map { it.className }.distinct()
            .any { name -> alive.any { it.defines(name) } }
    }

    private fun ClassLoader.defines(name: String): Boolean =
        runCatching { loadClass(name).classLoader === this }.getOrDefault(false)
}
