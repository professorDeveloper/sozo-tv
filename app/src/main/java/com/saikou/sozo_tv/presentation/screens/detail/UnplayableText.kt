package com.saikou.sozo_tv.presentation.screens.detail

import androidx.annotation.StringRes
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.domain.detail.Unplayable

@get:StringRes
val Unplayable.reason: Int
    get() = when (this) {
        Unplayable.MOVED_TO_APP -> R.string.unplayable_moved_to_app
        Unplayable.NO_PLAYER -> R.string.unplayable_no_player
        Unplayable.OTHER -> R.string.unplayable_other
    }
