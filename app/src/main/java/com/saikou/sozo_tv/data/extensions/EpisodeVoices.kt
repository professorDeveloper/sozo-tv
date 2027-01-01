package com.saikou.sozo_tv.data.extensions

import android.content.SharedPreferences
import java.util.concurrent.ConcurrentHashMap

/**
 * Which episode list of a title is played when its source has a subtitled and a dubbed one.
 * Until the viewer chooses, the longest, which is what [ExtDetail] comes with.
 */
class EpisodeVoices(private val prefs: SharedPreferences) {

    private val opened = ConcurrentHashMap<String, String>()

    fun choose(provider: String, url: String, voice: String) {
        opened.remove(key(provider, url))
        prefs.edit().putString(key(provider, url), voice).apply()
    }

    /** A saved episode is opened by its [mediaRef]: the list around it has to be the one it is from. */
    fun follow(provider: String, url: String, mediaRef: String) {
        opened[key(provider, url)] = mediaRef
    }

    fun applyTo(detail: ExtDetail, provider: String, url: String): ExtDetail {
        if (detail.voices.size < 2) return detail
        val chosen = detail.speaking(prefs.getString(key(provider, url), null))
        val ref = opened[key(provider, url)] ?: return chosen
        if (chosen.episodes.any { it.mediaRef == ref }) return chosen
        val its = detail.voices.firstOrNull { voice -> voice.episodes.any { it.mediaRef == ref } } ?: return chosen
        choose(provider, url, its.key)
        return detail.speaking(its.key)
    }

    private fun ExtDetail.speaking(voice: String?): ExtDetail =
        voices.firstOrNull { it.key == voice }?.let { copy(episodes = it.episodes, voice = it.key) } ?: this

    private fun key(provider: String, url: String) = "$provider|$url"
}
