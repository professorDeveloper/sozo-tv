package com.saikou.sozo_tv.data.model

import java.text.Collator
import java.util.Locale

/** [this] with the names the viewer's own language has for them, in that language's order. */
fun List<Country>.namedFor(locale: Locale): List<Country> {
    val order = Collator.getInstance(locale)
    return map { country ->
        val name = Locale("", country.code).getDisplayCountry(locale)
        if (name.isBlank() || name.equals(country.code, ignoreCase = true)) country else country.copy(name = name)
    }.sortedWith { a, b -> order.compare(a.name, b.name) }
}
