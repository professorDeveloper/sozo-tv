package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.engine.server.ApisozoException

/**
 * Why a source or our server gave nothing. Resolvers throw both "VixSrc refused this device or
 * network. Try another source." and "vidapi: invalid mediaRef": a reason we know is told in the
 * app's own words, one we do not know is passed on when a viewer can read it, and the rest is null.
 */
object SourceReason {

    sealed interface Reason

    enum class Known : Reason {
        NO_VIDEO, NO_TITLE, IS_SERIES, MOVED_TO_APP, PROTECTED, COUNTRY, AGE_CHECK,
        REFUSED, BUSY, LINK_EXPIRED, SITE_DOWN, TIMED_OUT, SWITCHED_OFF, NOT_ON_TV,
    }

    data class Said(val text: String) : Reason

    const val NO_PLAYER = "SOURCE_NO_PLAYER"

    private const val MAX_LENGTH = 120
    private const val MIN_WORDS = 3
    private const val OWN_PACKAGE = "com.saikou.sozo_tv."

    private val CODES = mapOf(
        NO_PLAYER to Known.NO_VIDEO,
        "SOURCE_UNAVAILABLE" to Known.NO_VIDEO,
        "NO_STREAMS" to Known.NO_VIDEO,
        "SOURCE_IS_SERIES" to Known.IS_SERIES,
        "SOURCE_MOVED_TO_APP" to Known.MOVED_TO_APP,
        "SOURCE_REGION_LOCKED" to Known.COUNTRY,
        "GEO_BLOCKED" to Known.COUNTRY,
        "SOURCE_AGE_GATE" to Known.AGE_CHECK,
        "AGE_GATE" to Known.AGE_CHECK,
        "SOURCE_REFUSED" to Known.REFUSED,
        "UPSTREAM_BLOCKED" to Known.REFUSED,
        "PROVIDER_BUSY" to Known.BUSY,
        "UPSTREAM_RATE_LIMITED" to Known.BUSY,
        "SOURCE_EXPIRED" to Known.LINK_EXPIRED,
        "SOURCE_DOWN" to Known.SITE_DOWN,
        "UNREACHABLE" to Known.SITE_DOWN,
        "UPSTREAM_TIMEOUT" to Known.TIMED_OUT,
        "ROUTE_TIMEOUT" to Known.TIMED_OUT,
        "TIMEOUT" to Known.TIMED_OUT,
        "SOURCE_REMOVED" to Known.SWITCHED_OFF,
        "SOURCE_DISABLED" to Known.SWITCHED_OFF,
        "SOURCE_RUNS_ON_DEVICE" to Known.NOT_ON_TV,
        "APP_UPDATE_REQUIRED" to Known.NOT_ON_TV,
    )

    /** What the resolvers write where they send no code. The first match wins. */
    private val PHRASES = listOf(
        """protects the link|title is protected""" to Known.PROTECTED,
        """not shown in this country|in Turkey only|only inside Uzbekistan|it serves Vietnam|(?:available|blocked) (?:in|from) (?:your|this) (?:country|region)""" to Known.COUNTRY,
        """refused this (?:device|network)|turned this address away""" to Known.REFUSED,
        """rate-limiting|too many requests""" to Known.BUSY,
        """link (?:has )?expired""" to Known.LINK_EXPIRED,
        """(?:is not|isn't) (?:responding|answering)|did not answer|no stream API answered""" to Known.SITE_DOWN,
        """not on this source yet|no longer on the site|has this title|file is gone|(?:title|channel) not found""" to Known.NO_TITLE,
        """needs Sozo \d""" to Known.NOT_ON_TV,
        """\bno (?:playable |direct |mp4 )?(?:files?|streams?|servers?|players?|videos?|sources?|mirrors?|links?|playlists?)\b|nothing to play|still has the file|every mirror""" to Known.NO_VIDEO,
    ).map { (phrase, known) -> Regex(phrase, RegexOption.IGNORE_CASE) to known }

    /** Hosts, JS resolvers and plugins throw these; a library's subclass is a crash, not a reason. */
    private val SPOKEN = setOf(
        RuntimeException::class.java.name, IllegalStateException::class.java.name,
        "com.lagradost.cloudstream3.ErrorLoadingException",
    )

    private val CODE = Regex("""^(SOURCE_[A-Z_]+)\b:?\s*""")
    private val SOURCE_ID = Regex("""^[a-z0-9_-]+:\s+""")
    private val HTTP_ASIDE = Regex("""\s*\([^)]*\bHTTP\b[^)]*\)""")
    private val SPACES = Regex("""\s+""")

    /** Trouble between the TV and our server is worded by the app, in the viewer's language. */
    private val OUR_SERVER = Regex("""^(?:The )?[Ss]erver\b""")
    private val MACHINE = Regex(
        """https?:|[<>{}/\\]|\b[a-z]+[A-Z]\w*|\b\w*(?:Exception|Error)\b""" +
            """|\b(?:HTTP|null|undefined|JSON|Extractor|status code|not a function)\b"""
    )

    /** The reason behind the server's [code] or, failing that, behind what a resolver wrote. */
    fun known(code: String?, text: String): Known? {
        val coded = CODES[code]
        if (coded != null && coded != Known.NO_VIDEO) return coded
        // "No player" is also what the server says about a link the source protects.
        val written = PHRASES.firstOrNull { (phrase, _) -> phrase.containsMatchIn(text) }?.second
        return written.takeIf { coded == null || it == Known.PROTECTED } ?: coded
    }

    fun of(error: Throwable?): Reason? {
        if (error == null || !speaks(error)) return null
        val answer = error as? ApisozoException
        val raw = error.message.orEmpty().trim().lineSequence().first().removePrefix("Error: ").trim()
        val code = answer?.code ?: CODE.find(raw)?.groupValues?.get(1)
        known(code, raw)?.let { return it }
        if (answer?.sourceDown == true) return Known.SITE_DOWN
        if (answer?.status == 429) return Known.BUSY
        // An answer that came through fine and is still a refusal: the source has nothing here.
        val refused = answer?.status == 200
        if (refused && code != null) return Known.NO_VIDEO
        // Our server's own trouble comes in its own words, which are not the viewer's.
        if (answer?.status != null && answer.status >= 500 && code?.startsWith("SOURCE_") != true) return null

        var text = raw.replace(CODE, "").replace(HTTP_ASIDE, "").replace(SPACES, " ")
        if (code != null) text = text.replace(SOURCE_ID, "").replaceFirstChar { it.uppercaseChar() }
        val readable = text.split(' ').size >= MIN_WORDS && text.first().isUpperCase() &&
            !OUR_SERVER.containsMatchIn(text) && !MACHINE.containsMatchIn(text)
        return when {
            readable -> Said(shorten(text))
            refused -> Known.NO_VIDEO
            else -> null
        }
    }

    private fun speaks(error: Throwable): Boolean =
        error.javaClass.name in SPOKEN || error.javaClass.name.startsWith(OWN_PACKAGE)

    private fun shorten(text: String): String {
        if (text.length <= MAX_LENGTH) return text
        val head = text.take(MAX_LENGTH)
        val sentence = head.lastIndexOf(". ")
        if (sentence > 0) return head.take(sentence + 1)
        return head.substringBeforeLast(' ').trimEnd(',', ';', ':') + "…"
    }
}
