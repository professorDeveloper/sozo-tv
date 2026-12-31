package com.saikou.sozo_tv.domain.player

/** Only explicit server-provider envelopes are portable; plugin identities stay opaque. */
object HistoryIdentity {
    private const val SEPARATOR = '\u0001'
    private const val FILM = "film::"
    private const val SAVED_LINKS = "direct::"

    data class Content(val provider: String, val content: String, val migrated: Boolean)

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
