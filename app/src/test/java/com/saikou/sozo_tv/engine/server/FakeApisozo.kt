package com.saikou.sozo_tv.engine.server

import android.content.ContextWrapper

/** The server as one function: path and query in, body out, or an exception thrown. */
internal class FakeApisozo(
    private val category: String = "movies",
    private val answer: (path: String, query: Map<String, String?>) -> String,
) : ApisozoClient("https://api.test") {
    val asked: MutableList<Pair<String, Map<String, String?>>> = java.util.Collections.synchronizedList(mutableListOf())

    override fun fetch(path: String, query: Map<String, String?>): String {
        if (path == "/contents/providers") return """[{"id":"films","mode":"server","category":"$category"}]"""
        asked += path to query
        return answer(path, query)
    }

    val host get() = ServerHost(ContextWrapper(null), this)
}
