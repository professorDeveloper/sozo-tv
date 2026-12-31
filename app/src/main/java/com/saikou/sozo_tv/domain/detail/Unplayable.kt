package com.saikou.sozo_tv.domain.detail

/** Why a title that has a page has nothing behind it to play. */
enum class Unplayable {
    MOVED_TO_APP, NO_PLAYER, OTHER;

    companion object {
        /** @param reason a code, a code and a message after a colon, or a sentence of the source's own. */
        fun from(playable: Boolean, reason: String?): Unplayable? {
            if (playable) return null
            return when (reason?.substringBefore(':')?.trim()) {
                // It only means there is no single film: the episodes play.
                "SOURCE_IS_SERIES" -> null
                "SOURCE_MOVED_TO_APP" -> MOVED_TO_APP
                "SOURCE_NO_PLAYER" -> NO_PLAYER
                else -> OTHER
            }
        }
    }
}
