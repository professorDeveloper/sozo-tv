package com.saikou.sozo_tv.domain.model

import com.animestudios.animeapp.type.MediaSource
import com.saikou.sozo_tv.data.model.anilist.CoverImage

data class DetailModel(
    val id: Int,
    val malId: Int,
    val coverImage: CoverImage,
    val bannerImage: String,
    val description: String,
    val title: String,

    val episodes: Int?,
    val genres: List<String?>?,
    val extraLinks: List<String?>?,
    val studios: List<String?>?,
    val seasonYear: Int?,
    val mediaSource: MediaSource?,
    val airingSchedule: AiringSchedule = AiringSchedule(),
    val isAdult: Boolean = false,
    val isSeries: Boolean = false,
    /** False when the source has nothing to play for this title; [playableReason] says why. */
    val playable: Boolean = true,
    val playableReason: String? = null,
    /** The source and page behind [id], as the engine names them. */
    val provider: String = "",
    val contentUrl: String = "",
)
