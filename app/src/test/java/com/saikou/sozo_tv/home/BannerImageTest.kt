package com.saikou.sozo_tv.home

import com.saikou.sozo_tv.presentation.screens.home.bannerAddress
import org.junit.Assert.assertEquals
import org.junit.Test

class BannerImageTest {

    @Test
    fun `a complete address is left alone, whatever the title is`() {
        assertEquals("https://cdn.test/a.jpg", bannerAddress("https://cdn.test/a.jpg"))
        assertEquals("//cdn.test/a.jpg", bannerAddress("//cdn.test/a.jpg"))
    }

    @Test
    fun `only the end of a TMDB address gets the rest of it`() {
        assertEquals("https://image.tmdb.org/t/p/w1280/abc.jpg", bannerAddress("/abc.jpg"))
    }
}
