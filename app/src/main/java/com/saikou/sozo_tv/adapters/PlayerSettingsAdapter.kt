package com.saikou.sozo_tv.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.saikou.sozo_tv.utils.TV_FOCUS_SCALE_ROW
import com.saikou.sozo_tv.utils.applyTvFocusScale
import com.saikou.sozo_tv.utils.givenName
import com.saikou.sozo_tv.databinding.ItemPlayerSettingBinding

data class SettingRow(
    val label: String,
    val value: String = "",
    val ticked: Boolean = false,
)

class PlayerSettingsAdapter(
    private val rows: List<SettingRow>,
    private val onPick: (Int) -> Unit,
) : RecyclerView.Adapter<PlayerSettingsAdapter.VH>() {

    inner class VH(private val binding: ItemPlayerSettingBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(row: SettingRow, position: Int) = with(binding) {
            settingLabel.text = row.label
            settingValue.text = root.context.givenName(row.value)
            settingValue.isVisible = row.value.isNotEmpty()
            settingTick.isVisible = row.ticked
            root.isFocusable = true
            root.isFocusableInTouchMode = true
            root.setOnClickListener { onPick(position) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(
        ItemPlayerSettingBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            .also { it.root.applyTvFocusScale(TV_FOCUS_SCALE_ROW) }
    )

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(rows[position], position)

    override fun getItemCount() = rows.size
}
