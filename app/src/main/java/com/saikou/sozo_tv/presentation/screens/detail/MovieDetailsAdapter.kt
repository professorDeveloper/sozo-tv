package com.saikou.sozo_tv.presentation.screens.detail

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.CountDownTimer
import android.text.Html
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.adapters.CastAdapter
import com.saikou.sozo_tv.data.remote.lists.UserListKind
import com.saikou.sozo_tv.databinding.ItemPlayCastBinding
import com.saikou.sozo_tv.databinding.ItemPlayDetailsHeaderBinding
import com.saikou.sozo_tv.databinding.ItemPlayDetailsSectionBinding
import com.saikou.sozo_tv.databinding.ItemPlayRecommendedBinding
import com.saikou.sozo_tv.domain.detail.Unplayable
import com.saikou.sozo_tv.domain.model.Cast
import com.saikou.sozo_tv.domain.model.DetailCategory
import com.saikou.sozo_tv.domain.model.MainModel
import com.saikou.sozo_tv.presentation.screens.bookmark.label
import com.saikou.sozo_tv.presentation.screens.category.CategoriesPageAdapter
import com.saikou.sozo_tv.presentation.screens.home.HomeAdapter
import com.saikou.sozo_tv.presentation.screens.home.vh.ViewHolderFactory
import com.saikou.sozo_tv.utils.LocalData
import com.saikou.sozo_tv.utils.givenDescription
import com.saikou.sozo_tv.utils.gone
import com.saikou.sozo_tv.utils.loadImage
import com.saikou.sozo_tv.utils.toYear
import com.saikou.sozo_tv.utils.visible
import kotlin.math.abs
import kotlin.random.Random

class MovieDetailsAdapter(
    val itemList: MutableList<HomeAdapter.HomeData> = mutableListOf(),
    private val detailsButtonListener: DetailsInterface
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    interface DetailsInterface {
        fun onCancelButtonClicked()
        fun onCastItemClicked(item: Cast)
        fun onBookMarkClicked(itme: DetailCategory, bookmark: Boolean)
        fun onListsClicked()
        fun onFindElsewhereClicked(item: DetailCategory)
        fun onWatchButtonClicked(
            item: DetailCategory,
            id: Int,
            url: String,
            title: String,
            isFree: Boolean,

            )

        fun onTrailerButtonClicked(item: DetailCategory)
    }

    /** What the header shows besides the title's own details. */
    data class HeaderState(
        val saved: Boolean = false,
        val status: UserListKind? = null,
        val trailerId: String? = null,
    )

    companion object {
        const val DETAILS_ITEM_HEADER = 11
        const val DETAILS_ITEM_SECTION = 12
        const val DETAILS_ITEM_THIRD = 13
        const val DETAILS_ITEM_FOUR = 14
        private const val MAX_GENRE_CHIPS = 3
        private const val DESCRIPTION_LINES = 4
    }

    // Adapter-scoped: a per-ViewHolder flag was reset whenever notifyItemChanged handed the header
    // a fresh holder, which pulled focus back to Watch on every bookmark toggle.
    private var initialFocusDone = false

    private var cast: List<Cast> = emptyList()
    private var recommended: List<MainModel> = emptyList()

    var header = HeaderState()
        set(value) {
            if (field == value) return
            field = value
            notifyRow(0)
        }

    /** Call when the screen's view is (re)created, so returning from a child screen re-lands focus. */
    fun resetInitialFocus() {
        initialFocusDone = false
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            DETAILS_ITEM_HEADER -> ViewHolderFactory.create(parent, viewType)
            DETAILS_ITEM_SECTION -> ViewHolderFactory.create(parent, viewType)
            DETAILS_ITEM_THIRD -> {
                val binding = ItemPlayCastBinding.inflate(
                    LayoutInflater.from(parent.context),
                    parent,
                    false
                )
                ItemPlayCastViewHolder(binding)
            }

            DETAILS_ITEM_FOUR -> {
                val binding = ItemPlayRecommendedBinding.inflate(
                    LayoutInflater.from(parent.context),
                    parent,
                    false
                )
                ItemPlayDetailsThirdViewHolder(binding)

            }

            else -> throw IllegalArgumentException("Invalid view type")
        }
    }

    override fun getItemCount(): Int {
        return itemList.size
    }

    override fun getItemViewType(position: Int): Int {
        return itemList[position].viewType
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = itemList[position]

        when (holder) {
            is ItemPlayDetailsHeaderViewHolder -> {
                if (item is DetailCategory && item.viewType == DETAILS_ITEM_HEADER) {
                    val claimInitialFocus = !initialFocusDone
                    initialFocusDone = true
                    holder.bind(item, header, detailsButtonListener, claimInitialFocus)
                }
            }

            is ItemPlayDetailsSectionViewHolder -> {
                if (item is DetailCategory && item.viewType == DETAILS_ITEM_SECTION) {
                    holder.bind(item)
                }
            }

            is ItemPlayDetailsThirdViewHolder -> {
                holder.bind(recommended)
            }

            is ItemPlayCastViewHolder -> {
                holder.bind(cast, interfaceListener = detailsButtonListener)
            }
        }

    }

    class ItemPlayDetailsThirdViewHolder(private val binding: ItemPlayRecommendedBinding) :
        RecyclerView.ViewHolder(binding.root) {
        private val recommendedAdapter = CategoriesPageAdapter(isDetail = true)
        fun bind(recommended: List<MainModel>) {
            recommendedAdapter.setClickDetail {
                LocalData.focusChangedListenerPlayerg?.invoke(it)
            }
            recommendedAdapter.updateCategoriesAll(ArrayList(recommended))
            recommendedAdapter.setCategoriesPageInterface(object :
                CategoriesPageAdapter.CategoriesPageInterface {
                override fun onCategorySelected(category: MainModel, position: Int) {
                }

            })
            // Reuse one adapter so async notifyItemChanged / recycling doesn't reset the
            // recommended row's scroll + focus.
            if (binding.recommendedRv.adapter !== recommendedAdapter) binding.recommendedRv.adapter = recommendedAdapter
            if (recommended.isEmpty()) {
                binding.textView5.gone()
            } else {
                binding.textView5.visible()
            }
        }
    }

    class ItemPlayDetailsSectionViewHolder(
        private val binding: ItemPlayDetailsSectionBinding,
    ) :
        RecyclerView.ViewHolder(binding.root) {
        private var currentLayoutId: Int? = null
        private var currentItem: DetailCategory? = null
        private var airingTimer: CountDownTimer? = null

        fun bind(item: DetailCategory) {
            currentItem = item
            // Re-inflating on every bind threw away the already-laid-out description block.
            if (currentLayoutId != R.layout.item_container_about_film) {
                replaceLayout(R.layout.item_container_about_film, binding.root.context)
            }
            updateTextViews()
        }

        private fun replaceLayout(layoutResId: Int, context: Context) {
            binding.frame.removeAllViews()
            View.inflate(context, layoutResId, binding.frame)
            currentLayoutId = layoutResId
        }

        @SuppressLint("SetTextI18n", "NewApi")
        private fun updateTextViews() {
            val yearContainer =
                binding.frame.findViewById<LinearLayout>(R.id.container_date) ?: null
            val countryContainer =
                binding.frame.findViewById<LinearLayout>(R.id.container_country) ?: null
            val genresContainer =
                binding.frame.findViewById<LinearLayout>(R.id.container_janr) ?: null
            val languageContainer =
                binding.frame.findViewById<LinearLayout>(R.id.language) ?: null
            val image = binding.frame.findViewById<ImageView>(R.id.film_image) ?: null
            val countDown = binding.frame.findViewById<TextView>(R.id.mediaCountdownText)
            val countDownText = binding.frame.findViewById<TextView>(R.id.mediaCountdown)
            // A rebind used to leave the previous timer running, so two of them wrote conflicting
            // values into the same countdown field.
            airingTimer?.cancel()
            airingTimer = null
            if (currentItem?.content?.airingSchedule?.episode != -1 && currentItem?.content?.airingSchedule?.timeUntilAiring!! > 0) {
                countDown.visible()
                countDownText.visible()
                val timeInSeconds = currentItem?.content?.airingSchedule?.timeUntilAiring ?: 0
                countDown.text = countDown.context.getString(
                    R.string.detail_next_episode_in, currentItem?.content?.airingSchedule?.episode ?: 0
                )
                val totalMillis = abs(timeInSeconds) * 1000L

                airingTimer = object : CountDownTimer(totalMillis, 1000) {
                    override fun onTick(millisUntilFinished: Long) {
                        countDownText.text = formatCountdown(millisUntilFinished / 1000)
                    }

                    override fun onFinish() {
                        countDownText.text = countDownText.context.getString(R.string.countdown_aired)
                    }
                }.also { it.start() }
            } else {
                countDown.gone()
                countDownText.gone()
            }

            currentItem?.let { item ->
                val descriptionTextView =
                    binding.frame.findViewById<TextView>(R.id.film_description_tv)
                descriptionTextView?.movementMethod = LinkMovementMethod.getInstance()
                descriptionTextView?.text =
                    Html.fromHtml(binding.root.context.givenDescription(item.content.description), Html.FROM_HTML_MODE_COMPACT)
                descriptionTextView?.isFocusable = false
                // Legacy "About Movie" metadata grid labels.
                val labelDate = binding.frame.findViewById<TextView?>(R.id.textView8)
                val labelCountry = binding.frame.findViewById<TextView?>(R.id.textView4)
                val labelLanguage = binding.frame.findViewById<TextView?>(R.id.textView9)
                val labelGenre = binding.frame.findViewById<TextView?>(R.id.labelGenre)

                languageContainer?.removeAllViews()
                countryContainer?.removeAllViews()
                yearContainer?.removeAllViews()
                genresContainer?.removeAllViews()

                // Description — hide when the provider gives none.
                val descriptionTextView2 =
                    binding.frame.findViewById<TextView?>(R.id.film_description_tv)
                descriptionTextView2?.isVisible = !item.content.description.isNullOrBlank()

                // Release Year / Studio / Category / Language are ALREADY rendered as chips in the
                // header (categoryContainer). Re-rendering them here produced a second metadata
                // layer that overlapped the header chips (faint "Studio"/"Category" labels ghosting
                // behind "Action / Adventure / Comedy"). Hide the whole duplicate grid so only the
                // header chips remain.
                labelDate?.isVisible = false
                yearContainer?.isVisible = false
                labelCountry?.isVisible = false
                countryContainer?.isVisible = false
                labelLanguage?.isVisible = false
                languageContainer?.isVisible = false
                labelGenre?.isVisible = false
                genresContainer?.isVisible = false

                image?.loadImage(item.content.coverImage.large)
            }

        }

        private fun formatCountdown(secondsInput: Long): String {
            var seconds = secondsInput
            val days = seconds / (24 * 3600)
            seconds %= 24 * 3600
            val hours = seconds / 3600
            seconds %= 3600
            val minutes = seconds / 60
            val secs = seconds % 60

            return "${days}d ${hours}h ${minutes}m ${secs}s"
        }

        private fun createCategoryTextView(context: Context, text: String): TextView {
            return TextView(context).apply {
                this.text = text
                textSize = 10f
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    rightMargin = (7 * resources.displayMetrics.density).toInt()
                }
                setBackgroundResource(R.drawable.bg_cat_tv)
                setPadding(18, 10, 18, 10)
            }
        }
    }

    class ItemPlayDetailsHeaderViewHolder(private val binding: ItemPlayDetailsHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        @SuppressLint("SetTextI18n")
        fun bind(
            item: DetailCategory,
            state: HeaderState,
            interfaceListener: DetailsInterface,
            claimInitialFocus: Boolean
        ) {
            val context = binding.root.context
            binding.backBtn.setOnClickListener {
                interfaceListener.onCancelButtonClicked()
            }
            binding.bookmark.setOnClickListener {
                interfaceListener.onBookMarkClicked(item, state.saved)
            }
            binding.icBookmark.setImageResource(if (state.saved) R.drawable.ic_bookmark_fill else R.drawable.ic_bookmark)
            binding.bookmark.contentDescription =
                context.getString(if (state.saved) R.string.my_list_remove else R.string.my_list_add)

            binding.listsButton.setOnClickListener { interfaceListener.onListsClicked() }
            binding.listsButton.contentDescription =
                state.status?.let { context.getString(it.label) } ?: context.getString(R.string.list_add_title)
            binding.listsLabel.isVisible = state.status != null
            state.status?.let { binding.listsLabel.setText(it.label) }

            binding.trailerButton.isVisible = state.trailerId != null
            binding.trailerButton.setOnClickListener { interfaceListener.onTrailerButtonClicked(item) }

            val unplayable = Unplayable.from(item.content.playable, item.content.playableReason)
            binding.watchButton.isVisible = unplayable == null
            binding.findElsewhereButton.isVisible = unplayable != null
            binding.findElsewhereButton.setOnClickListener { interfaceListener.onFindElsewhereClicked(item) }
            binding.unplayableNotice.isVisible = unplayable != null
            unplayable?.let { binding.unplayableReason.setText(it.words(item.content.playableReason)) }

            binding.watchButton.setOnClickListener {
                item.content.id.let {
                    interfaceListener.run {
                        onWatchButtonClicked(
                            item,
                            id = item.content.id,
                            url = item.content.bannerImage,
                            title = item.content.title,
                            isFree = true
                        )
                    }
                }
            }
            val density = binding.root.resources.displayMetrics.density
            fun dp(value: Int) = (value * density).toInt()

            fun chip(label: String): TextView = TextView(binding.root.context).apply {
                text = label
                setTextSize(
                    TypedValue.COMPLEX_UNIT_PX,
                    resources.getDimension(R.dimen.tv_text_caption)
                )
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                // WRAP_CONTENT: MATCH_PARENT made every chip demand the full row width, so all but
                // the first ran off the right edge of the screen.
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setBackgroundResource(R.drawable.bg_cat_tv)
                setPadding(dp(8), dp(4), dp(8), dp(4))
            }

            val genres = item.content.genres
                ?.filterNotNull()?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?: emptyList()

            val container = binding.categoryContainer
            container.removeAllViews()

            // Real release year — omitted when the provider doesn't supply one.
            item.content.seasonYear?.let { if (it > 0) container.addView(chip(it.toString())) }
            // Capped: the row is a single non-scrolling line inside a 40%-wide column, so extra
            // genres would simply be clipped off the end.
            genres.take(MAX_GENRE_CHIPS).forEach { container.addView(chip(it)) }
            // Episode count — only when known.
            item.content.episodes?.let {
                if (it > 1 || (it == 1 && item.content.isSeries)) {
                    container.addView(chip(container.context.getString(R.string.detail_episodes, it)))
                }
            }
            container.isVisible = container.childCount > 0

            binding.filmTitleTv.text = item.content.title
            // The notice needs the room: a header taller than the screen loses its buttons.
            binding.filmDescriptionTv.setLines(if (unplayable == null) DESCRIPTION_LINES else 2)
            binding.filmDescriptionTv.text = binding.root.context.givenDescription(item.content.description)
            binding.filmDescriptionTv.isVisible = !item.content.description.isNullOrBlank()

            // Land initial D-pad focus on Watch, not the Back button (leanback would otherwise
            // pick backBtn as the first focusable descendant). One-shot so bookmark toggles
            // (notifyItemChanged(0)) don't steal focus back to Watch every time.
            if (claimInitialFocus) {
                val first = if (unplayable == null) binding.watchButton else binding.findElsewhereButton
                first.post {
                    // The grid hands its focus to Back as soon as the row is laid out.
                    if (!binding.root.hasFocus() || binding.backBtn.hasFocus()) first.requestFocus()
                }
            }
        }
    }

    class ItemPlayCastViewHolder(private val binding: ItemPlayCastBinding) :
        RecyclerView.ViewHolder(binding.root) {
        private val castAdapter = CastAdapter()
        @SuppressLint("SetTextI18n")
        fun bind(castREsponse: List<Cast>, interfaceListener: DetailsInterface) {
            castAdapter.setOnItemClickListener {
                interfaceListener.onCastItemClicked(it)
            }
            // Always clear the spinner once cast has resolved (empty OR not). Some providers —
            // notably the extension sources — don't expose character data, so an empty list is a
            // valid terminal state, not "still loading". Collapse the row instead of spinning.
            binding.castProgress.gone()
            if (castREsponse.isEmpty()) {
                binding.castRv.gone()
                binding.root.gone()
            } else {
                binding.root.visible()
                binding.castRv.visible()
            }
            castAdapter.submitList(ArrayList(castREsponse))
            // Reuse one adapter so async notifyItemChanged / row recycling doesn't reset the
            // cast row's horizontal scroll + focused cell.
            if (binding.castRv.adapter !== castAdapter) binding.castRv.adapter = castAdapter
        }
    }

    fun submitList(list: List<HomeAdapter.HomeData>) {
        val result = DiffUtil.calculateDiff(object : DiffUtil.Callback() {

            override fun getOldListSize(): Int = itemList.size

            override fun getNewListSize(): Int = list.size

            /**
             * Ikkala ro‘yxatdagi bir xil elementlarni tekshiradi (masalan, ID orqali).
             */
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val oldItem = itemList[oldItemPosition]
                val newItem = list[newItemPosition]

                return oldItem is DetailCategory && newItem is DetailCategory &&
                        oldItem.viewType == newItem.viewType &&
                        oldItem.content.id == newItem.content.id
            }

            /**
             * Ikkala ro‘yxatdagi elementlar mazmunining bir xil ekanligini tekshiradi.
             */
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val oldItem = itemList[oldItemPosition]
                val newItem = list[newItemPosition]
                return oldItem == newItem
            }
        })

        itemList.clear()
        itemList.addAll(list)
        result.dispatchUpdatesTo(this)
    }

    //
    fun submitRecommendedMovies(movies: List<MainModel>) {
        recommended = movies
        notifyRow(3)
    }

    fun submitCast(cast: List<Cast>) {
        this.cast = cast
        notifyRow(2)
    }

    // Cast / recommendations can resolve before the detail itself, i.e. before the rows exist.
    private fun notifyRow(position: Int) {
        if (position in itemList.indices) notifyItemChanged(position)
    }
//
//    fun submitCast(cast: CastResponse?) {
//        this.castResponse.clear()
//        this.castResponse.addAll(cast!!.cast!!)
//        notifyItemChanged(3)
//    }
}