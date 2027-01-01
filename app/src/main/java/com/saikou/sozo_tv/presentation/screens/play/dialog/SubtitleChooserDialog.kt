package com.saikou.sozo_tv.presentation.screens.play.dialog

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import com.saikou.sozo_tv.adapters.SubtitleAdapter
import com.saikou.sozo_tv.data.model.SubTitle
import com.saikou.sozo_tv.databinding.DialogSubtitleChooserBinding
import com.saikou.sozo_tv.domain.player.SubtitleMenu
import com.saikou.sozo_tv.domain.player.SubtitleRow
import com.saikou.sozo_tv.utils.TV_FOCUS_SCALE_ROW
import com.saikou.sozo_tv.utils.applyTvFocusScale

class SubtitleChooserDialog : DialogFragment() {

    private var rows: List<SubtitleRow> = emptyList()
    private var current: Int = SubtitleMenu.OFF
    private var turnsOn: Int = 0

    private var searchTitle: String = ""
    private var searchIsSerial: Boolean = false
    private var searchSeason: Int? = null
    private var searchEpisode: Int? = null
    private var searchYear: Int? = null
    private var frameHeight = 0

    private var onRowPicked: ((Int) -> Unit)? = null
    private var onStyleChanged: (() -> Unit)? = null
    private var onOnlinePicked: ((SubTitle) -> Unit)? = null
    private var onOffsetChanged: ((Int) -> Unit)? = null

    private var offsetMs: Int = 0

    private var _binding: DialogSubtitleChooserBinding? = null
    private val binding get() = _binding!!

    companion object {
        /** [current] is the row on screen or [SubtitleMenu.OFF], [turnsOn] the one "On" brings up. */
        fun newInstance(
            rows: List<SubtitleRow>,
            current: Int,
            turnsOn: Int,
            offsetMs: Int = 0,
            searchTitle: String = "",
            isSerial: Boolean = false,
            season: Int? = null,
            episode: Int? = null,
            year: Int? = null,
            frameHeight: Int = 0,
        ): SubtitleChooserDialog {
            return SubtitleChooserDialog().apply {
                this.rows = rows
                this.current = current
                this.turnsOn = turnsOn
                this.offsetMs = offsetMs
                this.searchTitle = searchTitle
                this.searchIsSerial = isSerial
                this.searchSeason = season
                this.searchEpisode = episode
                this.searchYear = year
                this.frameHeight = frameHeight
            }
        }
    }

    /** Called with the row's index, or [SubtitleMenu.OFF]. */
    fun setOnRowPicked(listener: (Int) -> Unit) {
        onRowPicked = listener
    }

    fun setOnSubtitleStyleChangedListener(listener: () -> Unit) {
        onStyleChanged = listener
    }

    fun setOnSubtitleOffsetChanged(listener: (Int) -> Unit) {
        onOffsetChanged = listener
    }

    fun setOnOnlinePicked(listener: (SubTitle) -> Unit) {
        onOnlinePicked = listener
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = DialogSubtitleChooserBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        dialog?.applyGlassWindow()

        val isOn = current != SubtitleMenu.OFF
        binding.rvSubtitles.adapter = SubtitleAdapter(rows, current) { commit(it) }
        binding.rvSubtitles.isVisible = rows.isNotEmpty()
        binding.subtitleOffHint.isVisible = rows.isEmpty()

        binding.subtitleToggleOn.isSelected = isOn
        binding.subtitleToggleOff.isSelected = !isOn
        binding.subtitleToggleOn.isEnabled = rows.isNotEmpty()
        binding.subtitleToggleOff.setOnClickListener { commit(SubtitleMenu.OFF) }
        binding.subtitleToggleOn.setOnClickListener { commit(if (isOn) current else turnsOn) }

        binding.subtitleStyleBtn.setOnClickListener {
            SubtitleStyleDialog.newInstance(frameHeight).apply {
                setOnStyleChangedListener { onStyleChanged?.invoke() }
            }.show(parentFragmentManager, "subtitle_style")
        }

        binding.searchOnlineRow.applyTvFocusScale(TV_FOCUS_SCALE_ROW)
        binding.close.applyTvFocusScale()
        binding.close.setOnClickListener { dismiss() }

        binding.subtitleOffsetStepper.setValue(offsetMs)
        binding.subtitleOffsetStepper.setOnValueChangedListener { value ->
            if (value == offsetMs) return@setOnValueChangedListener
            offsetMs = value
            onOffsetChanged?.invoke(value)
        }

        binding.searchOnlineRow.setOnClickListener { openSearch() }
        binding.searchOnlineRow.isVisible = searchTitle.isNotBlank()

        binding.root.post { placeFocus() }
    }

    private fun placeFocus() {
        val b = _binding ?: return
        when (val focus = SubtitleMenu.focus(rows.size, current, searchTitle.isNotBlank())) {
            is SubtitleMenu.Focus.Row -> {
                b.rvSubtitles.selectedPosition = focus.index
                b.rvSubtitles.requestFocus()
            }

            SubtitleMenu.Focus.Search -> b.searchOnlineRow.requestFocus()
            SubtitleMenu.Focus.OffSwitch -> b.subtitleToggleOff.requestFocus()
        }
    }

    private fun openSearch() {
        SubtitleSearchDialog.newInstance(searchTitle, searchIsSerial, searchSeason, searchEpisode, searchYear)
            .apply { setOnSubtitlePicked { adopt(it) } }
            .show(parentFragmentManager, "subtitle_search")
    }

    private fun adopt(picked: SubTitle) {
        onOnlinePicked?.invoke(picked)
        if (isAdded) dismissAllowingStateLoss()
    }

    private fun commit(row: Int) {
        onRowPicked?.invoke(row)
        dismiss()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
