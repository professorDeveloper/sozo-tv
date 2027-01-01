package com.saikou.sozo_tv.adapters

import android.content.Context
import android.text.TextUtils
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.domain.player.EpisodeLabel
import com.saikou.sozo_tv.domain.player.EpisodePlace
import com.saikou.sozo_tv.domain.player.HistoryCard
import com.saikou.sozo_tv.domain.player.HistoryShelf
import com.saikou.sozo_tv.parser.models.Data

/** An episode with what it is called, so a changed name redraws its row like any other change. */
data class EpisodeRow(val data: Data, val label: EpisodeLabel)

internal fun episodeRows(episodes: List<Data>): List<EpisodeRow> =
    episodes.zip(EpisodeLabel.of(episodes), ::EpisodeRow)

internal object EpisodeRowDiff : DiffUtil.ItemCallback<EpisodeRow>() {
    override fun areItemsTheSame(oldItem: EpisodeRow, newItem: EpisodeRow): Boolean {
        val old = oldItem.data
        val new = newItem.data
        return old.session == new.session && old.episode == new.episode &&
            old.season == new.season && old.serverId == new.serverId
    }

    override fun areContentsTheSame(oldItem: EpisodeRow, newItem: EpisodeRow) = oldItem == newItem
}

/** "S2 · E1" when the season matters, "Episode 5" when it does not. */
internal fun EpisodePlace.text(context: Context): String? {
    val number = episode ?: return season?.let { context.getString(R.string.season_n, it) }
    return season?.let { context.getString(R.string.season_episode_n, it, number) }
        ?: context.getString(R.string.episode_n, number)
}

internal fun EpisodeLabel.placeText(context: Context): String? =
    if (single) null else EpisodePlace(season, number).text(context)

internal fun EpisodeLabel.text(context: Context): String =
    listOfNotNull(placeText(context), title).joinToString(" · ")
        .ifEmpty { context.getString(R.string.play) }

/** Which episode, from which source; of one that was not started yet, that it is the next. */
internal fun HistoryCard.metaText(context: Context): String =
    if (next != null) listOfNotNull(context.getString(R.string.player_hint_next_episode), place?.text(context))
        .joinToString(" · ")
    else listOfNotNull(place?.text(context), HistoryShelf.sourceName(row)).joinToString(" · ")

/** A line too long for its card is cut while the card rests and read out in full under focus. */
internal fun TextView.scrollWhen(focused: Boolean) {
    // Marquee needs a line that never wrapped; maxLines alone still wraps and then hides the rest.
    setSingleLine(true)
    ellipsize = if (focused) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
    marqueeRepeatLimit = -1
    isSelected = focused
}
