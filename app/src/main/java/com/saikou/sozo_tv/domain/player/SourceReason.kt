package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.engine.server.ApisozoException

/**
 * The reason a source or our server gave, when it is one a viewer can read. Resolvers throw both
 * "VixSrc refused this device or network. Try another source." and "vidapi: invalid mediaRef";
 * only the first belongs on the error card.
 */
object SourceReason {

    sealed class Reason {
        object NoVideo : Reason()
        object SiteDown : Reason()
        data class Said(val text: String) : Reason()
    }

    const val NO_PLAYER = "SOURCE_NO_PLAYER"

    private const val MAX_LENGTH = 120
    private const val MIN_WORDS = 3
    private const val OWN_PACKAGE = "com.saikou.sozo_tv."

    private val NO_VIDEO = setOf(NO_PLAYER, "SOURCE_MOVED_TO_APP")

    /** Hosts and JS resolvers throw these bare; a library's subclass is a crash, not a reason. */
    private val BARE: Set<Class<out Throwable>> =
        setOf(RuntimeException::class.java, IllegalStateException::class.java)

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

    fun of(error: Throwable?): Reason? {
        if (error == null || !speaks(error)) return null
        val answer = error as? ApisozoException
        if (answer?.sourceDown == true) return Reason.SiteDown
        val raw = error.message.orEmpty().trim().lineSequence().first().removePrefix("Error: ").trim()
        val code = answer?.code ?: CODE.find(raw)?.groupValues?.get(1)
        // An answer that came through fine and is still a refusal: the source has nothing here.
        val refused = answer?.status == 200
        if (code in NO_VIDEO || (refused && code != null)) return Reason.NoVideo

        var text = raw.replace(CODE, "").replace(HTTP_ASIDE, "").replace(SPACES, " ")
        if (code != null) text = text.replace(SOURCE_ID, "").replaceFirstChar { it.uppercaseChar() }
        val readable = text.split(' ').size >= MIN_WORDS && text.first().isUpperCase() &&
            !OUR_SERVER.containsMatchIn(text) && !MACHINE.containsMatchIn(text)
        return when {
            readable -> Reason.Said(shorten(text))
            refused -> Reason.NoVideo
            else -> null
        }
    }

    private fun speaks(error: Throwable): Boolean =
        error.javaClass in BARE || error.javaClass.name.startsWith(OWN_PACKAGE)

    private fun shorten(text: String): String {
        if (text.length <= MAX_LENGTH) return text
        val head = text.take(MAX_LENGTH)
        val sentence = head.lastIndexOf(". ")
        if (sentence > 0) return head.take(sentence + 1)
        return head.substringBeforeLast(' ').trimEnd(',', ';', ':') + "…"
    }
}
