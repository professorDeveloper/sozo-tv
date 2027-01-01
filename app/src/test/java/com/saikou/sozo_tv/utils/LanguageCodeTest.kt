package com.saikou.sozo_tv.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageCodeTest {

    @Test
    fun `an older Android's name for Indonesian is the one the app offers`() {
        assertEquals("id", currentCode("in"))
        assertEquals("id", currentCode("id"))
    }

    @Test
    fun `other languages are left alone`() {
        listOf("uz", "ru", "en", "").forEach { assertEquals(it, currentCode(it)) }
    }
}
