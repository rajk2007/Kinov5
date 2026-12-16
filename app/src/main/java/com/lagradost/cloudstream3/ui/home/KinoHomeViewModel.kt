package com.lagradost.cloudstream3.ui.home

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.api.MovieResult
import com.lagradost.cloudstream3.api.TMDBApi
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStore.setKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext

/** V45: the home feed is a content-discovery feed — semantic sections, not provider rows. */
enum class HomeSectionType {
    TRENDING_NOW, LATEST_RELEASES, TOP10_TODAY, KINO_RECOMMENDS, GENRE_PICKS,
    ANIME_SPOTLIGHT, BINGE_SERIES, HIDDEN_GEMS, MINDBENDING, K_DRAMA,
    INDIAN, SOUTH_INDIAN, BENGALI, CRIME_MYSTERY, ACTION, BECAUSE_YOU_WATCHED,
    PROVIDER_ROW
}

data class HomeRow(
    val title: String,
    val items: List<MovieResult>,
    val sectionType: HomeSectionType,
    val isPersonalized: Boolean = false
)

data class HeroBannerItem(
    val movie: MovieResult,
    val backdropUrl: String?,
    val title: String,
    val year: String?,
    val rating: String?,
    val genre: String?,
    // V88: minutes, for the duration pill under the hero deck. TMDB's
    // list endpoints carry no runtime, so the banner posts with null and
    // fillHeroRuntimes() fills it in from /{type}/{id} right after.
    val runtime: Int? = null
)

/** V45: Genre Picks cards open a curated feed for that genre. */
data class GenrePick(val id: Int, val name: String)

val KinoGenrePicks = listOf(
    GenrePick(28, "Action"),
    GenrePick(35, "Comedy"),
    GenrePick(10749, "Romance"),
    GenrePick(53, "Thriller"),
    GenrePick(27, "Horror"),
)

class KinoHomeViewModel : ViewModel() {
    enum class NetworkState { Loading, Online, Slow, Offline }

    private val _homeRows = MutableStateFlow<List<HomeRow>>(emptyList())
    val homeRows: StateFlow<List<HomeRow>> = _homeRows.asStateFlow()
    private val _heroBannerItems = MutableStateFlow<List<HeroBannerItem>>(emptyList())
    val heroBannerItems: StateFlow<List<HeroBannerItem>> = _heroBannerItems.asStateFlow()
    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _networkState = MutableStateFlow(NetworkState.Loading)
    val networkState: StateFlow<NetworkState> = _networkState.asStateFlow()
    private var loadJob: Job? = null

    // V80: the TMDB home returns (Raj: "make the home screen with tmdb
    // like it used to have them"). One API instance, like pre-V78.
    private val api = com.lagradost.cloudstream3.api.TMDBApi.create()

    /**
     * V76: true when the provider plugins Raj actually uses are loaded
     * into APIHolder. On a COLD start this is false for the first
     * seconds — loadAllOnlinePlugins runs later in MainActivity (590 /
     * 1562, behind updateAllOnlinePluginsAndLoadThem's repo check) — and
     * V75's one-shot 1-1.5s retries inside the fetches regularly lost
     * that race, leaving the first open blank until a kill+reopen (the
     * plugins were already in memory then, so the fetch found them
     * instantly). Everything below polls this instead of guessing once.
     */
    private fun kinoProvidersReady(): Boolean = APIHolder.apis.any { api ->
        api.name.contains("hdhub4u", true) || api.name.contains("anipm", true)
    }

    /**
     * V76: block until the providers are ready (or the wait budget is
     * spent) — used by loadData BEFORE the provider fetches so a cold
     * start stops treating a still-loading plugin as "no provider".
     * Every second counts: HDHub4u's dex load + manifest read typically
     * lands within a few seconds of MainActivity's plugin pass.
     */
    private suspend fun awaitKinoProviders(maxWaitMs: Long = 15_000L) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (!kinoProvidersReady() && System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(1_000L)
        }
    }

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()
    private val backgroundRefreshLock = Any()
    private var backgroundRefreshJob: Job? = null

    /**
     * V81: the pull-to-refresh handler — re-fetches the full home on the
     * user's gesture and re-reads the network state after the fetch.
     */
    fun refreshNow() {
        if (_isRefreshing.value) return
        _isRefreshing.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                refreshDataInBackground("pull to refresh")
                _networkState.value = if (isNetworkAvailable()) NetworkState.Online else NetworkState.Offline
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    /** V81: clear the stale offline hint and refresh when connectivity returns. */
    fun onConnectivityRegained() {
        if (isNetworkAvailable() && _networkState.value != NetworkState.Online) {
            _networkState.value = NetworkState.Online
            viewModelScope.launch { refreshDataInBackground("connectivity regained") }
        }
    }

    init {
        loadJob = loadData("init")
    }

    fun retry() {
        if (loadJob?.isActive == true) {
            Log.d("KINO_HOME", "Ignoring retry while home is already loading")
            return
        }
        loadJob = loadData("retry")
    }

    private fun loadData(triggerReason: String) = viewModelScope.launch(Dispatchers.IO) {
        Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} loadData entry reason=$triggerReason")
        // V80: the snapshot restore runs FIRST, before the loading flag is
        // announced — the old order posted _isLoading=true, Compose painted
        // the "Curating your home" spinner frame, and THEN the disk
        // snapshot landed a frame or two later. Reading the snapshot before
        // flipping any state means the first frame the screen ever shows
        // IS the restored home; the spinner only ever appears when there
        // is genuinely nothing on disk or in memory.
        val restoredSnapshot = loadHomeSnapshot()
        Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} loadData set _isLoading=true reason=$triggerReason")
        _isLoading.value = true
        _error.value = null
        _networkState.value = NetworkState.Loading
        // V77: THE instant-open path. The last saved home (memory first,
        // disk second) is on screen the MOMENT the app opens — no
        // "Curating your home" wait, no provider wait, works with the
        // internet fully off. The rows below then refresh in the
        // background; the on-screen home only changes when a fresh
        // fetch lands (Raj: "it's not that all the rows or movies gonna
        // change at once").
        // V79: the disk snapshot is read on EVERY load — the old code only
        // read it when the in-memory cache was empty, so a warm process
        // whose memory cache had aged past 30 minutes took the full-fetch
        // path and showed "Curating your home" on reopen even though a
        // perfectly good snapshot sat on disk. Disk is cheap to read.
        // V80: it was already read above, before the loading flag went up.
        val diskSnapshot = restoredSnapshot ?: loadHomeSnapshot()
        if (cachedRows == null && diskSnapshot?.rows?.isNotEmpty() == true) {
            cachedRows = diskSnapshot.rows
            cachedHeroItems = diskSnapshot.hero
            cacheTimestamp = diskSnapshot.savedAt
        }
        val cachedRowsSnapshot = cachedRows
        val cachedHeroSnapshot = cachedHeroItems
        if (diskSnapshot != null && diskSnapshot.rows.isNotEmpty()) {
            // V78: a stored home is treated as the fresh cache: post it,
            // then refresh in the BACKGROUND. V77 posted the snapshot but
            // still fell through into the BLOCKING full fetch on every open
            // past the 30-minute cache window, which felt like relaunching.
            _homeRows.value = diskSnapshot.rows
            Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} heroItems source=disk snapshot size=${diskSnapshot.hero.size} firstId=${diskSnapshot.hero.firstOrNull()?.movie?.id}")
            _heroBannerItems.value = diskSnapshot.hero
            _networkState.value = if (isNetworkAvailable()) NetworkState.Online else NetworkState.Offline
            _isLoading.value = false
            launch { refreshDataInBackground("disk snapshot cache") }
            viewModelScope.launch(Dispatchers.IO) { runCatching { KinoTapResolver.prefetchAll(diskSnapshot.hero.map { it.movie }) } }
            return@launch
        }
        // V79: a memory cache of ANY age posts instantly too — a stale
        // home on screen beats the spinner; the refresh continues behind
        // it either way. (The disk snapshot above already posted, so this
        // arm now only fires when memory holds something disk did not.)
        if (cachedRowsSnapshot != null) {
            Log.d("KINO_HOME", "Using cached home data (${cachedRowsSnapshot.size} rows)")
            _homeRows.value = cachedRowsSnapshot
            Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} heroItems source=memory cache size=${cachedHeroSnapshot.orEmpty().size} firstId=${cachedHeroSnapshot.orEmpty().firstOrNull()?.movie?.id}")
            _heroBannerItems.value = cachedHeroSnapshot.orEmpty()
            _networkState.value = NetworkState.Online
            _isLoading.value = false
            launch { refreshDataInBackground("memory cache") }
            // V46: warm the tap resolver so hero posters open instantly
            viewModelScope.launch(Dispatchers.IO) { runCatching { KinoTapResolver.prefetchAll(cachedHeroSnapshot.orEmpty().map { it.movie }) } }
            return@launch
        }
        // V77: an OLDER snapshot (or no network at all) still just posted
        // above — the home is on screen either way. The only difference
        // is the full refresh below runs instead of the background one.
        try {
            // V74: THE home fix. The provider rows are fetched SEPARATELY
            // and posted the moment they land — BEFORE the provider sections
            // are awaited — so a dead provider can no longer hold the home
            // behind 45s of section calls before anything renders. The
            // screen shows rows as soon as _homeRows is non-empty (it
            // gates on "loading && rows.isEmpty()", so an early post
            // renders instantly even while the spinner flag is still up).
            // The full fetch then continues; when it finishes (provider
            // answered, or its bounds expired) the richer row set
            // replaces the early one. fetchProviderRows has its own 18s
            // backstop and can never hang the UI.
            // V76: the provider fetches START by waiting for the plugins
            // to be registered — on a cold start they are still loading
            // when the home composes, and the one-shot retry could not
            // bridge the gap. The wait is bounded (15s), and on a warm
            // start / second open it returns immediately (the plugins
            // are already in APIHolder, kinoProvidersReady() is true on
            // the first poll — zero added delay for Raj's reopen case).
            awaitKinoProviders()
            // V88: the FULL home fetch starts NOW, in parallel with the
            // early provider fetch below. It used to wait for that fetch,
            // so the HDHub4u rows always showed first and were then
            // replaced by the TMDB home. The same deferred is awaited
            // further down — nothing is fetched twice in this function.
            val fullDeferred = async { fetchHomeData() }
            val earlyRows = withTimeoutOrNull(20_000L) {
                runCatching { fetchProviderRows() }.getOrDefault(emptyList())
            }.orEmpty()
            // V75: the hero rides the SAME early post — the banner is the
            // home's face and Raj asked for it to show HDHub4u's Latest +
            // Trending content with the existing auto-scroll. It is one
            // bounded fetch (2 categories), posted with the rows so the
            // screen is complete the moment the providers answer.
            val earlyHero = withTimeoutOrNull(12_000L) {
                runCatching { fetchProviderHeroItems() }.getOrDefault(emptyList())
            }.orEmpty()
            // V88: the grace window. The full home fetch started in
            // parallel above; when it lands inside the window there is
            // nothing to post early — the screen goes straight from the
            // skeleton to the COMPLETE home (Raj: "sometimes it shows
            // HDHub4u home screen then again instantly switch to tmdb").
            val quickFull = withTimeoutOrNull(FULL_HOME_GRACE_MS) {
                runCatching { fullDeferred.await() }.getOrNull()
            }
            if (quickFull != null) {
                Log.d("KINO_HOME", "Full home landed inside the grace window - no early post")
            } else if (earlyRows.isNotEmpty()) {
                _homeRows.value = earlyRows
                cachedRows = earlyRows
                val earlyHeroItems = if (earlyHero.isNotEmpty()) prepareHeroBanner(earlyHero) else _heroBannerItems.value
                cachedHeroItems = earlyHeroItems
                cacheTimestamp = System.currentTimeMillis()
                // V88: the early provider-only home is NO LONGER saved as
                // the disk snapshot. It used to be, so the next app open
                // showed the HDHub4u rows first and swapped them for the
                // TMDB home the moment the background refresh landed. The
                // snapshot on disk is now always a COMPLETE home, written
                // after the full fetch below.
                _networkState.value = NetworkState.Online
                postHero(earlyHeroItems)
            } else if (!kinoProvidersReady()) {
                // V76: the plugins had NOT appeared within the 15s budget
                // (very slow cold start). The full fetch below keeps
                // running, but the provider fetch is re-run the moment a
                // provider registers — the home recovers IN PLACE this
                // session instead of staying blank until a reopen.
                viewModelScope.launch(Dispatchers.IO) {
                    // V76: start the watchdog from this launch; cacheTimestamp
                    // is 0L on a cold start and would expire immediately.
                    val watchStartedAt = System.currentTimeMillis()
                    while (!kinoProvidersReady()) {
                        kotlinx.coroutines.delay(1_000L)
                        // cap the watch at a minute — after that the
                        // user has bigger problems than the home
                        if (System.currentTimeMillis() > watchStartedAt + 60_000L) return@launch
                    }
                    runCatching {
                        val lateRows = fetchProviderRows()
                        val lateHero = fetchProviderHeroItems()
                        if (lateRows.isNotEmpty()) {
                            _homeRows.value = lateRows
                            _networkState.value = NetworkState.Online
                            if (lateHero.isNotEmpty()) {
                                postHero(prepareHeroBanner(lateHero))
                            }
                        }
                    }
                }
            }
            // V88: the parallel full fetch (started above) is awaited here —
            // instantly when it already landed inside the grace window.
            val (rows, heroItems) = quickFull
                ?: withTimeoutOrNull(90_000L) { fullDeferred.await() }
                ?: run {
                    fullDeferred.cancel()
                    throw IllegalStateException("Home is taking too long — your connection may be too slow")
                }
            if (rows.isEmpty()) throw IllegalStateException("No home content available")
            // V76: on Raj's network the provider sections are all dead, so the
            // full fetch's rows are the provider rows and its hero list is
            // EMPTY — the unconditional posts used to wipe a provider hero
            // that had already landed. Keep whatever the early post built
            // when the full pass returns nothing for that slot. (When provider
            // answers, its lists are non-empty and take over as before.)
            _homeRows.value = if (rows.isNotEmpty()) rows else _homeRows.value
            postHero(if (heroItems.isNotEmpty()) heroItems else _heroBannerItems.value)
            cachedRows = if (rows.isNotEmpty()) rows else cachedRows
            cachedHeroItems = if (heroItems.isNotEmpty()) heroItems else cachedHeroItems
            cacheTimestamp = System.currentTimeMillis()
            // V77: the full home (or the V76-kept early home when provider
            // delivered nothing) is saved to disk — the next app open
            // posts it instantly, offline included.
            // V79: the hero in the snapshot is guarded the SAME way the
            // background refresh guards it — an empty hero list is never
            // written (an empty-hero snapshot on disk was the reopen that
            // came up banner-less, and a disk snapshot the app trusted
            // less than it should have).
            val keptHeroTail = if (_heroBannerItems.value.isNotEmpty()) _heroBannerItems.value
            else cachedHeroItems.orEmpty()
            Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} heroItems source=loadData final tail size=${keptHeroTail.size} firstId=${keptHeroTail.firstOrNull()?.movie?.id}")
            _heroBannerItems.value = keptHeroTail
            if (keptHeroTail.isNotEmpty()) {
                persistHomeSnapshot(_homeRows.value!!, keptHeroTail)
            }
            Log.d("KINO_HOME", "Loaded home feed (${rows.size} rows)")
            _networkState.value = NetworkState.Online
            // V46: warm the tap resolver so hero posters open instantly
            viewModelScope.launch(Dispatchers.IO) { runCatching { KinoTapResolver.prefetchAll(heroItems.map { it.movie }) } }
        } catch (error: Exception) {
            _error.value = error.message ?: "Unable to load content"
            _networkState.value = if (isNetworkAvailable()) NetworkState.Slow else NetworkState.Offline
        } finally {
            _isLoading.value = false
        }
    }

    private suspend fun refreshDataInBackground(triggerReason: String) {
        Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} refreshDataInBackground entry reason=$triggerReason")
        val currentJob = coroutineContext[Job] ?: return
        val accepted = synchronized(backgroundRefreshLock) {
            if (backgroundRefreshJob?.isActive == true) {
                false
            } else {
                backgroundRefreshJob = currentJob
                true
            }
        }
        if (!accepted) {
            Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} refreshDataInBackground coalesced reason=$triggerReason active=${backgroundRefreshJob?.isActive}")
            return
        }
        try {
            // V72: same 90s backstop — a background job must never linger
            // forever either; on timeout it just stays silent.
            val (rows, heroItems) = withTimeoutOrNull(90_000L) { fetchHomeData() }
                ?: return
            if (rows.isNotEmpty()) {
                // V78 (Bug A): the background refresh used to post
                // heroItems UNCONDITIONALLY — with the provider-only fetch
                // returning no hero, the refresh wiped the on-screen
                // provider hero AND persisted the empty hero to disk. Now
                // the refresh keeps whatever hero is already working when
                // the fresh pass has none, and NEVER persists an empty hero.
                val keptHero = if (heroItems.isNotEmpty()) heroItems else _heroBannerItems.value
                cachedRows = rows
                cachedHeroItems = keptHero
                cacheTimestamp = System.currentTimeMillis()
                if (keptHero.isNotEmpty()) persistHomeSnapshot(rows, keptHero)
                _homeRows.value = rows
                postHero(keptHero)
                _networkState.value = NetworkState.Online
                Log.d("KINO_HOME", "Background home refresh complete")
                // V46: warm the tap resolver for the refreshed hero
                viewModelScope.launch(Dispatchers.IO) { runCatching { KinoTapResolver.prefetchAll(heroItems.map { it.movie }) } }
            }
        } catch (error: Exception) {
            Log.d("KINO_HOME", "Background home refresh failed: ${error.message}")
        } finally {
            synchronized(backgroundRefreshLock) {
                if (backgroundRefreshJob === currentJob) backgroundRefreshJob = null
            }
        }
    }

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /**
     * V75: the hero banner's PROVIDER source — HDHub4u's Trending +
     * Latest mainPage categories, deduped. provider never loads on Raj's
     * network, so prepareHeroBanner's backdrop filter dropped every
     * provider item and the home rendered with NO banner at all. These
     * items carry providerUrl/providerApiName so a hero tap opens
     * details instantly (handleMovieTap's instant path 1). The rows for
     * these two categories are fetched with nameIndex (one category each,
     * not all 19), so the fast path is cheap.
     */
    private suspend fun fetchProviderHeroItems(): List<MovieResult> {
        var apis = APIHolder.apis.filter { api ->
            api.hasMainPage && api.name.contains("hdhub4u", true)
        }
        if (apis.isEmpty()) {
            kotlinx.coroutines.delay(1_000)
            apis = APIHolder.apis.filter { api ->
                api.hasMainPage && api.name.contains("hdhub4u", true)
            }
        }
        if (apis.isEmpty()) return emptyList()
        val api = apis.first()
        return runCatching {
            val repo = APIRepository(api)
            // mainPage order (verified in the plugin dex): Trending, then
            // Latest, then 17 genre categories. Fetch ONLY those two, by
            // index, so the hero's network cost is 2 page loads.
            val wanted = listOf("Trending", "Latest")
            val indexes = api.mainPage
                .mapIndexedNotNull { index, page -> if (page.name in wanted) index else null }
                .take(2)
            indexes.map { index ->
                runCatching {
                    val resource = repo.getMainPage(1, index)
                    (resource as? Resource.Success)?.value
                }.getOrNull()
            }.filterNotNull()
                .flatMap { it }
                .filterNotNull()
                .flatMap { response -> response.items }
                .flatMap { category -> category.list }
                .map { response ->
                    MovieResult(
                        id = response.url.hashCode(),
                        title = response.name,
                        poster_path = response.posterUrl,
                        providerUrl = response.url,
                        providerApiName = response.apiName.ifBlank { api.name }
                    )
                }
                .distinctBy { it.providerUrl }
                .take(8)
        }.getOrDefault(emptyList())
    }

    /**
     * V73: provider rows straight from HDHub4u and AniPm — the two
     * providers Raj actually uses, whose network path WORKS on his phone
     * (search and playback already run through it). provider is stalled from
     * his ISP (the key itself is fine — verified HTTP 200 elsewhere), so
     * the home needs rows that ride the provider network path instead.
     *
     * getMainPage(1) asks page 1 of EVERY mainPage category the provider
     * declares; each response's items hold the category's HomePageList.
     * Keep the meaty categories (>= 5 titles) and cap every row at 20
     * posters. Calls go through APIRepository.getMainPage, which applies
     * the provider's own timeouts; an 18s withTimeoutOrNull backstop
     * guards the whole provider fetch so a dead provider can never stall
     * the home either. A 0s wait for plugins still loading lets first-
     * launch homes see provider rows too.
     */
    private suspend fun fetchProviderRows(): List<HomeRow> {
        var apis = APIHolder.apis.filter { api ->
            api.hasMainPage && (
                api.name.contains("hdhub4u", true) || api.name.contains("anipm", true) ||
                    api::class.java.simpleName.lowercase().contains("hdhub4u") ||
                    api::class.java.simpleName.lowercase().contains("anipm")
                )
        }
        if (apis.isEmpty()) {
            // plugins may still be loading in the first seconds after launch
            kotlinx.coroutines.delay(1_500)
            apis = APIHolder.apis.filter { api ->
                api.hasMainPage && (
                    api.name.contains("hdhub4u", true) || api.name.contains("anipm", true) ||
                        api::class.java.simpleName.lowercase().contains("hdhub4u") ||
                        api::class.java.simpleName.lowercase().contains("anipm")
                    )
            }
        }
        if (apis.isEmpty()) return emptyList()
        return withTimeoutOrNull(18_000L) {
            coroutineScope {
                apis.map { api ->
                    async(Dispatchers.IO) {
                        runCatching {
                            val repo = APIRepository(api)
                            val resource = repo.getMainPage(1)
                            (resource as? Resource.Success)?.value.orEmpty()
                        }.getOrDefault(emptyList())
                            .filterNotNull()
                            .flatMap { response -> response.items }
                            .mapNotNull { category ->
                                if (category.list.size < 5) return@mapNotNull null
                                val items = category.list.take(20).map { response ->
                                    MovieResult(
                                        id = response.url.hashCode(),
                                        title = response.name,
                                        poster_path = response.posterUrl,
                                        providerUrl = response.url,
                                        providerApiName = response.apiName.ifBlank { api.name }
                                    )
                                }
                                HomeRow(
                                    // V78: the category name alone for EVERY
                                    // provider — AniPm's prefix is gone too.
                                    // The sort above keeps providers ordered.
                                    title = category.name,
                                    items = items,
                                    sectionType = HomeSectionType.PROVIDER_ROW
                                )
                            }
                    }
                }.flatMap { it.await() }
                    // V78: deterministic provider order — HDHub4u leads
                    // (Trending first, Latest second), AniPm rows follow.
                    .sortedBy { row ->
                        when {
                            row.title.equals("Trending", true) -> 0
                            row.title.equals("Latest", true) -> 1
                            else -> 2
                        }
                    }
            }
        } ?: emptyList()
    }

    /** TMDB returns relative image paths ("/abc.jpg") — the UI needs full urls. */
    private fun MovieResult.withFullImages() = copy(
        poster_path = poster_path?.let { TMDBApi.IMAGE_ORIGINAL_ROOT + it },
        backdrop_path = backdrop_path?.let { TMDBApi.IMAGE_ORIGINAL_ROOT + it }
    )

    private fun List<MovieResult>.visualsOnly() =
        filter { it.media_type == null || it.media_type == "movie" || it.media_type == "tv" }
            .map { it.withFullImages() }

    private suspend fun trendingAllDay(): List<MovieResult> =
        api.getTrendingAllDay(TMDBApi.API_KEY).results.visualsOnly()

    private suspend fun trendingAllWeek(): List<MovieResult> =
        api.getTrendingAllWeek(TMDBApi.API_KEY).results.visualsOnly()

    private suspend fun discoverMovies(
        genres: String? = null,
        language: String? = null,
        sortBy: String = "popularity.desc",
        voteCountGte: Int? = null,
        voteAverageGte: Double? = null,
        releaseDateLte: String? = null
    ): List<MovieResult> = api.discoverMovie(
        TMDBApi.API_KEY,
        withGenres = genres,
        withOriginalLanguage = language,
        sortBy = sortBy,
        voteCountGte = voteCountGte,
        voteAverageGte = voteAverageGte,
        primaryReleaseDateLte = releaseDateLte
    ).results.visualsOnly()

    private suspend fun discoverShows(
        genres: String? = null,
        language: String? = null,
        sortBy: String = "popularity.desc",
        voteCountGte: Int? = null,
        voteAverageGte: Double? = null,
        airDateLte: String? = null
    ): List<MovieResult> = api.discoverTv(
        TMDBApi.API_KEY,
        withGenres = genres,
        withOriginalLanguage = language,
        sortBy = sortBy,
        voteCountGte = voteCountGte,
        voteAverageGte = voteAverageGte,
        firstAirDateLte = airDateLte
    ).results.visualsOnly()

    /** Round-robin merge so multi-language/multi-type rows stay varied. */
    private fun <T> interleave(vararg lists: List<T>): List<T> {
        val merged = ArrayList<T>()
        val longest = lists.maxOfOrNull { it.size } ?: 0
        for (index in 0 until longest) {
            lists.forEach { list -> list.getOrNull(index)?.let { merged.add(it) } }
        }
        return merged
    }

    // ------------------------------------------------------------------
    // Section recipes
    // ------------------------------------------------------------------

    private suspend fun fetchHomeData(): Pair<List<HomeRow>, List<HeroBannerItem>> = coroutineScope {
        // every section is independent — one failure must not break the feed
        // V73: the provider rows ride their own network path (HDHub4u /
        // AniPm — reachable from Raj's network); they render even when
        // every TMDB section below is stalled.
        val providerRowsDeferred = async { runCatching { fetchProviderRows() }.getOrDefault(emptyList()) }
        // V48: the hero alternates a global trending title with an Indian
        // one (Hindi, Tamil, Telugu).
        val heroDeferred = async { runCatching { trendingAllDay() }.getOrDefault(emptyList()) }
        val heroIndianDeferred = async {
            runCatching {
                interleave(
                    discoverMovies(language = "hi"),
                    discoverMovies(language = "ta"),
                    discoverMovies(language = "te")
                )
            }.getOrDefault(emptyList())
        }
        val trendingDeferred = async { runCatching { trendingAllWeek() }.getOrDefault(emptyList()) }
        val dayDeferred = async { runCatching { trendingAllDay() }.getOrDefault(emptyList()) }
        val latestMoviesDeferred = async {
            runCatching {
                discoverMovies(sortBy = "primary_release_date.desc", voteCountGte = 100, releaseDateLte = today())
            }.getOrDefault(emptyList())
        }
        val latestShowsDeferred = async {
            runCatching {
                discoverShows(sortBy = "first_air_date.desc", voteCountGte = 100, airDateLte = today())
            }.getOrDefault(emptyList())
        }
        val latestIndianDeferred = async {
            runCatching {
                discoverMovies(language = "hi", sortBy = "primary_release_date.desc", voteCountGte = 100, releaseDateLte = today())
            }.getOrDefault(emptyList())
        }
        val animeDeferred = async { runCatching { discoverShows(genres = "16", language = "ja") }.getOrDefault(emptyList()) }
        val bingeDeferred = async { runCatching { discoverShows(sortBy = "vote_average.desc", voteCountGte = 1000) }.getOrDefault(emptyList()) }
        val gemsDeferred = async {
            runCatching { discoverMovies(sortBy = "popularity.asc", voteCountGte = 300, voteAverageGte = 7.0) }.getOrDefault(emptyList())
        }
        val mindDeferred = async { runCatching { discoverMovies(genres = "878,9648", voteCountGte = 100) }.getOrDefault(emptyList()) }
        val kdramaDeferred = async { runCatching { discoverShows(genres = "18", language = "ko") }.getOrDefault(emptyList()) }
        val indianDeferred = async { runCatching { discoverMovies(language = "hi") }.getOrDefault(emptyList()) }
        val tamilDeferred = async { runCatching { discoverMovies(language = "ta") }.getOrDefault(emptyList()) }
        val teluguDeferred = async { runCatching { discoverMovies(language = "te") }.getOrDefault(emptyList()) }
        val malayalamDeferred = async { runCatching { discoverMovies(language = "ml") }.getOrDefault(emptyList()) }
        val bengaliDeferred = async { runCatching { discoverMovies(language = "bn") }.getOrDefault(emptyList()) }
        val crimeDeferred = async { runCatching { discoverMovies(genres = "80,9648", voteCountGte = 100) }.getOrDefault(emptyList()) }
        val actionDeferred = async { runCatching { discoverMovies(genres = "28") }.getOrDefault(emptyList()) }

        // await everything before building rows (buildList is not a suspend lambda)
        val heroItems = interleave(heroDeferred.await(), heroIndianDeferred.await()).distinctBy { it.id }
        val trending = trendingDeferred.await()
        val todayTop = dayDeferred.await()
        val latestMovies = latestMoviesDeferred.await()
        val latestShows = latestShowsDeferred.await()
        val latestIndian = latestIndianDeferred.await()
        val anime = animeDeferred.await()
        val binge = bingeDeferred.await()
        val gems = gemsDeferred.await()
        val mind = mindDeferred.await()
        val kdrama = kdramaDeferred.await()
        val indian = indianDeferred.await()
        val tamil = tamilDeferred.await()
        val telugu = teluguDeferred.await()
        val malayalam = malayalamDeferred.await()
        val bengali = bengaliDeferred.await()
        val crime = crimeDeferred.await()
        val action = actionDeferred.await()

        val rows = buildList {
            fun row(title: String, type: HomeSectionType, items: List<MovieResult>, personalized: Boolean = false) {
                if (items.isNotEmpty()) add(HomeRow(title, items, type, personalized))
            }
            row("Trending Now", HomeSectionType.TRENDING_NOW, interleave(trending, indian).distinctBy { it.id })
            row("Indian Cinema", HomeSectionType.INDIAN, indian)
            row("South Indian Hits", HomeSectionType.SOUTH_INDIAN, interleave(tamil, telugu, malayalam))
            row("Latest Releases", HomeSectionType.LATEST_RELEASES, interleave(interleave(latestMovies, latestShows), latestIndian).distinctBy { it.id })
            row("Top 10 Today", HomeSectionType.TOP10_TODAY, todayTop.take(10))
            row(
                "Kino Recommends", HomeSectionType.KINO_RECOMMENDS,
                trending.drop(1).ifEmpty { trending },
            )
            row("Anime Spotlight", HomeSectionType.ANIME_SPOTLIGHT, anime)
            row("Binge-Worthy Series", HomeSectionType.BINGE_SERIES, binge)
            row("Hidden Gems", HomeSectionType.HIDDEN_GEMS, gems)
            row("Mind-Bending Stories", HomeSectionType.MINDBENDING, mind)
            row("K-Drama Favorites", HomeSectionType.K_DRAMA, kdrama)
            row("Bengali Spotlight", HomeSectionType.BENGALI, bengali)
            row("Crime & Mystery", HomeSectionType.CRIME_MYSTERY, crime)
            row("Action & Adrenaline", HomeSectionType.ACTION, action)
            // V73 + V80: the provider rows go LAST — TMDB's curated sections
            // are the face of the home when TMDB answers; the provider rows
            // are the floor that keeps the home real when it does not.
            providerRowsDeferred.await().let { if (it.isNotEmpty()) addAll(it) }
        }
        rows to prepareHeroBanner(heroItems)
    }

    // V51: TMDB's stable public genre-id -> name map (movies + TV). The
    // hero text block shows the FIRST genre the payload carries.
    private val tmdbGenres = mapOf(
        28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy",
        80 to "Crime", 99 to "Documentary", 18 to "Drama", 10751 to "Family",
        14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music",
        9648 to "Mystery", 10749 to "Romance", 878 to "Sci-Fi", 10752 to "War",
        37 to "Western", 10759 to "Action & Adventure", 10762 to "Kids",
        10763 to "News", 10764 to "Reality", 10765 to "Sci-Fi & Fantasy",
        10766 to "Soap", 10767 to "Talk", 10768 to "War & Politics"
    )

    /** V88: posts the hero and asks TMDB for the runtimes it does not carry yet. */
    private fun postHero(items: List<HeroBannerItem>) {
        Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} heroItems source=postHero size=${items.size} firstId=${items.firstOrNull()?.movie?.id}")
        _heroBannerItems.value = items
        fillHeroRuntimes(items)
    }

    /**
     * V88: the hero deck's DURATION pill (Raj's reference shows
     * "1h 58min" under the title). TMDB's list endpoints — trending,
     * discover — carry no runtime; only /{type}/{id} does. One bounded
     * details call per TMDB hero movie (all six in parallel, 6s each)
     * fills the runtime in — a movie's runtime, or a series' episode
     * length. The hero already on screen is patched in place, only while
     * the same movies are still the ones posted, and the snapshot is
     * refreshed so the next open has the durations instantly.
     */
    private fun fillHeroRuntimes(posted: List<HeroBannerItem>) {
        val pending = posted.filter { it.runtime == null && it.movie.providerUrl == null }
        if (pending.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val measured = coroutineScope {
                pending.map { item ->
                    async {
                        runCatching {
                            val type = item.movie.media_type ?: if (item.movie.title != null) "movie" else "tv"
                            val details = withTimeoutOrNull(6_000L) {
                                api.getDetailsEnrichment(type, item.movie.id, TMDBApi.API_KEY)
                            }
                            (details?.runtime?.takeIf { it > 0 }
                                ?: details?.episode_run_time?.firstOrNull { it > 0 })
                                ?.let { minutes -> item.movie.id to minutes }
                        }.getOrNull()
                    }
                }.mapNotNull { it.await() }
            }.toMap()
            if (measured.isEmpty()) return@launch
            // only the hero that is still on screen gets patched
            val visible = _heroBannerItems.value
            if (visible.size != posted.size || visible.map { it.movie.id } != posted.map { it.movie.id }) {
                return@launch
            }
            val filled = visible.map { item ->
                measured[item.movie.id]?.let { minutes -> item.copy(runtime = minutes) } ?: item
            }
            cachedHeroItems = filled
            Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} heroItems source=runtime patch size=${filled.size} firstId=${filled.firstOrNull()?.movie?.id}")
            _heroBannerItems.value = filled
            _homeRows.value.takeIf { it.isNotEmpty() }?.let { rows ->
                persistHomeSnapshot(rows, filled)
            }
        }
    }

    // V80: the TMDB hero is back (V77 form) — year/rating/genre filled for
    // the chips, provider items still pass through (their poster is the
    // art), and the never-blank guarantees V75/V79 added stay.
    private fun prepareHeroBanner(content: List<MovieResult>): List<HeroBannerItem> {
        val thisYear = today().take(4).toIntOrNull()
        val fresh = if (thisYear == null) null else content.filter {
            val year = (it.release_date ?: it.first_air_date)?.take(4)?.toIntOrNull()
            year == null || year >= thisYear - 1
        }
        val picked = if (fresh != null && fresh.size >= 3) fresh else content
        // V75: provider items have no backdrop_path — the old filter
        // dropped EVERY one of them, so with TMDB dead the home rendered
        // with NO hero banner at all. Provider items pass straight through
        // (their poster is the art, full-bleed Fit in the banner); TMDB
        // items keep the backdrop requirement.
        val heroPool = picked.filter { movie ->
            movie.providerUrl != null || !movie.backdrop_path.isNullOrBlank()
        }
        return heroPool.take(6).map { movie ->
            // V87: the hero poster stays at the SAME w500 the section
            // posters use — the V50 "/original/" swap made the hero load
            // ~2MB bitmaps whose decode landed mid-scroll and STUTTERED the
            // whole home (Raj: "when I scroll through the home screen the
            // scroll isn't smooth"). w500 is ~10x lighter and stays crisp at
            // the card's 78% width.
            HeroBannerItem(
                movie = movie,
                backdropUrl = movie.backdrop_path,
                title = movie.displayTitle(),
                year = (movie.release_date ?: movie.first_air_date)?.take(4),
                rating = movie.vote_average?.let { String.format(Locale.US, "%.1f", it) },
                genre = movie.genre_ids?.firstNotNullOfOrNull { tmdbGenres[it] }
            )
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val context = CloudStreamApp.context ?: return false
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return manager.activeNetwork?.let { manager.getNetworkCapabilities(it) != null } == true
    }

    /**
     * V77: the home snapshot saved to disk after every successful load —
     * the next app open posts it IMMEDIATELY (no "Curating your home"
     * wait) and it works with the internet fully off. MovieBox-style:
     * the last shown home is what opens the app, and the rows only swap
     * when a fresh fetch lands in the background.
     */
    data class HomeSnapshot(
        val rows: List<HomeRow>,
        val hero: List<HeroBannerItem>,
        val savedAt: Long
    )

    private companion object {
        const val CACHE_DURATION = 30 * 60 * 1000L
        // V88: how long the full home fetch gets to land BEFORE the early
        // provider-only home is posted (see loadData).
        const val FULL_HOME_GRACE_MS = 2_000L
        const val HOME_SNAPSHOT_KEY = "kino_home_snapshot"
        @Volatile
        var cachedRows: List<HomeRow>? = null
        @Volatile
        var cachedHeroItems: List<HeroBannerItem>? = null
        @Volatile
        var cacheTimestamp: Long = 0L
    }

    /**
     * V77: write the home snapshot to the app's preferences storage (the
     * same Context.getKey/setKey path the download library uses). Called
     * after every successful full load — the home on disk is at most one
     * session old.
     */
    private fun persistHomeSnapshot(rows: List<HomeRow>, hero: List<HeroBannerItem>) {
        try {
            val context = CloudStreamApp.context ?: return
            context.setKey(
                HOME_SNAPSHOT_KEY, HomeSnapshot(rows, hero, System.currentTimeMillis())
            )
        } catch (persistError: Exception) {
            Log.d("KINO_HOME", "snapshot persist failed: ${persistError.message}")
        }
    }

    /** V77: the last saved home, or null when none was ever saved. */
    private fun loadHomeSnapshot(): HomeSnapshot? = try {
        val context = CloudStreamApp.context ?: return null
        context.getKey<HomeSnapshot>(HOME_SNAPSHOT_KEY)
    } catch (loadError: Exception) {
        Log.d("KINO_HOME", "snapshot load failed: ${loadError.message}")
        null
    }
}
