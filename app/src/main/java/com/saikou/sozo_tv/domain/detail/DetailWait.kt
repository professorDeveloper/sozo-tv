package com.saikou.sozo_tv.domain.detail

/** What a viewer waiting for a title is told. */
enum class DetailWait {
    LOADING,

    /** Still working: the viewer may go on waiting, start again or leave. */
    SLOW,

    /** The engine has given up, so nothing is coming. */
    OVER;

    companion object {
        const val SLOW_AFTER_MS = 10_000L

        /** The engine's own answer should arrive first; this only catches a load that never ends. */
        const val GRACE_MS = 5_000L

        fun at(elapsedMs: Long, engineTimeoutMs: Long): DetailWait = when {
            elapsedMs >= engineTimeoutMs + GRACE_MS -> OVER
            elapsedMs >= SLOW_AFTER_MS -> SLOW
            else -> LOADING
        }

        /** How long until [at] says something else, or null when it never will. */
        fun untilNext(elapsedMs: Long, engineTimeoutMs: Long): Long? =
            when (at(elapsedMs, engineTimeoutMs)) {
                LOADING -> SLOW_AFTER_MS - elapsedMs
                SLOW -> engineTimeoutMs + GRACE_MS - elapsedMs
                OVER -> null
            }
    }
}
