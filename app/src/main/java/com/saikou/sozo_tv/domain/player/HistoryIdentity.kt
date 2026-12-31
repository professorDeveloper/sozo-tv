package com.saikou.sozo_tv.domain.player

/** Only explicit server-provider envelopes are portable; plugin identities stay opaque. */
object HistoryIdentity {
    private const val SEPARATOR = '\u0001'
    private const val FILM = "film::"
    private const val SAVED_LINKS = "direct::"
    private const val AWAITED = "find::"

    data class Content(val provider: String, val content: String, val migrated: Boolean)

    /** An episode of the title at [contentUrl] that was watched on another device. */
    data class Awaited(val provider: String, val contentUrl: String, val number: Int?, val label: String?)

    /** A session for a row that has no episode reference yet: it is looked up when the title is opened. */
    fun awaitedSession(provider: String, contentUrl: String, number: Int?, label: String?): String =
        listOf(provider, AWAITED + (number ?: ""), label.orEmpty().replace(SEPARATOR, ' '), contentUrl)
            .joinToString(SEPARATOR.toString())

    fun awaited(session: String): Awaited? {
        val parts = session.split(SEPARATOR, limit = 4)
        if (parts.size < 4 || !parts[1].startsWith(AWAITED)) return null
        return Awaited(parts[0], parts[3], parts[1].removePrefix(AWAITED).toIntOrNull(), parts[2].ifEmpty { null })
    }

    /**
     * Whether a saved row has to be matched against its title before it can play: it came from
     * another device, or it is a film saved under a reference that is not its name now.
     */
    fun needsLookup(session: String, isSeries: Boolean): Boolean =
        awaited(session) != null || (!isSeries && session.startsWith("sv:") &&
            filmUrl(session.substringAfter(SEPARATOR, "")) == null)

    /** Names a server film by its page, never by its links: those expire and are asked for on opening. */
    fun filmReference(contentUrl: String): String = FILM + contentUrl

    /** The page of the film [mediaRef] names, or null when it names something else. */
    fun filmUrl(mediaRef: String): String? = mediaRef.takeIf { it.startsWith(FILM) }?.removePrefix(FILM)

    /** [session] of a row at [link], without the links older versions saved inside it. */
    fun currentSession(session: String, link: String?): String {
        val provider = session.substringBefore(SEPARATOR, "")
        if (!session.startsWith("$provider$SEPARATOR$SAVED_LINKS")) return session
        val page = content(provider, link.orEmpty()).takeIf { it.migrated }?.content ?: return session
        return "$provider$SEPARATOR${filmReference(page)}"
    }

    fun content(provider: String, content: String): Content {
        val p = provider.trim()
        val c = content.trim()
        val prefix = "$p\u0001"
        if (p.startsWith("sv:") && p.length > 3 && c.startsWith(prefix)) {
            val raw = c.removePrefix(prefix)
            if (raw.isNotBlank() && '\u0001' !in raw) return Content(p.removePrefix("sv:"), raw, true)
        }
        return Content(p, c, false)
    }

    fun canonicalKey(key: String): String {
        val split = key.indexOf('|')
        if (split < 0) return key
        val value = content(key.substring(0, split), key.substring(split + 1))
        return if (value.migrated) "${value.provider}|${value.content}" else key
    }

    fun key(provider: String, content: String, isSeries: Boolean, episode: Int?): String? {
        val value = content(provider, content)
        if (value.content.isBlank()) return null
        val base = "${value.provider}|${value.content}"
        return if (isSeries && episode != null) "$base|e$episode" else base
    }

    fun legacyKey(provider: String, content: String, isSeries: Boolean, episode: Int?): String? {
        if (content.isBlank()) return null
        val base = "${provider.trim()}|${content.trim()}"
        return if (isSeries && episode != null) "$base|e$episode" else base
    }
}
