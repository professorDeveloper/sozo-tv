package com.saikou.sozo_tv.data

import com.saikou.sozo_tv.data.model.Country
import com.saikou.sozo_tv.data.model.namedFor
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class CountryNamesTest {

    private val countries = listOf(Country("us", "United States"), Country("de", "Germany"), Country("xq", "Somewhere"))

    @Test
    fun `countries are named and ordered in the viewer's language`() {
        val named = countries.namedFor(Locale.forLanguageTag("ru"))
        assertEquals("Германия", named.single { it.code == "de" }.name)
        assertEquals(listOf("de", "us"), named.map { it.code }.filter { it != "xq" })
    }

    @Test
    fun `a code nobody has a name for keeps the one it came with`() {
        assertEquals("Somewhere", countries.namedFor(Locale.GERMAN).single { it.code == "xq" }.name)
    }
}
