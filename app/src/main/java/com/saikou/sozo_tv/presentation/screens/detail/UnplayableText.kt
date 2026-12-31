package com.saikou.sozo_tv.presentation.screens.detail

import androidx.annotation.StringRes
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.domain.detail.Unplayable
import com.saikou.sozo_tv.domain.player.SourceReason
import com.saikou.sozo_tv.utils.words

/** @param reason what the server sent along with "not playable". */
@StringRes
fun Unplayable.words(reason: String?): Int = when (this) {
    Unplayable.MOVED_TO_APP -> R.string.unplayable_moved_to_app
    Unplayable.NO_PLAYER -> R.string.unplayable_no_player
    Unplayable.OTHER -> SourceReason.known(reason?.substringBefore(':')?.trim(), reason.orEmpty())
        ?.takeIf { it != SourceReason.Known.NO_VIDEO }?.words ?: R.string.unplayable_other
}
