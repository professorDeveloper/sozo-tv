package com.saikou.sozo_tv.data.repository

import com.saikou.sozo_tv.domain.detail.Trailer
import com.saikou.sozo_tv.engine.server.ApisozoClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TrailerRepository(private val api: ApisozoClient = ApisozoClient()) {

    suspend fun find(title: String, year: Int?, isSeries: Boolean): String? {
        val name = title.trim().takeIf { it.length >= MIN_TITLE } ?: return null
        return withContext(Dispatchers.IO) {
            Trailer.youtubeId(
                api.get(
                    "/contents/trailer",
                    mapOf(
                        "title" to name,
                        "year" to year?.takeIf { it > 0 }?.toString(),
                        "type" to if (isSeries) "tv" else "movie",
                    ),
                )
            )
        }
    }

    private companion object {
        /** The server refuses anything shorter. */
        const val MIN_TITLE = 2
    }
}
