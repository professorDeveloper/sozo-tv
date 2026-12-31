package com.saikou.sozo_tv.engine.cloudstream

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Which providers each downloaded `.cs3` turned out to carry.
 *
 * Finding out means running the plugin, which a repo of a hundred cannot afford twice: an install
 * cut short picks up here instead of running every plugin again. A plugin that carries none is
 * kept too, as an empty list, so it is never run a second time.
 */
class PluginIndex(private val prefs: SharedPreferences) {
    data class Provider(val name: String, val lang: String, val nsfw: Boolean)

    private val files: JSONObject =
        runCatching { JSONObject(prefs.getString(KEY, null) ?: "{}") }.getOrDefault(JSONObject())

    /** Null when [fileName] has not been looked into yet. */
    @Synchronized
    fun providers(fileName: String): List<Provider>? {
        val saved = files.optJSONArray(fileName) ?: return null
        return (0 until saved.length()).mapNotNull(saved::optJSONObject).map {
            Provider(it.optString("name"), it.optString("lang"), it.optBoolean("nsfw"))
        }
    }

    @Synchronized
    fun put(fileName: String, providers: List<Provider>) {
        val plugin = fileName.substringBeforeLast('@')
        files.keys().asSequence().filter { it.substringBeforeLast('@') == plugin }.toList()
            .forEach(files::remove)
        files.put(fileName, JSONArray(providers.map {
            JSONObject().put("name", it.name).put("lang", it.lang).put("nsfw", it.nsfw)
        }))
        prefs.edit().putString(KEY, files.toString()).apply()
    }

    private companion object {
        const val KEY = "plugin_index"
    }
}
