package com.saikou.sozo_tv.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.AsyncListDiffer
import androidx.recyclerview.widget.RecyclerView
import com.saikou.sozo_tv.databinding.EpisodeItemBinding
import com.saikou.sozo_tv.parser.models.Data
import com.saikou.sozo_tv.utils.LocalData
import com.saikou.sozo_tv.utils.applyTvFocusScale
import com.saikou.sozo_tv.utils.loadImage

class SeriesPageAdapter : RecyclerView.Adapter<SeriesPageAdapter.EpisodeViewHolder>() {

    private val differ = AsyncListDiffer(this, EpisodeRowDiff)
    private val rows get() = differ.currentList
    private var progress: Map<String, Pair<Long, Long>> = emptyMap()
    private var onItemClicked: ((Data, Int) -> Unit)? = null

    val episodes: List<Data> get() = rows.map { it.data }

    fun setOnItemClickedListener(listener: (Data, Int) -> Unit) {
        onItemClicked = listener
    }

    /** [onCommitted] runs once the rows are in place, which is when one of them can be focused. */
    fun submitList(next: List<Data>, onCommitted: () -> Unit = {}) =
        differ.submitList(episodeRows(next), onCommitted)

    /** Position and duration by episode reference. Only the rows whose bar moved are redrawn. */
    fun setProgress(next: Map<String, Pair<Long, Long>>) {
        val previous = progress
        progress = next
        rows.forEachIndexed { index, row ->
            if (previous[row.data.session] != next[row.data.session]) notifyItemChanged(index, PROGRESS)
        }
    }

    override fun getItemCount(): Int = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = EpisodeViewHolder(
        EpisodeItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun onBindViewHolder(holder: EpisodeViewHolder, position: Int) =
        holder.bind(rows[position])

    override fun onBindViewHolder(holder: EpisodeViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it == PROGRESS }) holder.bindProgress(rows[position].data)
        else holder.bind(rows[position])
    }

    inner class EpisodeViewHolder(private val binding: EpisodeItemBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(row: EpisodeRow) {
            val (data, label) = row
            binding.apply {
                val context = root.context
                // Without a title the number is the line under the picture; saying it twice adds nothing.
                country.isVisible = label.title != null && !label.single
                country.text = label.placeText(context)
                topContainer.text = label.title ?: label.text(context)
                topContainer.scrollWhen(root.isFocused)
                root.applyTvFocusScale { _, focused -> topContainer.scrollWhen(focused) }
                root.setOnClickListener {
                    val clicked = bindingAdapterPosition
                    if (clicked != RecyclerView.NO_POSITION) onItemClicked?.invoke(rows[clicked].data, clicked)
                }
                itemImg.loadImage(data.snapshot ?: LocalData.anime404)
            }
            bindProgress(data)
        }

        fun bindProgress(data: Data) {
            val percent = episodeProgressPercent(data.session?.let(progress::get))
            binding.progressBar.isVisible = percent != null
            binding.progressBar.max = 100
            binding.progressBar.progress = percent ?: 0
        }
    }

    private companion object {
        const val PROGRESS = "episode-progress"
    }
}
