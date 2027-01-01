package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.utils.currentCode
import java.util.Locale

object TranslationTarget {

    fun forLocale(locale: Locale): String {
        val code = currentCode(locale.language)
        return if (code.isBlank() || code == "en") "uz" else code
    }

    fun displayName(code: String): String {
        val name = runCatching { Locale.forLanguageTag(code).displayLanguage }.getOrNull().orEmpty()
        if (name.isBlank() || name.equals(code, ignoreCase = true)) return code.uppercase(Locale.ROOT)
        return name.replaceFirstChar { it.uppercase() }
    }
}
