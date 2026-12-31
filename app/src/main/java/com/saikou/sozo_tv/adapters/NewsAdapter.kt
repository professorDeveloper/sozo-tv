package com.saikou.sozo_tv.adapters

import android.content.Context
import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit
import android.icu.text.RelativeDateTimeFormatter.Direction
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.local.pref.NewsPreferences
import com.saikou.sozo_tv.data.model.NewsItem
import com.saikou.sozo_tv.databinding.ItemFeaturedNewsBinding
import java.text.DateFormat
import java.util.Date

class NewsAdapter(
    private val context: Context,
    private var items: List<NewsItem> = emptyList(),
    private val onItemClick: (NewsItem, Int) -> Unit = { _, _ -> }
) : RecyclerView.Adapter<NewsAdapter.NewsViewHolder>() {

    private val newsPreferences = NewsPreferences(context)

    inner class NewsViewHolder(val binding: ItemFeaturedNewsBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: NewsItem, position: Int) {
            binding.newsTitle.text = item.title
            binding.newsDescription.text = item.description
            binding.publishedTime.text = timeAgo(item.timestamp)
            binding.actionButton.text = item.action

            val isRead = newsPreferences.isRead(item.id)
            updateUnreadState(item.copy(isRead = isRead))

            binding.root.setOnClickListener {
                onItemClick(item, position)
            }
        }

        private fun updateUnreadState(item: NewsItem) {
            if (item.isRead) {
                binding.unreadIndicator.visibility = android.view.View.GONE
                binding.newsTitle.setTypeface(null, android.graphics.Typeface.NORMAL)
                binding.root.background = ContextCompat.getDrawable(
                    binding.root.context,
                    R.drawable.tv_news_item_background
                )
                binding.newsTitle.alpha = 0.8f
                binding.newsDescription.alpha = 0.7f
            } else {
                binding.unreadIndicator.visibility = android.view.View.VISIBLE
                binding.newsTitle.setTypeface(null, android.graphics.Typeface.BOLD)
                binding.newsTitle.alpha = 1.0f
                binding.newsDescription.alpha = 1.0f
            }
        }

    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NewsViewHolder {
        val binding = ItemFeaturedNewsBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return NewsViewHolder(binding)
    }

    override fun onBindViewHolder(holder: NewsViewHolder, position: Int) {
        holder.bind(items[position], position)
    }

    override fun getItemCount(): Int = items.size

    fun update(newItems: List<NewsItem>) {
        items = newItems.sortedWith(
            compareBy<NewsItem> { newsPreferences.isRead(it.id) }
                .thenByDescending { it.priority.ordinal }
                .thenByDescending { it.timestamp }
        )
        notifyDataSetChanged()
    }

    fun markAsRead(position: Int) {
        if (position in items.indices) {
            val newsItem = items[position]
            newsPreferences.markAsRead(newsItem.id)
            notifyItemChanged(position)
        }
    }

    fun getUnreadCount(): Int {
        return items.count { !newsPreferences.isRead(it.id) }
    }

    private fun timeAgo(timestamp: Long): String {
        if (timestamp <= 0) return ""
        val then = if (timestamp < 10000000000L) timestamp * 1000 else timestamp
        val minutes = (System.currentTimeMillis() - then) / 60_000
        val days = minutes / (24 * 60)
        val locale = context.resources.configuration.locales[0]
        val words = RelativeDateTimeFormatter.getInstance(locale)
        val (count, unit) = when {
            minutes < 1 -> return words.format(Direction.PLAIN, AbsoluteUnit.NOW)
            minutes < 60 -> minutes to RelativeUnit.MINUTES
            days < 1 -> minutes / 60 to RelativeUnit.HOURS
            days < 7 -> days to RelativeUnit.DAYS
            days < 30 -> days / 7 to RelativeUnit.WEEKS
            days < 365 -> days / 30 to RelativeUnit.MONTHS
            days <= 365 * 5 -> days / 365 to RelativeUnit.YEARS
            else -> return DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(then))
        }
        return words.format(count.toDouble(), Direction.LAST, unit)
    }
}
