package com.saikou.sozo_tv.adapters

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.AsyncListDiffer
import androidx.recyclerview.widget.DiffUtil
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.databinding.ItemMovieHistoryBinding
import com.saikou.sozo_tv.domain.player.HistoryCard
import com.saikou.sozo_tv.utils.loadImage
import java.util.concurrent.TimeUnit

class HistoryAdapter : RecyclerView.Adapter<HistoryAdapter.HistoryViewHolder>() {
    private val differ = AsyncListDiffer(this, object : DiffUtil.ItemCallback<HistoryCard>() {
        override fun areItemsTheSame(oldItem: HistoryCard, newItem: HistoryCard) =
            oldItem.row.session == newItem.row.session
        override fun areContentsTheSame(oldItem: HistoryCard, newItem: HistoryCard) =
            oldItem == newItem
    })
    private val list get() = differ.currentList
    private lateinit var setItemHistoryListener: (WatchHistoryEntity) -> Unit
    fun setItemHistoryListener(listener: (WatchHistoryEntity) -> Unit) {
        setItemHistoryListener = listener
    }

    fun submitList(newList: List<HistoryCard>) {
        differ.submitList(newList.toList())
    }

    inner class HistoryViewHolder(private val itemBinding: ItemMovieHistoryBinding) :
        RecyclerView.ViewHolder(itemBinding.root) {
        fun bind(card: HistoryCard) {
            val item = card.row
            itemBinding.apply {
                val ctx = root.context

                // The show, not the episode label. `title` is stored as
                // "<episode title> - Episode N", which came out as "Play -
                // Episode 1" for a single-episode movie and "Episode 0 -
                // Episode 1" for an untitled one. mediaName is the name a
                // person actually recognises.
                movieTitle.text = item.mediaName.ifBlank { item.title }
                movieTitle.scrollWhen(root.isFocused)
                timeStr.scrollWhen(root.isFocused)
                root.setOnFocusChangeListener { _, focused ->
                    movieTitle.scrollWhen(focused)
                    timeStr.scrollWhen(focused)
                }

                // Episode and source belong under the title as ordinary text,
                // not stamped across the poster in a red badge that wrapped to
                // two lines and hid a third of the artwork.
                val meta = card.metaText(ctx)
                timeStr.text = meta
                timeStr.isVisible = meta.isNotEmpty()

                // Where you stopped sits on the bar that shows it. This slot
                // used to hold `categoryProperty + " - " + release_year`, and
                // both are written empty/placeholder by the player — every card
                // read "- 2024/01/01".
                val total = item.totalDuration
                val position = item.lastPosition.coerceIn(0L, if (total > 0) total else Long.MAX_VALUE)
                infoItem.text = if (total > 0) {
                    ctx.getString(
                        R.string.history_progress_of,
                        formatMillisToTime(position),
                        formatMillisToTime(total),
                    )
                } else {
                    formatMillisToTime(position)
                }

                // A ProgressBar with max = 0 renders full, so an unknown
                // duration made a title stopped 13 seconds in look watched.
                progressBar.isVisible = total > 0
                if (total > 0) {
                    progressBar.max = total.toInt()
                    progressBar.progress = position.toInt()
                }

                // The old test was `lastPosition - totalDuration > -30000`,
                // which is true for ANY position when the duration is unknown —
                // so the badge showed on every card in the grid.
                val remaining = if (total > 0) total - position else -1L
                movieStatus.isVisible = remaining in 0 until 60_000
                movieStatus.text = ctx.getString(
                    if (remaining in 0 until 1_000) R.string.history_finished
                    else R.string.history_almost_finished
                )

                coverImage.loadImage(item.image)
                root.setOnClickListener { setItemHistoryListener.invoke(item) }
            }
        }
    }


    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
        return HistoryViewHolder(
            ItemMovieHistoryBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
        )
    }

    override fun getItemCount(): Int {
        return list.size
    }

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        holder.bind(list[position])
    }

    @SuppressLint("DefaultLocale")
    fun formatMillisToTime(millis: Long): String {
        val hours = TimeUnit.MILLISECONDS.toHours(millis)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(millis) % 60
        val seconds = TimeUnit.MILLISECONDS.toSeconds(millis) % 60

        return String.format("%02d:%02d:%02d", hours, minutes, seconds)
    }
}