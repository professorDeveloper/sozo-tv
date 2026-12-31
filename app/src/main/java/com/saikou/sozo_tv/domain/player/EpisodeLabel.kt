package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.parser.models.Data

/**
 * What an episode is called in a list.
 *
 * [season] is null when the show has one season, [title] when the source only repeats the number.
 * [single] is an entry with nothing to number: a film.
 */
data class EpisodeLabel(
    val season: Int?,
    val number: Int,
    val title: String?,
    val single: Boolean = false,
) {
    companion object {
        private const val SEASON = """(?:seasons?|temporada|saison|staffel|seizoen|sezon|musim|сезон|fasl|mavsum)"""
        private const val EPISODE =
            """(?:episodes?|épisode|episodio|episódio|cap[ií]tulo|folge|aflevering|bölüm|серия|серии|эпизод|qism|seriya|eps?|e)"""
        private const val NUMBER = """\d{1,4}(?!\d|[.,]\d)"""

        /** The ways a label opens by saying which season and episode it is. */
        private val PREFIXES = listOf(
            """s\s*$NUMBER\s*[.:\-_ ]?\s*e\s*$NUMBER""",
            """\d{1,2}x$NUMBER""",
            """$SEASON\s*[:.\-]?\s*$NUMBER""",
            """$NUMBER\s*[-.]?\s*$SEASON(?!\p{L})""",
            """$EPISODE\s*[.:\-#№]?\s*$NUMBER""",
            """$NUMBER\s*[-.]?\s*$EPISODE(?!\p{L})""",
            """第\s*\d+\s*[話话集回]""",
        ).map { Regex("^$it", RegexOption.IGNORE_CASE) }

        private val NUMBERED_END = Regex("""(?<!\p{L})$EPISODE\s*[.:\-#№]?\s*($NUMBER)$""", RegexOption.IGNORE_CASE)
        private val SEPARATORS = charArrayOf(' ', '\t', '\u00A0', '-', '–', '—', ':', '.', ',', '|', '·', '•', '/')
        private val PLAIN_NUMBER = Regex("""^0*(\d{1,4})\s*[-–—:.|·•)]\s*(?=\D)""")
        private val GENERIC = setOf(
            "play", "movie", "film", "full", "full movie", "watch", "watch now", "watch live",
            "фильм", "película", "pelicula", "kino",
        )

        fun of(episodes: List<Data>): List<EpisodeLabel> = episodes.mapIndexed { index, data ->
            val raw = data.episode?.takeIf { it > 0 }
            val number = data.place?.episode ?: raw ?: (index + 1)
            val title = name(data.title, setOfNotNull(raw, number))
            val single = episodes.size == 1 && number <= 1 && data.place == null && !isNumbered(data.title)
            EpisodeLabel(data.place?.season, number, title, single)
        }

        private fun isNumbered(label: String?): Boolean {
            val text = label?.trim().orEmpty()
            return text.isEmpty() || text.toIntOrNull() != null ||
                PREFIXES.any { it.containsMatchIn(text) } || NUMBERED_END.containsMatchIn(text)
        }

        /** [label] without the part that only repeats [numbers]; null when nothing is left. */
        internal fun name(label: String?, numbers: Set<Int>): String? {
            val full = label?.trim().orEmpty()
            if (full.isEmpty() || full.lowercase() in GENERIC) return null
            NUMBERED_END.find(full)?.let { if (it.groupValues[1].toInt() in numbers) return null }
            var rest = full
            while (true) {
                val match = PREFIXES.firstNotNullOfOrNull { it.find(rest) } ?: break
                rest = rest.substring(match.value.length).trimStart(*SEPARATORS)
            }
            PLAIN_NUMBER.find(rest)?.let { if (it.groupValues[1].toInt() in numbers) rest = rest.substring(it.value.length) }
            rest = rest.trim()
            return when {
                rest.isEmpty() -> null
                rest.toIntOrNull()?.let { it in numbers } == true -> null
                // "Episode 1-2", "Episode 3 and 4": cutting the front off would leave nonsense.
                rest != full && (rest.none(Char::isLetter) || rest.first() in "&+~" || rest.first().isLowerCase()) -> full
                else -> rest
            }
        }
    }
}
