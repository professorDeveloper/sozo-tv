package com.saikou.sozo_tv.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.databinding.SubtitleItemBinding
import com.saikou.sozo_tv.domain.player.SubtitleRow
import com.saikou.sozo_tv.utils.TV_FOCUS_SCALE_ROW
import com.saikou.sozo_tv.utils.applyTvFocusScale
import com.saikou.sozo_tv.utils.givenName
import com.saikou.sozo_tv.utils.loadImage

class SubtitleAdapter(
    private val rows: List<SubtitleRow>,
    private val selected: Int,
    private val onItemClick: (Int) -> Unit
) : RecyclerView.Adapter<SubtitleAdapter.ViewHolder>() {

    inner class ViewHolder(val binding: SubtitleItemBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(row: SubtitleRow, position: Int) = with(binding) {
            tvLanguage.text = root.context.givenName(row.label)
            tvInfo.text = listOf(root.context.getString(originOf(row)), row.detail)
                .filter { it.isNotEmpty() }.joinToString(" · ")

            val isSelected = position == selected
            imgSelected.isVisible = isSelected
            root.isSelected = isSelected

            flagUrl.isVisible = row.flag.isNotEmpty()
            if (row.flag.isNotEmpty()) flagUrl.loadImage(row.flag)

            root.setOnClickListener { onItemClick(position) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding =
            SubtitleItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        binding.root.isFocusable = true
        binding.root.isFocusableInTouchMode = true
        binding.root.applyTvFocusScale(TV_FOCUS_SCALE_ROW)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) =
        holder.bind(rows[position], position)

    override fun getItemCount(): Int = rows.size

    private fun originOf(row: SubtitleRow): Int = when (row.origin) {
        SubtitleRow.Origin.TRANSLATED -> R.string.subtitle_origin_ai
        SubtitleRow.Origin.SOURCE -> R.string.subtitle_origin_source
        SubtitleRow.Origin.DOWNLOADED -> R.string.subtitle_origin_downloaded
        SubtitleRow.Origin.BUILT_IN -> R.string.subtitle_origin_builtin
    }
}
