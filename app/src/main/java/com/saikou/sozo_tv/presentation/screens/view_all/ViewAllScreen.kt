package com.saikou.sozo_tv.presentation.screens.view_all

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.saikou.sozo_tv.presentation.screens.home.rowTitle
import com.saikou.sozo_tv.utils.humanError
import com.saikou.sozo_tv.databinding.ViewAllScreenBinding
import com.saikou.sozo_tv.domain.model.MainModel
import com.saikou.sozo_tv.presentation.activities.PlayerActivity
import com.saikou.sozo_tv.presentation.screens.category.CategoriesPageAdapter
import com.saikou.sozo_tv.presentation.viewmodel.ViewAllViewModel
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.utils.Resource
import com.saikou.sozo_tv.utils.setupGridLayoutForCategories
import org.koin.androidx.viewmodel.ext.android.viewModel

class ViewAllScreen : Fragment() {
    private var _binding: ViewAllScreenBinding? = null
    private val binding get() = _binding!!
    private val argData by navArgs<ViewAllScreenArgs>()
    private val viewModel: ViewAllViewModel by viewModel()
    private val adapter = CategoriesPageAdapter()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = ViewAllScreenBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.viewAllTitle.text = requireContext().rowTitle(argData.argData.categoryTitle)
        binding.backBtn.setOnClickListener { findNavController().popBackStack() }
        setupRecyclerView()
        setupObservers()
        viewModel.init(argData.argData)
    }

    private fun setupRecyclerView() {
        binding.viewAllRv.adapter = adapter
        binding.viewAllRv.setupGridLayoutForCategories(adapter)

        adapter.setClickDetail { item ->
            val intent = Intent(binding.root.context, PlayerActivity::class.java)
            intent.putExtra("model", item.id)
            intent.putExtra("isMovie", !item.isSeries)
            binding.root.context.startActivity(intent)
        }

        adapter.setCategoriesPageInterface(object : CategoriesPageAdapter.CategoriesPageInterface {
            override fun onCategorySelected(category: MainModel, position: Int) {
                if (viewModel.hasMore) {
                    viewModel.loadNextPage()
                }
            }
        })

    }

    private fun setupObservers() {
        viewModel.state.observe(viewLifecycleOwner) { resource ->
            when (resource) {
                is Resource.Idle -> Unit

                is Resource.Loading -> {
                    binding.progressBar.visibility = View.VISIBLE
                    binding.viewAllRv.visibility = View.INVISIBLE
                    binding.placeHolder.root.visibility = View.GONE
                }

                is Resource.Success -> {
                    binding.progressBar.visibility = View.GONE

                    adapter.updateCategoriesAll(ArrayList(resource.data))

                    // A source that returns nothing used to hide the spinner and
                    // leave the screen blank — indistinguishable from still loading.
                    if (resource.data.isEmpty()) {
                        showPlaceHolder(getString(R.string.empty_no_results), R.drawable.ic_place_holder_search, false)
                        binding.viewAllRv.visibility = View.GONE
                        return@observe
                    }
                    binding.placeHolder.root.visibility = View.GONE

                    if (binding.viewAllRv.visibility != View.VISIBLE) {
                        binding.viewAllRv.visibility = View.VISIBLE
                        binding.viewAllRv.startAnimation(
                            AnimationUtils.loadAnimation(requireContext(), android.R.anim.fade_in)
                        )
                    }
                }

                is Resource.Error -> {
                    binding.progressBar.visibility = View.GONE
                    showPlaceHolder(requireContext().humanError(resource.throwable), R.drawable.ic_network_error, true)
                }
            }
        }

        viewModel.loadMoreState.observe(viewLifecycleOwner) { resource ->
            when (resource) {
                is Resource.Loading -> {
                }

                is Resource.Success -> {
                    adapter.updateCategories(ArrayList(resource.data))
                }

                else -> {}
            }
        }
    }

    private fun showPlaceHolder(text: String, @DrawableRes image: Int, canRetry: Boolean) {
        val placeHolder = binding.placeHolder
        placeHolder.placeholderTxt.text = text
        placeHolder.placeHolderImg.setImageResource(image)
        placeHolder.placeHolderBtn.isVisible = canRetry
        placeHolder.customButton.text = getString(R.string.retry)
        placeHolder.placeHolderBtn.setOnClickListener { viewModel.loadNextPage() }
        placeHolder.root.visibility = View.VISIBLE
        if (canRetry) placeHolder.placeHolderBtn.requestFocus()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}