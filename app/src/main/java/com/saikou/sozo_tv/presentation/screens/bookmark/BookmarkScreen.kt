package com.saikou.sozo_tv.presentation.screens.bookmark

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.adapters.ChannelsAdapter
import com.saikou.sozo_tv.adapters.CharactersPageAdapter
import com.saikou.sozo_tv.components.TvOptionChipView
import com.saikou.sozo_tv.data.model.BookmarkType
import com.saikou.sozo_tv.data.model.Channel
import com.saikou.sozo_tv.data.remote.lists.ListFolder
import com.saikou.sozo_tv.data.remote.lists.UserListItem
import com.saikou.sozo_tv.data.remote.lists.UserListKind
import com.saikou.sozo_tv.databinding.BookmarkScreenBinding
import com.saikou.sozo_tv.domain.lists.ListRules
import com.saikou.sozo_tv.domain.model.MainModel
import com.saikou.sozo_tv.presentation.activities.LiveTvActivity
import com.saikou.sozo_tv.presentation.activities.MainActivity
import com.saikou.sozo_tv.presentation.activities.PlayerActivity
import com.saikou.sozo_tv.presentation.screens.category.CategoriesPageAdapter
import com.saikou.sozo_tv.presentation.screens.profile.MyAccountPage
import com.saikou.sozo_tv.presentation.viewmodel.BookmarkViewModel
import com.saikou.sozo_tv.utils.LocalData.isBookmarkClicked
import com.saikou.sozo_tv.utils.keepFocusAlive
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.viewModel

class BookmarkScreen : Fragment() {
    private var _binding: BookmarkScreenBinding? = null
    private val binding get() = _binding!!
    private val model: BookmarkViewModel by viewModel()

    private val titlesAdapter = CategoriesPageAdapter(isDetail = true)
    private val characterAdapter = CharactersPageAdapter()

    private data class Tab(val type: BookmarkType, @StringRes val name: Int, val list: UserListKind? = null)

    private val tabs = (listOf(UserListKind.FAVORITES) + UserListKind.STATUSES)
        .map { Tab(BookmarkType.MEDIA, it.label, it) } +
        Tab(BookmarkType.CHARACTER, R.string.characters) +
        Tab(BookmarkType.TV_CHANNEL, R.string.tv_channels)
    private var tab = tabs.first()
    private val bookmarkType get() = tab.type

    private var titles: BookmarkViewModel.SavedTitles? = null

    /** The folder of My List on screen, or null for all of it. */
    private var folderId: String? = null
    private var folderChips: List<Pair<String?, String?>> = emptyList()
    private var shown: List<UserListItem> = emptyList()

    /**
     * All tabs share one grid and one placeholder, and all the observers
     * fire whether or not their tab is showing. Each used to set that shared
     * visibility from its own condition, so an empty Bookmarks tab had its
     * placeholder wiped the moment the character list arrived. The observers now
     * only record what they loaded; [renderTab] alone decides what is on screen.
     */
    private var characterCount = 0
    private var channelCount = 0
    private val channelsAdapter by lazy {
        ChannelsAdapter {
            val url = it.iptvUrls.firstOrNull()
            if (url == null) {
                Toast.makeText(requireContext(), getString(R.string.no_stream_available), Toast.LENGTH_SHORT).show()
                return@ChannelsAdapter
            }
            val intent = Intent(requireContext(), LiveTvActivity::class.java)
            intent.putExtra("url", url)
            intent.putExtra("title", it.name)
            intent.putExtra("data", it)
            requireActivity().startActivity(intent)
        }
    }

    private fun renderTab() {
        val b = _binding ?: return
        val count = when (bookmarkType) {
            BookmarkType.MEDIA -> shown.size
            BookmarkType.CHARACTER -> characterCount
            BookmarkType.TV_CHANNEL -> channelCount
        }
        val nextAdapter = when (bookmarkType) {
            BookmarkType.MEDIA -> titlesAdapter
            BookmarkType.CHARACTER -> characterAdapter
            BookmarkType.TV_CHANNEL -> channelsAdapter
        }
        // renderTab() runs from THREE independent observers (titles, characters,
        // channels), each firing whenever its own query lands regardless of which tab
        // is showing. RecyclerView.setAdapter has no identity short-circuit — it
        // recycles and detaches every child, including the one holding the D-pad — so
        // a character query resolving a second after the media grid painted tore focus
        // out of the poster the user had just moved to and dropped it on the rail.
        // HomeAdapter.kt:359 and EpisodeScreen.kt:159 guard the same way.
        b.root.keepFocusAlive {
            if (b.bookmarkRv.adapter !== nextAdapter) b.bookmarkRv.adapter = nextAdapter
            b.bookmarkRv.setNumColumns(4)
            b.bookmarkRv.visibility = if (count == 0) View.GONE else View.VISIBLE
            // An empty list is only called empty once the account has had its say.
            b.bookmarkPlaceHolder.root.isVisible =
                count == 0 && !(bookmarkType == BookmarkType.MEDIA && titles?.asking != false)
        }
        val unreachable = bookmarkType == BookmarkType.MEDIA && titles?.let { it.signedIn && it.reached == false } == true
        b.listNotice.isVisible = unreachable && count > 0
        val guest = bookmarkType == BookmarkType.MEDIA && titles?.signedIn == false
        b.bookmarkPlaceHolder.placeHolderBtn.isVisible = guest
        // Saying "no movie or serial" on the Characters tab describes the wrong list.
        b.bookmarkPlaceHolder.placeholderTxt.setText(
            when (bookmarkType) {
                BookmarkType.MEDIA -> when {
                    guest -> R.string.list_empty_signed_out
                    unreachable -> R.string.list_unreachable
                    folderId != null -> R.string.folder_empty
                    else -> R.string.list_empty
                }
                BookmarkType.CHARACTER -> R.string.empty_no_characters
                BookmarkType.TV_CHANNEL -> R.string.empty_no_channels
            }
        )
    }
    private var lastScrollY = 0

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = BookmarkScreenBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupTabs()
        setupVerticalGridView()

        titlesAdapter.setClickDetail { card -> shown.getOrNull(card.id)?.let(::openTitle) }
        binding.bookmarkPlaceHolder.customButton.setText(R.string.login)
        binding.bookmarkPlaceHolder.placeHolderBtn.setOnClickListener {
            (activity as? MyAccountPage.AuthNavigator)?.openLogin()
        }
        characterAdapter.setClickListener { openPlayerCharacter(it.id) }


        model.savedTitles.observe(viewLifecycleOwner) { saved ->
            if (saved.kind != tab.list) return@observe
            val sameList = titles?.kind == saved.kind
            titles = saved
            showFolders(saved.folders)
            showTitles(rebind = !sameList)
        }

        model.characterData.observe(viewLifecycleOwner) { characters ->
            characterCount = characters.size
            characterAdapter.updateCharacters(characters)
            renderTab()
        }

        model.channelData.observe(viewLifecycleOwner) { channels ->
            val channelList = channels.map {
                Channel(
                    it.id,
                    it.name,
                    arrayListOf(it.iptvUrl),
                    arrayListOf(),
                    it.language,
                    it.country,
                    it.isGeoBlocked
                )
            }
            channelCount = channelList.size
            channelsAdapter.updateChannels(channelList)
            renderTab()
        }

        titlesAdapter.setCategoriesPageInterface(object :
            CategoriesPageAdapter.CategoriesPageInterface {
            override fun onCategorySelected(category: MainModel, position: Int) {
            }
        })
    }

    /** Also on the way back from a title or from signing in: either may have changed the list. */
    override fun onStart() {
        super.onStart()
        openTab(tab)
    }

    private fun List<UserListItem>.toCards() = mapIndexedTo(ArrayList<MainModel>()) { index, item ->
        MainModel(
            id = index,
            title = item.title.orEmpty(),
            idMal = -1,
            image = item.thumbnail.orEmpty(),
            genres = null,
            studios = null,
            averageScore = -1,
        )
    }

    private fun showTitles(rebind: Boolean = false) {
        val saved = titles ?: return
        val folder = saved.folders.firstOrNull { it.id == folderId }
        val next = folder?.let { ListRules.inFolder(saved.items, it) } ?: saved.items
        // The account usually says what is already on screen, and a needless rebind costs
        // the viewer their place in the grid.
        val changed = rebind || next != shown
        shown = next
        if (changed) titlesAdapter.updateCategoriesAll(next.toCards())
        renderTab()
    }

    private fun showFolders(folders: List<ListFolder>) {
        if (folders.none { it.id == folderId }) folderId = null
        val chips = if (folders.isEmpty()) emptyList()
        else listOf(null to getString(R.string.folder_all)) + folders.map { it.id to it.name }
        binding.folderBar.isVisible = chips.isNotEmpty()
        if (chips != folderChips || binding.folderChips.childCount != chips.size) {
            folderChips = chips
            binding.root.keepFocusAlive {
                binding.folderChips.removeAllViews()
                chips.forEach { (id, name) -> binding.folderChips.addView(folderChip(id, name.orEmpty())) }
            }
        }
        markFolder()
    }

    private fun folderChip(id: String?, name: String) = TvOptionChipView(requireContext()).apply {
        text = name
        tag = id
        layoutParams = chipParams()
        setOnClickListener {
            folderId = id
            markFolder()
            showTitles()
        }
    }

    private fun markFolder() = binding.folderChips.children.forEach { it.isSelected = it.tag == folderId }

    private fun chipParams() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { marginEnd = (12 * resources.displayMetrics.density).toInt() }

    private fun setupTabs() {
        binding.listTabs.removeAllViews()
        tabs.forEach { entry ->
            binding.listTabs.addView(TvOptionChipView(requireContext()).apply {
                setText(entry.name)
                tag = entry
                layoutParams = chipParams()
                setOnClickListener {
                    openTab(entry)
                    showTopBar()
                }
            })
        }
    }

    private fun openTab(next: Tab) {
        tab = next
        if (next.list != UserListKind.FAVORITES) binding.folderBar.isVisible = false
        binding.listTabs.children.forEach { it.isSelected = it.tag == next }
        when (next.type) {
            BookmarkType.MEDIA -> next.list?.let {
                if (titles?.kind != it) {
                    titles = null
                    shown = emptyList()
                }
                model.openList(it)
            }
            BookmarkType.CHARACTER -> model.getAllCharacterBookmarks()
            BookmarkType.TV_CHANNEL -> model.getAllChannelBookmarks()
        }
        renderTab()
    }

    private fun setupVerticalGridView() {
        binding.bookmarkRv.setNumColumns(4)
        binding.bookmarkRv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            private var isTopBarHidden = false

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                val layoutManager = binding.bookmarkRv.layoutManager as? GridLayoutManager
                val firstVisibleItemPosition =
                    layoutManager?.findFirstCompletelyVisibleItemPosition() ?: 0
                val isScrollingDown = dy > 0 && dy > lastScrollY
                lastScrollY = dy

                if (isScrollingDown && !isTopBarHidden && firstVisibleItemPosition > 0) {
                    isTopBarHidden = true
                    hideTopBar()
                } else if ((firstVisibleItemPosition == 0 || dy <= 0) && isTopBarHidden) {
                    isTopBarHidden = false
                    showTopBar()
                }
            }
        })
    }

    private fun hideTopBar() {
        binding.topBar.animate().translationY(-binding.topBar.height.toFloat())
            .setDuration(200)
            .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator()).start()
    }

    private fun showTopBar() {
        binding.topBar.animate().translationY(0f).setDuration(200)
            .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator()).start()
    }

    private fun openPlayerCharacter(id: Int) {
        val intent = Intent(requireActivity(), PlayerActivity::class.java)
        intent.putExtra("character", id)
        requireActivity().startActivity(intent)
        isBookmarkClicked = true
    }

    private fun openTitle(item: UserListItem) {
        viewLifecycleOwner.lifecycleScope.launch {
            val page = model.pageId(item)
            if (page != null) openPlayer(page)
            else startActivity(
                Intent(requireContext(), MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_SEARCH_QUERY, item.title.orEmpty())
            )
        }
    }

    private fun openPlayer(id: Int) {
        val intent = Intent(requireActivity(), PlayerActivity::class.java)
        intent.putExtra("model", id)
        requireActivity().startActivity(intent)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}