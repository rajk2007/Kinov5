package com.lagradost.cloudstream3.ui.home

import android.content.Context
import android.net.ConnectivityManager
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.Navigation
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.api.MovieResult
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.result.ResultFragment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * V46: taps on TMDB posters must open details FAST. The V45 flow searched the
 * preferred providers SEQUENTIALLY with a 4-second timeout each — one slow
 * provider meant 5+ seconds of silence. Now:
 *  - every resolution is cached, and the hero items are prefetched in the
 *    background while the user browses, so most hero taps open instantly;
 *  - all preferred providers are searched in PARALLEL;
 *  - the best name match wins instead of "first result of first provider";
 *  - a full-screen "Finding …" overlay appears the moment the poster is
 *    tapped, so the app always responds immediately.
 */
object KinoTapResolver {
    private const val SEARCH_TIMEOUT_MS = 6_000L
    private const val CACHE_LIMIT = 64

    // a null value means "resolved, nothing found" — a cached negative still
    // skips the search entirely on repeat taps
    private val cache = ConcurrentHashMap<String, SearchResponse?>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<SearchResponse?>>()

    // V60/V61: kdesa is gone — the home resolves its movies through the
    // CNC Verse providers now. They register as the Netflix / Prime
    // Video / Hotstar / Disney mirrors, so the tokens must match their
    // names AND class names (none of the classes contained the old "cnc"
    // token — the Netflix mirror only worked by accident).
    // V69: the providers Raj actually uses — HDHub4u for movies/series,
    // AniPm for anime. The V60 list named CNC Verse's providers, which
    // are uninstalled now: every home tap matched ZERO providers and
    // dumped the user on the search screen.
    private val targetProviders = listOf("hdhub4u", "anipm", "megaplay")

    fun cachedResult(movie: MovieResult): SearchResponse? = cache[key(movie)]

    suspend fun resolve(movie: MovieResult): SearchResponse? {
        val title = movie.displayTitle().trim()
        if (title.isBlank() || title == "Unknown") return null
        val key = title.lowercase()
        cache[key]?.let { return it }
        inFlight[key]?.let { return it.await() }
        val deferred = CompletableDeferred<SearchResponse?>()
        inFlight[key] = deferred
        return try {
            val result = searchAll(title)
            if (cache.size > CACHE_LIMIT) cache.clear()
            cache[key] = result
            deferred.complete(result)
            result
        } finally {
            inFlight.remove(key)
        }
    }

    /** Warm the cache ahead of the user — the hero is the most likely tap. */
    suspend fun prefetchAll(movies: List<MovieResult>) {
        // at most 2 concurrent provider searches — enough to have the hero
        // ready within moments without hammering the sites
        movies.distinctBy { key(it) }
            .chunked(2).forEach { batch ->
                coroutineScope {
                    batch.map { async { runCatching { resolve(it) } } }.awaitAll()
                }
            }
    }

    // V81: public wrapper for TMDB More Like This rows.
    suspend fun searchFor(title: String): SearchResponse? = searchAll(title)

    private suspend fun searchAll(query: String): SearchResponse? {
        val apis = APIHolder.apis.filter { api ->
            val nameLower = api.name.lowercase()
            val classLower = api::class.java.simpleName.lowercase()
            targetProviders.any { nameLower.contains(it) || classLower.contains(it) }
        }
        // V69: when no target provider matched by name, fall back to EVERY
        // enabled provider instead of giving up (which sent the tap to the
        // search screen).
        val searchApis = apis.ifEmpty { APIHolder.apis.toList() }
        // V46: parallel — the wall-clock wait is the slowest single provider,
        // not the sum of all of them
        val responses = coroutineScope {
            searchApis.map { api ->
                async {
                    runCatching {
                        withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                            APIRepository(api).search(query, page = 1)
                        }
                    }.getOrNull()
                }
            }.awaitAll()
        }
        val candidates = responses.mapNotNull { response ->
            (response as? Resource.Success)?.value?.items
        }.flatten()
        return bestMatch(query, candidates)
    }

    private fun bestMatch(query: String, candidates: List<SearchResponse>): SearchResponse? {
        if (candidates.isEmpty()) return null
        val wanted = normalize(query)
        fun score(candidate: SearchResponse): Int {
            val name = normalize(candidate.name)
            return when {
                name == wanted -> 100
                name.startsWith(wanted) -> 60
                name.contains(wanted) || wanted.contains(name) -> 30
                else -> 0
            }
        }
        // ties keep provider order, so the first preferred provider still wins
        return candidates.maxByOrNull { score(it) }
    }

    private fun normalize(value: String): String =
        value.lowercase().filter { it.isLetterOrDigit() || it.isWhitespace() }.trim()

    private fun key(movie: MovieResult): String = movie.displayTitle().trim().lowercase()
}

class KinoHomeFragment : Fragment() {
    private var tapJob: Job? = null
    private val resolvingTitle = mutableStateOf<String?>(null)

    // V81: live connectivity — flips the home's offline hint off the moment
    // the network returns. The callback is registered in onStart and removed
    // in onStop; the ViewModel side re-runs the background refresh.
    private val connectivityCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) {
            activity?.runOnUiThread { viewModelKino?.onConnectivityRegained() }
        }
    }
    private var viewModelKino: KinoHomeViewModel? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        // V81: capture the fragment-scoped ViewModel before composition so
        // the connectivity callback always has a live reference.
        viewModelKino = androidx.lifecycle.ViewModelProvider(this)[KinoHomeViewModel::class.java]
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                Box(modifier = Modifier.fillMaxSize()) {
                    // V83: the notification center's UI state — the list
                    // shown in the panel and the bell's unread badge.
                    val unreadNotificationCount = androidx.compose.runtime.mutableIntStateOf(
                        com.lagradost.cloudstream3.services.KinoNotificationCenter.unreadCount()
                    )
                    var showNotificationsPanel by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(false)
                    }
                    var notificationItems by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(
                            emptyList<com.lagradost.cloudstream3.services.KinoNotificationCenter.KinoNotification>()
                        )
                    }
                    KinoHomeScreen(
                        viewModel = viewModelKino!!,
                        onMovieClick = { movie -> handleMovieTap(movie) },
                        onGenreClick = { genre ->
                            val bundle = Bundle()
                            bundle.putInt("genreId", genre.id)
                            bundle.putString("genreName", genre.name)
                            val navController = Navigation.findNavController(requireActivity(), R.id.nav_host_fragment)
                            navController.navigate(R.id.navigation_genre_feed, bundle)
                        },
                        onSearchClick = {
                            activity?.findViewById<BottomNavigationView>(R.id.nav_view)?.selectedItemId = R.id.navigation_search
                        },
                        // V83: the bell's wiring — the panel lives in this
                        // fragment's state; the list refreshes when the
                        // panel opens so newly landed notifications appear
                        // without a reload.
                        showNotificationsPanel = showNotificationsPanel,
                        onDismissNotificationsPanel = {
                            showNotificationsPanel = false
                            unreadNotificationCount.intValue =
                                com.lagradost.cloudstream3.services.KinoNotificationCenter.unreadCount()
                        },
                        notifications = notificationItems,
                        unreadNotificationCount = unreadNotificationCount.intValue,
                        onNotificationsClick = {
                            notificationItems = com.lagradost.cloudstream3.services.KinoNotificationCenter.getAll()
                            unreadNotificationCount.intValue = 0
                            showNotificationsPanel = true
                            // Android 13+ asks for the system-notification
                            // permission the first time the bell is used
                            val notificationPermission = android.Manifest.permission.POST_NOTIFICATIONS
                            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                                androidx.core.content.ContextCompat.checkSelfPermission(
                                    requireContext(), notificationPermission
                                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                            ) {
                                androidx.core.app.ActivityCompat.requestPermissions(
                                    requireActivity(),
                                    arrayOf(notificationPermission),
                                    4711
                                )
                            }
                        },
                        onNotificationRead = { id ->
                            com.lagradost.cloudstream3.services.KinoNotificationCenter.markRead(id)
                            notificationItems = com.lagradost.cloudstream3.services.KinoNotificationCenter.getAll()
                            unreadNotificationCount.intValue =
                                com.lagradost.cloudstream3.services.KinoNotificationCenter.unreadCount()
                        }
                    )
                    // V83: the twice-daily TMDB buzz — book the next window
                    // slot on every home visit so the chain exists on any
                    // normal launch (KEEP keeps an existing booking).
                    com.lagradost.cloudstream3.services.KinoEngagementWorker.enqueue(requireContext())
                    // V46: instant feedback the moment a TMDB poster is tapped
                    resolvingTitle.value?.let { title ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.65f))
                                .clickable { tapJob?.cancel() },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Color(0xFFE50914))
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    "Finding \"$title\"",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Tap anywhere to cancel",
                                    color = Color.White.copy(alpha = 0.55f),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        val manager = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        manager?.unregisterNetworkCallback(connectivityCallback)
        super.onStop()
        tapJob?.cancel()
        resolvingTitle.value = null
    }

    override fun onStart() {
        super.onStart()
        val manager = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        manager?.registerNetworkCallback(
            android.net.NetworkRequest.Builder().build(),
            connectivityCallback
        )
        viewModelKino?.onConnectivityRegained()
    }

    private fun handleMovieTap(movie: MovieResult) {
        // ignore double taps while a resolution is already running
        if (tapJob?.isActive == true) return

        // instant path 1: a provider item — its details are already known
        if (!movie.providerUrl.isNullOrBlank() && !movie.providerApiName.isNullOrBlank()) {
            openDetails(movie.providerUrl!!, movie.providerApiName!!, movie.displayTitle())
            return
        }

        // instant path 2: already resolved — prefetched hero or tapped before
        KinoTapResolver.cachedResult(movie)?.let { openDetails(it.url, it.apiName, it.name); return }

        tapJob = viewLifecycleOwner.lifecycleScope.launch {
            resolvingTitle.value = movie.displayTitle()
            try {
                val best = withTimeoutOrNull(9_000L) {
                    withContext(Dispatchers.IO) { KinoTapResolver.resolve(movie) }
                }
                if (best != null) {
                    openDetails(best.url, best.apiName, best.name)
                } else {
                    MainActivity.nextSearchQuery = movie.displayTitle()
                    activity?.findViewById<BottomNavigationView>(R.id.nav_view)?.selectedItemId = R.id.navigation_search
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                // V90: "tap anywhere to cancel" on the "Finding …" overlay
                // cancels this job (Raj: "when I tap anywhere it takes me to
                // search screen so fix so it stays in home screen"). The
                // cancellation used to land in the catch below — a
                // CancellationException is an Exception — and that branch
                // opens the search screen as its fallback. A cancelled
                // lookup is not a failure: nothing is opened, the finally
                // block closes the overlay and the home stays as it is.
            } catch (insideError: Exception) {
                // V67: the guard lives INSIDE the coroutine. A throw from
                // KinoTapResolver.resolve no longer kills the process (the
                // old code had no catch here at all — a crash meant the
                // silent splash relaunch); it falls back to search instead.
                Log.e("KinoMerge", "Poster tap failed for ${movie.displayTitle()}: ${insideError.message}", insideError)
                MainActivity.nextSearchQuery = movie.displayTitle()
                activity?.findViewById<BottomNavigationView>(R.id.nav_view)?.selectedItemId = R.id.navigation_search
            } finally {
                resolvingTitle.value = null
            }
        }
    }

    private fun openDetails(url: String, apiName: String, name: String) {
        val bundle = ResultFragment.newInstance(
            url = url,
            apiName = apiName,
            name = name
        )
        val navController = Navigation.findNavController(requireActivity(), R.id.nav_host_fragment)
        navController.navigate(R.id.navigation_results_phone, bundle)
    }
}
