package com.saikou.sozo_tv.engine.cloudstream

import com.lagradost.cloudstream3.DubStatus

/** A plugin's episodes by the key they are kept under, and which of the lists plays by default. */
internal class VoiceLists<T>(byStatus: Map<DubStatus, List<T>>) {

    val lists: List<Pair<String, List<T>>> = ORDER.mapNotNull { (status, key) ->
        byStatus[status]?.takeIf { it.isNotEmpty() }?.let { key to it }
    }

    val default: Pair<String, List<T>>? =
        byStatus.entries.maxByOrNull { it.value.size }?.let { longest -> lists.firstOrNull { it.second === longest.value } }

    private companion object {
        val ORDER = listOf(DubStatus.Subbed to "sub", DubStatus.Dubbed to "dub", DubStatus.None to "other")
    }
}
