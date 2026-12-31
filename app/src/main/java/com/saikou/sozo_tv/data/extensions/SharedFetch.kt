package com.saikou.sozo_tv.data.extensions

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * One request for everyone who asks while it runs, and its answer for everyone after that.
 * An answer that is not [good] goes to those who waited for it, and the next one asks again.
 *
 * The request belongs to [scope]: whoever asked first may leave without taking it from the rest.
 */
internal class SharedFetch<T : Any>(
    private val scope: CoroutineScope,
    private val good: (T) -> Boolean,
) {
    private class Running<T>(val key: String) {
        lateinit var job: Deferred<T>
    }

    private var running: Running<T>? = null
    private var kept: Pair<String, T>? = null

    suspend fun get(key: String, fetch: suspend () -> T): T {
        val job = synchronized(this) {
            kept?.let { if (it.first == key) return it.second }
            running?.takeIf { it.key == key }?.job ?: start(key, fetch)
        }
        return job.await()
    }

    private fun start(key: String, fetch: suspend () -> T): Deferred<T> {
        val mine = Running<T>(key)
        mine.job = scope.async(start = CoroutineStart.LAZY) {
            var answer: T? = null
            try {
                fetch().also { answer = it }
            } finally {
                finish(mine, answer)
            }
        }
        running = mine
        return mine.job
    }

    private fun finish(mine: Running<T>, answer: T?) = synchronized(this) {
        // Forgotten or replaced meanwhile: too late to be anybody's answer but the waiting ones'.
        if (running !== mine) return@synchronized
        running = null
        if (answer != null && good(answer)) kept = mine.key to answer
    }

    @Synchronized
    fun forget() {
        running = null
        kept = null
    }
}
