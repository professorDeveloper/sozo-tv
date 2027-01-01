package com.saikou.sozo_tv.presentation.screens.category

import android.util.Log
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.databinding.ItemMovieBinding
import com.saikou.sozo_tv.domain.model.MainModel
import com.saikou.sozo_tv.utils.loadImage

class CategoriesPageAdapter(val isDetail: Boolean = false) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        var isUpdated = false
        const val COLUMN_COUNT = 5
    }

    lateinit var clickDetaill: (MainModel) -> Unit
    fun setClickDetail(listener: (MainModel) -> Unit) {
        clickDetaill = listener
    }

    lateinit var categoriesPageInterfaceg: CategoriesPageInterface
    fun setCategoriesPageInterface(categoriesPageInterface: CategoriesPageInterface) {
        this.categoriesPageInterfaceg = categoriesPageInterface
    }


    interface CategoriesPageInterface {
        fun onCategorySelected(category: MainModel, position: Int)
    }

    var categoryTabs: ArrayList<String> = arrayListOf()
    var categoryList: ArrayList<MainModel> = arrayListOf()

    override fun getItemViewType(position: Int): Int {
        return when (position) {
            else -> COLUMN_COUNT
        }
    }

    override fun getItemCount(): Int {
        return categoryList.size
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            else -> CategoryViewHolder(ItemMovieBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (holder) {
            is CategoryViewHolder -> {
                val categoryIndex = position
                if (categoryIndex in categoryList.indices) {
                    holder.bind(categoryList[categoryIndex])
                }
            }
        }
    }

    fun updateTabs(tabList: ArrayList<String>) {
        this.categoryTabs = tabList
        notifyItemChanged(0)
    }

    fun updateCategoriesAll(newCategoryList: ArrayList<MainModel>) {
        categoryList.clear()
        categoryList.addAll(newCategoryList)
        notifyDataSetChanged()
    }

    /** Shows [titles]; the cards already there keep their place and the focus. */
    fun submit(titles: List<MainModel>) {
        val old = ArrayList(categoryList)
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = titles.size
            override fun areItemsTheSame(was: Int, now: Int) = old[was].id == titles[now].id
            override fun areContentsTheSame(was: Int, now: Int) = old[was] == titles[now]
        })
        categoryList.clear()
        categoryList.addAll(titles)
        diff.dispatchUpdatesTo(this)
    }

    fun updateCategories(newCategories: ArrayList<MainModel>) {
        val startPosition = categoryList.size
        categoryList.addAll(newCategories)
        // startPosition is captured BEFORE addAll, so it is the index of the first appended
        // item; the range must start there (a +1 desyncs the adapter -> RecyclerView crash).
        notifyItemRangeInserted(startPosition, newCategories.size)
        isUpdated = false
    }


    inner class CategoryViewHolder(private val binding: ItemMovieBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(data: MainModel) {
            binding.apply {
                binding.itemImg.loadImage(data.image)
                binding.topContainer.text = data.title
                binding.root.setOnClickListener {
                    if (isDetail) {
                        clickDetaill.invoke(data)
                    } else {
                        clickDetaill.invoke(data)
                    }
                }
                binding.root.setOnFocusChangeListener { _, hasFocus ->
                    if (hasFocus) {
                        if (bindingAdapterPosition == categoryList.size - 2 || bindingAdapterPosition == categoryList.size - 1 || bindingAdapterPosition == categoryList.size - 3 || bindingAdapterPosition == categoryList.size - 4 || bindingAdapterPosition == categoryList.size - 5) {
                            Log.d("GGG", "bind:FOCUUSEDDD ")
                            categoriesPageInterfaceg.onCategorySelected(
                                data, absoluteAdapterPosition
                            )
                        }
                    }
                    val animation = when {
                        hasFocus -> AnimationUtils.loadAnimation(
                            binding.root.context,
                            R.anim.zoom_in
                        )

                        else -> AnimationUtils.loadAnimation(
                            binding.root.context,
                            R.anim.zoom_out
                        )
                    }
                    binding.root.startAnimation(animation)
                    animation.fillAfter = true
                }
                binding.root.isFocusable = true
                binding.root.isFocusableInTouchMode = true
                val layoutParams = binding.root.layoutParams as ViewGroup.MarginLayoutParams
                layoutParams.topMargin = 14
                layoutParams.bottomMargin = 14
                binding.root.layoutParams = layoutParams

            }
        }
    }
}