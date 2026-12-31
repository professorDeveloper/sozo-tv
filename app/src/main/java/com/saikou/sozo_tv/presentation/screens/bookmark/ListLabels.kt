package com.saikou.sozo_tv.presentation.screens.bookmark

import androidx.annotation.StringRes
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.remote.lists.UserListKind

@get:StringRes
val UserListKind.label: Int
    get() = when (this) {
        UserListKind.FAVORITES -> R.string.my_list
        UserListKind.WATCHING -> R.string.list_watching
        UserListKind.WATCH_LATER -> R.string.list_watch_later
        UserListKind.WATCHED -> R.string.list_watched
        UserListKind.DROPPED -> R.string.list_dropped
    }
