package com.saikou.sozo_tv.domain.player

import com.saikou.sozo_tv.data.model.SubTitle

/** One subtitle a viewer can pick, wherever it comes from. */
data class SubtitleRow(
    val label: String,
    val origin: Origin,
    val detail: String = "",
    val flag: String = "",
) {
    enum class Origin { SOURCE, DOWNLOADED, TRANSLATED, BUILT_IN }
}

/** The one subtitle dialog: files first, then the tracks inside the video. */
object SubtitleMenu {

    const val OFF = -1

    /** How `subtitle_ai_label` ends in each of our languages. */
    private val AI_SUFFIXES = listOf("(AI)", "(IA)", "(KI)", "(YZ)", "(ИИ)")

    /** What the engines call a file its source gave no name: "Subtitle", then "Subtitle 2". */
    private val NO_NAME = Regex("Subtitle( \\d+)?")

    fun isNamed(label: String): Boolean = label.isNotBlank() && !NO_NAME.matches(label.trim())

    sealed class Focus {
        data class Row(val index: Int) : Focus()
        object Search : Focus()
        object OffSwitch : Focus()
    }

    fun rows(files: List<SubTitle>, builtIn: List<NativeTracks.Option>): List<SubtitleRow> =
        files.map { SubtitleRow(it.label, originOf(it), flag = it.flag) } +
            builtIn.map { SubtitleRow(it.label, SubtitleRow.Origin.BUILT_IN, it.detail) }

    /** The row on screen now: a track inside the video wins over the file it replaced. */
    fun current(enabled: Boolean, fileCount: Int, file: Int, builtIn: Int): Int = when {
        !enabled -> OFF
        builtIn >= 0 -> fileCount + builtIn
        file in 0 until fileCount -> file
        else -> OFF
    }

    /** Where the D-pad lands: on what is playing, else on the first thing worth pressing. */
    fun focus(rowCount: Int, current: Int, canSearch: Boolean): Focus = when {
        rowCount > 0 -> Focus.Row(current.takeIf { it in 0 until rowCount } ?: 0)
        canSearch -> Focus.Search
        else -> Focus.OffSwitch
    }

    private fun originOf(file: SubTitle): SubtitleRow.Origin = when {
        AI_SUFFIXES.any { file.label.trimEnd().endsWith(it) } -> SubtitleRow.Origin.TRANSLATED
        file.headers.isNotEmpty() -> SubtitleRow.Origin.SOURCE
        else -> SubtitleRow.Origin.DOWNLOADED
    }
}
