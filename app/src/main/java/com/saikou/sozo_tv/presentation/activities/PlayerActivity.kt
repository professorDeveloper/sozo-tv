package com.saikou.sozo_tv.presentation.activities

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.extensions.ExtensionContentRegistry
import com.saikou.sozo_tv.data.extensions.ExtensionEngine
import com.saikou.sozo_tv.data.local.entity.WatchHistoryEntity
import com.saikou.sozo_tv.data.repository.HistoryEpisodes
import com.saikou.sozo_tv.databinding.ActivityPlayerBinding
import com.saikou.sozo_tv.domain.player.HistoryIdentity
import com.saikou.sozo_tv.parser.sources.ExtensionParser
import com.saikou.sozo_tv.presentation.screens.detail.CastDetailScreenArgs
import com.saikou.sozo_tv.presentation.screens.play.SeriesPlayerScreenArgs
import com.saikou.sozo_tv.presentation.viewmodel.DetailViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

class PlayerActivity : AppCompatActivity() {
    private val detailViewModel: DetailViewModel by viewModel()
    private val historyEpisodes: HistoryEpisodes by inject()
    private var lookup: Job? = null
    private lateinit var binding: ActivityPlayerBinding
    private var categoryDetails: Int = -1
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val navController =
            (supportFragmentManager.findFragmentById(R.id.nav_main_fragment) as NavHostFragment).navController
        categoryDetails = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getIntExtra("model", -1)
        } else {
            intent.getIntExtra("model", -1)
        }

        val isHistory = intent.getBooleanExtra("isHistory", false)

        if (isHistory) {
            openHistory(navController)
        } else {
            val character = intent.getIntExtra("character", -1)
            if (character != -1) {
                val navInflater = navController.navInflater
                val graph = navInflater.inflate(R.navigation.play_graph)
                graph.setStartDestination(R.id.castDetailScreen)
                navController.setGraph(
                    graph,
                    startDestinationArgs = CastDetailScreenArgs(character).toBundle()
                )
            } else {
                loadTitle(categoryDetails)
            }
        }
    }

    private fun loadTitle(id: Int) {
        detailViewModel.setRetry {
            detailViewModel.loadAnimeById(id = id)
            detailViewModel.loadCast(id = id)
            detailViewModel.loadRelations(id = id)
            detailViewModel.checkBookmark(id = id)
        }
        detailViewModel.retry()
    }

    /**
     * Plays the saved row, or first finds which episode of its title it is about. Until that is
     * known the title's page is what loads here, and where it stays when there is no such episode.
     */
    private fun openHistory(navController: NavController) {
        val session = intent.getStringExtra("session").orEmpty()
        val link = intent.getStringExtra("mediaId").orEmpty()
        val saved = HistoryEpisodes.Opening(
            session, intent.getIntExtra("page", -1), intent.getIntExtra("epIndex", -1),
        )
        ExtensionParser.decodeLink(link)?.let { (provider, url) ->
            ExtensionParser.decodeLink(session)?.let { ExtensionEngine.shared.voices.follow(provider, url, it.second) }
        }
        val next = intent.getIntExtra(EXTRA_NEXT, 0).takeIf { it > 0 }
        if (next == null && !HistoryIdentity.needsLookup(session, intent.getBooleanExtra("isSeries", true))) {
            playHistory(navController, saved)
            return
        }
        lookup?.cancel()
        lookup = lifecycleScope.launch {
            val found = try {
                withContext(Dispatchers.IO) {
                    if (next != null) historyEpisodes.next(link, next) else historyEpisodes.open(session, link)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("PlayerActivity", "no episode for a saved row: ${e.message}")
                null
            }
            val title = if (next != null) ExtensionParser.decodeLink(link)
                else HistoryIdentity.awaited(session)?.let { it.provider to it.contentUrl }
            withStarted {
                when {
                    found != null -> playHistory(navController, found)
                    title == null -> playHistory(navController, saved)
                    else -> loadTitle(
                        ExtensionContentRegistry.encode(
                            title.first, title.second, intent.getBooleanExtra("isAnime", false),
                            intent.getStringExtra("image"), intent.getStringExtra("animeTitle"),
                        )
                    )
                }
            }
        }
        detailViewModel.setRetry { openHistory(navController) }
    }

    private fun playHistory(navController: NavController, episode: HistoryEpisodes.Opening) {
        val graph = navController.navInflater.inflate(R.navigation.play_graph)
        graph.setStartDestination(R.id.seriesPlayerScreen)
        navController.setGraph(
            graph,
            startDestinationArgs = SeriesPlayerScreenArgs(
                idMal = -1,
                id = episode.session,
                currentPage = episode.page,
                currentIndex = episode.index,
                name = intent.getStringExtra("animeTitle").orEmpty(),
                image = intent.getStringExtra("image").orEmpty(),
                seriesMainId = intent.getStringExtra("mediaId").orEmpty(),
                currentEpisode = (episode.index + 1).toString()
            ).toBundle()
        )
    }

    companion object {
        private const val EXTRA_NEXT = "next"

        /** Goes on with what [row] says was being watched, or with the episode [next] of that title. */
        fun historyIntent(context: Context, row: WatchHistoryEntity, next: Int? = null) =
            Intent(context, PlayerActivity::class.java)
                .putExtra("isHistory", true)
                .putExtra(EXTRA_NEXT, next ?: 0)
                .putExtra("session", row.session)
                .putExtra("page", row.page)
                .putExtra("epIndex", row.epIndex)
                .putExtra("mediaId", row.categoryid)
                .putExtra("image", row.image)
                .putExtra("animeTitle", row.mediaName)
                .putExtra("isSeries", row.isSeries)
                .putExtra("isAnime", row.isAnime)
    }
}
