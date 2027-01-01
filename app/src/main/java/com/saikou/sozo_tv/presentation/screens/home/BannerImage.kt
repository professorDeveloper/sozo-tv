package com.saikou.sozo_tv.presentation.screens.home

import com.saikou.sozo_tv.utils.LocalData

/** Where a banner's picture is: TMDB gives only the end of the address, every other source all of it. */
internal fun bannerAddress(image: String): String =
    if (image.startsWith("/") && !image.startsWith("//")) LocalData.IMDB_BACKDROP_PATH + image.removePrefix("/")
    else image
