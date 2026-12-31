package com.saikou.sozo_tv.engine.server

import android.content.Context
import com.saikou.sozo_tv.domain.player.HistoryIdentity
import com.saikou.sozo_tv.domain.player.SourceReason
import com.saikou.sozo_tv.engine.webjs.WebJsRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

class ServerHost(
    context: Context,
    private val client: ApisozoClient = ApisozoClient(),
) {
    private val webjs by lazy { WebJsRuntime(context, client) }
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var preparing: Job? = null

    private data class Meta(
        val mode: String,
        val scope: String?,
        val extractorName: String?,
        val extractorVersion: Int,
        val category: String,
    )

    // Filled by providersJson() on one thread while catalogue calls read it on others; lookups
    // only, so a concurrent map is all the ordering this needs.
    private val meta = java.util.concurrent.ConcurrentHashMap<String, Meta>()

    /**
     * The audio languages each episode offers (`availableLangs` from the episodes response),
     * keyed by its mediaRef. loadLinks gets only the mediaRef, which a watch party also sends
     * between devices, so the languages travel beside it rather than inside it.
     */
    private val episodeLangs = object : LinkedHashMap<String, List<String>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) =
            size > MAX_REMEMBERED_EPISODES
    }

    /** The server's own reference of each film seen, for a watch party: other devices cannot read ours. */
    private val filmRefs = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** [mediaRef] as the server gave it, when it is known. */
    fun serverReference(provider: String, mediaRef: String): String =
        HistoryIdentity.filmUrl(mediaRef)?.let { filmRefs["${bare(provider)}|$it"] } ?: mediaRef

    fun ensureLoaded() {
        if (meta.isEmpty()) runCatching { providersJson() }
    }

    fun providersJson(): String {
        val body = client.fetch("/contents/providers")
        val arr = parseArray(body)
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = firstNonEmpty(o, "id", "_id", "slug") ?: continue
            val ext = o.optJSONObject("extractor")
            val mode = o.optString("mode").ifEmpty { "server" }
            val scope = ext?.let { it.optString("scope").ifEmpty { "resolveMedia" } }
            val category = str(o, "category")
            meta[id] = Meta(mode, scope, ext?.optString("name"), ext?.optInt("version", 0) ?: 0, category)
            out.put(JSONObject().apply {
                put("id", "sv:$id")
                put("name", o.optString("name").ifEmpty { id })
                put("icon", o.optString("image"))
                put("baseUrl", o.optString("url"))
                put("group", "server")
                put("nsfw", false)
                put("mode", mode)
                put("category", category)
                // Forwarded raw: the backend is the only thing that knows a
                // source's media has gone away while its catalog still answers,
                // and dropping the flag here is what kept it invisible.
                if (o.optBoolean("browseOnly", false)) {
                    put("browseOnly", true)
                    firstNonEmpty(o, "browseOnlyReason")?.let { put("browseOnlyReason", it) }
                }
                if (ext != null) {
                    put("extractor", JSONObject().apply {
                        put("name", ext.optString("name"))
                        put("scope", scope)
                    })
                }
            })
        }
        return out.toString()
    }

    suspend fun getMainPageJson(provider: String, page: Int): String {
        val b = bare(provider)
        ensureMeta()
        val m = meta[b]
        android.util.Log.i("ServerHost", "getMainPage $b via ${if (usesJsCatalog(m)) "JS(${m?.extractorName})" else "REST"}")
        val soplay = if (usesJsCatalog(m)) {
            webjs.callProvider(m!!.extractorName!!, m.extractorVersion, "getHome", JSONArray())
        } else {
            client.fetch("/contents/home", mapOf("provider" to b))
        }
        return translateHome(soplay, b)
    }

    suspend fun getSectionJson(provider: String, data: String, page: Int): String {
        val b = bare(provider)
        ensureMeta()
        val m = meta[b]
        val sep = data.indexOf("::")
        val type = if (sep >= 0) data.substring(0, sep) else data
        val slug = if (sep >= 0) data.substring(sep + 2) else ""
        val soplay = if (usesJsCatalog(m)) {
            val token = slug.ifEmpty { type }
            webjs.callProvider(m!!.extractorName!!, m.extractorVersion, "getCategory", JSONArray().put(token).put(page))
        } else {
            val path = if (slug.isEmpty()) "/contents/$type" else "/contents/$type/$slug"
            client.fetch(path, mapOf("provider" to b, "page" to page.toString()))
        }
        return translatePage(soplay, b)
    }

    suspend fun searchJson(provider: String, query: String): String {
        val b = bare(provider)
        ensureMeta()
        val m = meta[b]
        android.util.Log.i("ServerHost", "search $b via ${if (usesJsCatalog(m)) "JS(${m?.extractorName})" else "REST"}")
        val soplay = if (usesJsCatalog(m)) {
            webjs.callProvider(m!!.extractorName!!, m.extractorVersion, "search", JSONArray().put(query).put(1))
        } else {
            client.fetch("/contents/search", mapOf("provider" to b, "q" to query, "page" to "1"))
        }
        return translatePage(soplay, b)
    }

    suspend fun getGenresJson(provider: String): String {
        val b = bare(provider)
        ensureMeta()
        if (usesJsCatalog(meta[b])) return "[]"
        val body = client.get("/contents/genres", mapOf("provider" to b)) ?: return "[]"
        val items = parseObject(body).optJSONArray("items") ?: JSONArray()
        val out = JSONArray()
        for (i in 0 until items.length()) {
            val g = items.optJSONObject(i) ?: continue
            out.put(JSONObject().apply {
                put("provider", prefixed(b))
                // The API sends "label"; "name" was always blank, so every genre chip on
                // every server provider came through unnamed.
                put("name", str(g, "label").ifEmpty { str(g, "name") })
                // getSectionJson splits on "::" to build the path — a bare slug resolved to
                // /contents/<slug>, which is not a route.
                put("slug", "genre::" + str(g, "slug"))
                put("image", str(g, "image"))
            })
        }
        return out.toString()
    }

    suspend fun loadJson(provider: String, url: String): String {
        val b = bare(provider)
        ensureMeta()
        val m = meta[b]
        android.util.Log.i("ServerHost", "load $b via ${if (usesJsCatalog(m)) "JS(${m?.extractorName})" else "REST"}")
        val detail = if (usesJsCatalog(m)) {
            webjs.callProvider(m!!.extractorName!!, m.extractorVersion, "getDetail", JSONArray().put(url))
        } else {
            fetchDetail(b, url)
        }
        val episodes = runCatching { episodesJson(b, m, url) }
        episodes.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        prepareToPlay(m)
        return translateDetail(detail, episodes.getOrNull(), b, url, episodes.exceptionOrNull())
    }

    /**
     * Gets the resolver ready while the viewer looks at the title, so that pressing play does not
     * wait for the web engine to start. Not at once: it holds the main thread, which has the title
     * to show first.
     */
    private fun prepareToPlay(m: Meta?) {
        if (!usesJsResolve(m) || preparing?.isActive == true) return
        preparing = background.launch {
            delay(PREPARE_AFTER_MS)
            runCatching { webjs.prepare(m!!.extractorName!!, m.extractorVersion) }
        }
    }

    private suspend fun episodesJson(b: String, m: Meta?, url: String): String? =
        if (usesJsCatalog(m)) {
            webjs.callProvider(m!!.extractorName!!, m.extractorVersion, "getEpisodes", JSONArray().put(url))
        } else {
            fetchAllEpisodes(b, url)
        }

    /**
     * The detail payload, retried once with the trailing-slash form of the url.
     *
     * `/watch/one-piece` currently fails upstream where `/watch/one-piece/` — the
     * same page — succeeds, which took One Piece and a handful of other titles
     * off the app entirely. The retry costs one request on a path that has
     * already failed, and nothing at all on the ones that work.
     */
    private fun fetchDetail(bareProvider: String, url: String): String {
        val first = runCatching {
            client.fetch("/contents/detail", mapOf("provider" to bareProvider, "url" to url))
        }
        first.getOrNull()?.let { if (parseObject(it).optString("title").isNotEmpty()) return it }

        val alt = if (url.endsWith("/")) url.dropLast(1) else "$url/"
        android.util.Log.w("ServerHost", "detail empty for $url — retrying as $alt")
        return runCatching {
            client.fetch("/contents/detail", mapOf("provider" to bareProvider, "url" to alt))
        }.getOrElse { first.getOrThrow() }
    }

    /**
     * Every episode, not the first hundred.
     *
     * The call asked for page 1 with a size of 100 and used whatever came back,
     * so a long-running series simply stopped at episode 100 with no indication
     * that there was more. The first page reports how many there are; the rest
     * are fetched a few at a time and appended in order.
     */
    private suspend fun fetchAllEpisodes(bareProvider: String, url: String): String {
        fun page(n: Int, target: String) = runCatching {
            client.fetch(
                "/contents/episodes",
                mapOf(
                    "provider" to bareProvider,
                    "url" to target,
                    "page" to n.toString(),
                    "size" to EPISODE_PAGE_SIZE.toString(),
                    "sort" to "asc",
                ),
            )
        }

        var target = url
        val asked = page(1, target)
        val firstBody = asked.getOrNull()?.ifBlank { null } ?: run {
            target = if (url.endsWith("/")) url.dropLast(1) else "$url/"
            page(1, target).getOrElse { asked.getOrThrow() }
        }

        val first = parseObject(firstBody)
        val merged = first.optJSONArray("episodes") ?: JSONArray()
        val totalPages = first.optInt("totalPages", 1)
        // A cap, because a broken pager reporting thousands of pages must not
        // turn one screen into a thousand requests.
        val last = minOf(totalPages, MAX_EPISODE_PAGES)
        for (some in (2..last).chunked(EPISODE_PAGES_AT_ONCE)) {
            val pages = coroutineScope {
                some.map { n ->
                    async(Dispatchers.IO) {
                        page(n, target).getOrNull()?.let { parseObject(it).optJSONArray("episodes") }
                    }
                }.awaitAll()
            }
            val whole = pages.takeWhile { it != null && it.length() > 0 }
            whole.forEach { arr -> for (i in 0 until arr!!.length()) merged.put(arr.opt(i)) }
            if (whole.size < pages.size) break
        }
        if (last < totalPages) {
            android.util.Log.w(
                "ServerHost",
                "episode list capped at ${merged.length()} of ${first.optInt("total", 0)}",
            )
        }
        return first.put("episodes", merged).put("size", merged.length()).toString()
    }

    suspend fun loadLinksJson(provider: String, data: String): String {
        // Saved by an older version, which kept the links of a film in the reference itself.
        if (data.startsWith("direct::")) {
            val json = runCatching {
                String(android.util.Base64.decode(data.removePrefix("direct::"), android.util.Base64.NO_WRAP), Charsets.UTF_8)
            }.getOrNull()
            android.util.Log.i("ServerHost", "loadLinks direct:: (${json?.length ?: 0} chars)")
            return translateMedia(json)
        }
        val b = bare(provider)
        ensureMeta()
        val m = meta[b]
        android.util.Log.i("ServerHost", "loadLinks $b via ${if (usesJsResolve(m)) "JS(${m?.extractorName})" else "REST"}")
        HistoryIdentity.filmUrl(data)?.let { return filmLinksJson(b, m, it) }
        val langs = synchronized(episodeLangs) { episodeLangs[data] }.orEmpty()
        return linksJson(b, m, data, langs)
    }

    /** Asked for afresh every time, because the links of a film come with its episodes and expire. */
    private suspend fun filmLinksJson(b: String, m: Meta?, url: String): String {
        val body = episodesJson(b, m, url)
        val film = parseObject(body ?: "{}")
        refusal(film)?.let { throw it }
        val entry = film.optJSONArray("episodes")?.optJSONObject(0) ?: JSONObject()
        rememberFilm(b, url, film)
        val ref = str(entry, "mediaRef")
        val langs = MediaLanguages.of(entry)
        // The links already in the answer are only the first language's.
        if (hasLinks(film) && (langs.size < 2 || ref.isEmpty())) return translateMedia(body)
        return linksJson(b, m, ref.ifEmpty { url }, langs)
    }

    private fun hasLinks(film: JSONObject) = (film.optJSONArray("videoSources")?.length() ?: 0) > 0

    private fun rememberFilm(b: String, url: String, film: JSONObject) {
        val ref = film.optJSONArray("episodes")?.optJSONObject(0)?.let { str(it, "mediaRef") }.orEmpty()
        if (ref.isEmpty() || hasLinks(film) || str(film, "playerSrc").isNotEmpty()) filmRefs.remove("$b|$url")
        else filmRefs["$b|$url"] = ref
    }

    private suspend fun linksJson(b: String, m: Meta?, data: String, langs: List<String>): String {
        if (langs.size < 2) return translateMedia(resolve(b, m, data, langs.firstOrNull() ?: "sub"))

        // A dub, or another voice, used to be unreachable: every episode was asked for "sub".
        // Each language is resolved and offered as its own server, so the server picker is
        // where the audio language is changed, and the pick is remembered like any server.
        val picked = langs.take(MAX_LANGS)
        val results = coroutineScope {
            picked.mapIndexed { i, lang ->
                async {
                    runCatching {
                        // The first language plays first; a slow extra one is dropped instead
                        // of holding the episode back.
                        if (i == 0) resolve(b, m, data, lang)
                        else withTimeoutOrNull(EXTRA_LANG_TIMEOUT_MS) { resolve(b, m, data, lang) }
                    }
                }
            }.map { it.await() }
        }
        val resolved = picked.indices.mapNotNull { i ->
            results[i].getOrNull()?.let { MediaLanguages.label(picked[i]) to translateMedia(it) }
        }
        if (resolved.isEmpty()) {
            results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
            return translateMedia(null)
        }
        return MediaLanguages.merge(resolved)
    }

    private suspend fun resolve(b: String, m: Meta?, data: String, lang: String): String? {
        val media = if (usesJsResolve(m)) {
            webjs.callProvider(
                m!!.extractorName!!,
                m.extractorVersion,
                "resolveMedia",
                JSONArray().put(data).put(JSONObject().put("lang", lang)),
            )
        } else {
            client.fetch("/contents/media", mapOf("provider" to b, "ref" to data, "lang" to lang))
        }
        media?.let { refusal(parseObject(it)) }?.let { throw it }
        return media
    }

    /** What to say when an answer that came through fine is that there is nothing to play. */
    private fun refusal(answer: JSONObject): ApisozoException? {
        if (answer.optBoolean("playable", true) || (answer.optJSONArray("videoSources")?.length() ?: 0) > 0) return null
        val reason = unplayableReason(answer) ?: SourceReason.NO_PLAYER
        val code = reason.takeIf(REASON_CODE::matches)
        return ApisozoException(200, code, if (code == null) reason else "This source has nothing to play here.")
    }

    private fun usesJsCatalog(m: Meta?) = m?.scope == "all" && !m.extractorName.isNullOrEmpty()

    private fun usesJsResolve(m: Meta?) =
        (m?.scope == "all" || m?.scope == "resolveMedia") && !m.extractorName.isNullOrEmpty()

    private fun ensureMeta() {
        // Left as a plain retry rather than a cached empty map: a failed call used to leave
        // meta empty, and every provider then took the REST branch — including the ones that
        // only work through their JS catalog.
        if (meta.isEmpty()) runCatching { providersJson() }
    }

    /**
     * optString over a JSON null returns the literal string "null" on Android, which is how
     * "null" ended up rendered as a description, a runtime and a director.
     */
    private fun str(o: JSONObject, key: String): String =
        if (o.isNull(key)) "" else o.optString(key)

    private fun translateHome(soplay: String?, bareProvider: String): String {
        val o = parseObject(soplay ?: return "{}")
        val sectionsIn = o.optJSONArray("sections") ?: JSONArray()
        val sectionsOut = JSONArray()
        for (i in 0 until sectionsIn.length()) {
            val s = sectionsIn.optJSONObject(i) ?: continue
            val items = cards(s.optJSONArray("items"), bareProvider)
            if (items.length() == 0) continue
            val viewAll = viewAllSlug(s.optJSONObject("viewAll"))
            sectionsOut.put(JSONObject().apply {
                put("key", s.optString("key"))
                put("label", s.optString("label"))
                if (viewAll != null) put("viewAll", JSONObject().put("slug", viewAll))
                put("items", items)
            })
        }
        return JSONObject().apply {
            put("provider", prefixed(bareProvider))
            put("banner", cards(o.optJSONArray("banner"), bareProvider))
            put("sections", sectionsOut)
        }.toString()
    }

    private fun translatePage(soplay: String?, bareProvider: String): String {
        val o = parseObject(soplay ?: return "{}")
        return JSONObject().apply {
            put("provider", prefixed(bareProvider))
            put("items", cards(o.optJSONArray("items"), bareProvider))
            put("page", o.optInt("page", 1))
            put("totalPages", o.optInt("totalPages", 1))
        }.toString()
    }

    /** [failure] is why [episodes] is missing, when it is. */
    internal fun translateDetail(
        detail: String?, episodes: String?, bareProvider: String, url: String, failure: Throwable? = null,
    ): String {
        val d = parseObject(detail ?: return "{}")
        val ep = parseObject(episodes ?: "{}")
        val epsIn = ep.optJSONArray("episodes") ?: d.optJSONArray("episodes") ?: JSONArray()
        // One entry of a film. Whatever reference the server gave it today, the film is named by
        // its page: the reference may be a link that expires, and history must find the row again.
        val film = !ep.optBoolean("isSerial", false) && epsIn.length() <= 1 &&
            (hasLinks(ep) || !d.optBoolean("isSerial", false))
        if (film) rememberFilm(bareProvider, url, ep)
        val epsOut = JSONArray()
        for (i in 0 until epsIn.length()) {
            val e = epsIn.optJSONObject(i) ?: continue
            val ref = str(e, "mediaRef")
            val langs = MediaLanguages.of(e)
            if (!film && ref.isNotEmpty()) {
                synchronized(episodeLangs) {
                    if (langs.isNotEmpty()) episodeLangs[ref] = langs else episodeLangs.remove(ref)
                }
            }
            epsOut.put(JSONObject().apply {
                put("episode", e.optInt("episode", i + 1))
                if (!e.isNull("season")) put("season", e.optInt("season"))
                put("label", str(e, "label"))
                put("mediaRef", if (film || (ref.isEmpty() && hasLinks(ep))) HistoryIdentity.filmReference(url) else ref)
                put("image", str(e, "image"))
                put("overview", str(e, "overview"))
                put("airdate", str(e, "airdate"))
                put("runtime", str(e, "runtime"))
            })
        }
        val isSerial = d.optBoolean("isSerial", false) || ep.optBoolean("isSerial", false) || epsOut.length() > 1
        val refused = if (epsOut.length() == 0) failure?.let(::sourceCode) else null
        val playable = refused == null && ep.optBoolean("playable", true)
        if (epsOut.length() == 0 && playable && !isSerial && failure == null) {
            epsOut.put(JSONObject().apply {
                put("episode", 1)
                put("label", "Movie")
                put("mediaRef", HistoryIdentity.filmReference(url))
            })
        }
        val castIn = d.optJSONArray("cast") ?: JSONArray()
        val castOut = JSONArray()
        for (i in 0 until castIn.length()) {
            val c = castIn.optJSONObject(i) ?: continue
            castOut.put(JSONObject().apply {
                put("id", str(c, "id"))
                put("name", str(c, "name"))
                put("image", str(c, "image"))
                put("character", str(c, "character").ifEmpty { str(c, "role") })
            })
        }
        return JSONObject().apply {
            put("provider", prefixed(bareProvider))
            put("contentUrl", str(d, "contentUrl").ifEmpty { url })
            put("title", str(d, "title"))
            put("description", str(d, "description"))
            put("thumbnail", str(d, "thumbnail"))
            put("banner", str(d, "banner"))
            // Few sources say what a title is; the server knows which of them carry only anime.
            put("type", str(d, "type").ifEmpty { str(d, "category") }
                .ifEmpty { meta[bareProvider]?.category?.takeIf { it == "anime" }.orEmpty() })
            if (d.has("year") && !d.isNull("year")) put("year", d.opt("year"))
            put("duration", str(d, "duration"))
            put("director", str(d, "director"))
            put("genres", d.optJSONArray("genres") ?: JSONArray())
            put("isSerial", isSerial)
            put("cast", castOut)
            put("related", cards(d.optJSONArray("related"), bareProvider))
            put("episodes", epsOut)
            if (!playable) {
                put("playable", false)
                (refused ?: unplayableReason(ep))?.let { put("playableReason", it) }
            } else if (failure != null && epsOut.length() == 0) {
                put("episodesError", JSONObject().apply {
                    (failure as? ApisozoException)?.let { put("status", it.status); put("code", it.code) }
                    put("message", failure.message.orEmpty())
                })
            }
        }.toString()
    }

    internal fun translateMedia(soplay: String?): String {
        val o = parseObject(soplay ?: return "{}")
        val srcIn = o.optJSONArray("videoSources") ?: JSONArray()
        val srcOut = JSONArray()
        for (i in 0 until srcIn.length()) {
            val s = srcIn.optJSONObject(i) ?: continue
            val link = s.optString("videoUrl")
            if (link.isEmpty()) continue
            srcOut.put(JSONObject().apply {
                put("quality", s.optString("quality"))
                put("videoUrl", link)
                put("type", s.optString("type"))
                put("isDefault", s.optBoolean("isDefault", i == 0))
                put("headers", s.optJSONObject("headers") ?: JSONObject())
                // Loopback-proxy directives (IP/cookie-bound + RC4-signed CDNs like uzmovi) — forward raw.
                if (s.optBoolean("useLocalProxy", false)) put("useLocalProxy", true)
                s.optJSONObject("localProxy")?.let { put("localProxy", it) }
                s.optJSONObject("requestTransform")?.let { put("requestTransform", it) }
                (s.opt("dropSegments") as? String)?.takeIf { it.isNotEmpty() }?.let { put("dropSegments", it) }
                s.optJSONObject("signer")?.let { put("signer", it) }
                // Headless-WebView sniff directive (embed pages whose manifest is
                // only produced by the page's own JS) — forward raw, per source
                // or inherited from the media level.
                if (s.optBoolean("useWebViewSniff", o.optBoolean("useWebViewSniff", false))) {
                    put("useWebViewSniff", true)
                }
                (s.optJSONObject("sniff") ?: o.optJSONObject("sniff"))?.let { put("sniff", it) }
            })
        }
        val subIn = o.optJSONArray("subtitles") ?: JSONArray()
        val subOut = JSONArray()
        for (i in 0 until subIn.length()) {
            val s = subIn.optJSONObject(i) ?: continue
            val file = firstNonEmpty(s, "file", "url", "src") ?: continue
            subOut.put(JSONObject().apply {
                put("label", firstNonEmpty(s, "label", "lang", "language") ?: "Subtitle")
                put("file", file)
                put("default", s.optBoolean("default", s.optBoolean("isDefault", false)))
                s.optJSONObject("headers")?.let { put("headers", it) }
                s.optJSONObject("cipher")?.let { put("cipher", it) }
            })
        }
        return JSONObject().apply {
            put("videoUrl", o.optString("videoUrl"))
            put("type", o.optString("type"))
            put("headers", o.optJSONObject("headers") ?: JSONObject())
            put("videoSources", srcOut)
            put("subtitles", subOut)
            // Media-level capability flag. Forwarded as well as per-source so a
            // provider that declares it once for the whole payload still reaches
            // ExtParser's media-level fallback.
            if (o.optBoolean("useWebViewSniff", false)) put("useWebViewSniff", true)
            o.optJSONObject("sniff")?.let { put("sniff", it) }
            // Forward the seek-preview thumbnails (VTT sprite sheet). soplay emits it as a bare
            // VTT url String or a {url,type,...} object — pass it through raw so downstream can read it.
            o.opt("thumbnails")?.takeIf { it != JSONObject.NULL }?.let { put("thumbnails", it) }
        }.toString()
    }

    private fun cards(arr: JSONArray?, bareProvider: String): JSONArray {
        val out = JSONArray()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val p = o.optString("provider").ifEmpty { bareProvider }
            val contentUrl = o.optString("contentUrl").ifEmpty { o.optString("slug") }
            if (contentUrl.isEmpty()) continue
            out.put(JSONObject().apply {
                put("provider", prefixed(p))
                put("title", o.optString("title"))
                put("contentUrl", contentUrl)
                put("thumbnail", o.optString("thumbnail"))
                put("type", o.optString("category").ifEmpty { o.optString("type") })
            })
        }
        return out
    }

    private fun bare(provider: String) = provider.removePrefix("sv:")

    private fun prefixed(id: String) = if (id.startsWith("sv:")) id else "sv:$id"

    private fun parseArray(body: String): JSONArray {
        if (body.trimStart().startsWith("[")) {
            return runCatching { JSONArray(body) }.getOrDefault(JSONArray())
        }
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return JSONArray()
        return o.optJSONArray("items") ?: o.optJSONArray("data") ?: JSONArray()
    }

    private fun parseObject(body: String): JSONObject =
        runCatching { JSONObject(body) }.getOrDefault(JSONObject())

    private fun firstNonEmpty(o: JSONObject, vararg keys: String): String? {
        for (k in keys) {
            val v = o.optString(k)
            if (v.isNotEmpty()) return v
        }
        return null
    }

    private companion object {
        const val EPISODE_PAGE_SIZE = 100
        const val MAX_EPISODE_PAGES = 30
        const val EPISODE_PAGES_AT_ONCE = 4
        const val PREPARE_AFTER_MS = 1_500L
        const val MAX_REMEMBERED_EPISODES = 2000
        /** Some providers list a dozen voices; more than this would hold the episode up. */
        const val MAX_LANGS = 6
        const val EXTRA_LANG_TIMEOUT_MS = 20_000L
    }
}

private val REASON_CODE = Regex("[A-Z][A-Z0-9]*(_[A-Z0-9]+)+")

private val SOURCE_CODE = Regex("\\bSOURCE_[A-Z_]+")

/** The code of a call that failed because the source has nothing for this title, not because it broke. */
private fun sourceCode(failure: Throwable): String? =
    ((failure as? ApisozoException)?.code ?: failure.message)?.let { SOURCE_CODE.find(it)?.value }

/** Why the server says a title cannot play: a code alone where it sent one, else its sentence. */
internal fun unplayableReason(response: JSONObject): String? {
    val raw = listOf("noticeCode", "playableReason")
        .firstNotNullOfOrNull { k -> response.optString(k).trim().takeIf { !response.isNull(k) && it.isNotEmpty() } }
        ?: return null
    return raw.substringBefore(':').trim().takeIf(REASON_CODE::matches) ?: raw
}

/** A section without a viewAll target would page "/contents/" or getCategory(""), so it gets none. */
internal fun viewAllSlug(viewAll: JSONObject?): String? {
    if (viewAll == null) return null
    val type = if (viewAll.isNull("type")) "" else viewAll.optString("type")
    val slug = if (viewAll.isNull("slug")) "" else viewAll.optString("slug")
    return if (type.isEmpty() && slug.isEmpty()) null else "$type::$slug"
}
