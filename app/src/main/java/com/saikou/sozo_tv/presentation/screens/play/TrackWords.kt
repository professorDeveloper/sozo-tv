package com.saikou.sozo_tv.presentation.screens.play

import android.content.Context
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.domain.player.NativeTracks

fun Context.trackWords() = NativeTracks.Words(
    unknown = getString(R.string.track_unknown),
    mono = getString(R.string.track_mono),
    stereo = getString(R.string.track_stereo),
    audioDescription = getString(R.string.track_audio_description),
    forced = getString(R.string.track_forced),
    locale = resources.configuration.locales[0],
)
