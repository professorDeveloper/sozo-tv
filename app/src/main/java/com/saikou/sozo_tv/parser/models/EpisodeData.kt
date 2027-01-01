package com.saikou.sozo_tv.parser.models

import com.saikou.sozo_tv.domain.player.EpisodePlace
import com.saikou.sozo_tv.domain.player.Following

data class EpisodeData(
    val current_page: Int?,
    val `data`: List<Data>?,
    val from: Int?,
    val last_page: Int?,
    val next_page_url: String?,
    val per_page: Int,
    val prev_page_url: String?,
    val to: Int,
    val total: Int,
    /** False when the source has nothing to play for this title; [playableReason] says why. */
    val playable: Boolean = true,
    val playableReason: String? = null,
    /** The lists to choose from, by key with their lengths, and the one [data] is from. */
    val voices: List<Pair<String, Int>> = emptyList(),
    val voice: String? = null,
)


data class AnimePaheData(
    val current_page: Int,
    val `data`: List<DataD>,
    val from: Int,
    val last_page: Int,
    val per_page: Int,
    val to: Int,
    val total: Int
)

data class DataD(
    val episodes: Int,
    val id: Int?,
    val poster: String?,
    val score: Double?,
    val season: String?,
    val session: String?,
    val status: String?,
    val title: String?,
    val type: String?,
    val year: Int?
)

data class Data(
    val anime_id: Int? = null,
    val audio: String? = null,
    val created_at: String? = null,
    val disc: String? = null,
    val duration: String? = null,
    val edition: String? = null,
    val episode: Int? = null,
    val episode2: Int? = null,
    val filler: Int? = null,
    val id: Int? = null,
    val session: String? = null,
    val snapshot: String? = null,
    val title: String? = null,
    /** 0 when the source does not say. */
    val season: Int = 0,
    val serverId: String = "",
    /** What the phone numbers this episode in its history. Only for server sources. */
    val historyNumber: Int? = null,
    /** Set only when the show has several seasons. Worked out from the whole list, not one page. */
    val place: EpisodePlace? = null,
    val following: Following? = null,
)