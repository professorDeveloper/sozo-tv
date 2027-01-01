package com.saikou.sozo_tv.presentation.screens.search

import com.saikou.sozo_tv.data.extensions.SearchLegStatus

/** What stands where the results go. */
enum class SearchFace {
    RESULTS, RUNNING, NOTHING_FOUND, FAILED;

    companion object {
        fun of(found: Int, loading: Boolean, failed: Boolean): SearchFace = when {
            found > 0 -> RESULTS
            loading -> RUNNING
            failed -> FAILED
            else -> NOTHING_FOUND
        }

        /** Not one source answered, which says nothing about whether the title exists. */
        fun unanswered(legs: List<SearchLegStatus>): Boolean =
            legs.isNotEmpty() && legs.all { it == SearchLegStatus.ERROR || it == SearchLegStatus.TIMEOUT }
    }
}
