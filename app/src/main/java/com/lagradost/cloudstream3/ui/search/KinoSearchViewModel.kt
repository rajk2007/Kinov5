package com.lagradost.cloudstream3.ui.search

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.api.TMDBApi
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

 data class KinoSearchResult(
    val name: String,
    val url: String,
    val apiName: String,
    val posterUrl: String?,
    val type: TvType?,
    val year: String?,
    val quality: String?
)

/** Scores titles without changing the provider's returned data. */
/**
 * V61: the CNC Verse plugin registers FOUR providers (the Netflix /
 * Prime Video / Hotstar / Disney mirrors — verified from the plugin's
 * dex). None of them is NAMED "CNC Verse", so a name lookup always came
 * up empty — that is why the search spun forever with no result. Match
 * the plugin instead: its class package (com.horis.cncverse.*) or its
 * mainUrl (cncverse.pages.dev).
 */
fun isCncVerseApi(api: com.lagradost.cloudstream3.MainAPI): Boolean =
    api::class.java.name.contains("cncverse", ignoreCase = true) ||
        api.mainUrl.contains("cncverse", ignoreCase = true) ||
        api.name.contains("CNC Verse", ignoreCase = true)

/** V63: normalized title key for matching a provider row to a TMDB result. */
fun searchTitleKey(title: String): String =
    title.lowercase()
        .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

fun getSearchRelevanceScore(title: String, query: String): Int {
    // V60: normalize BOTH sides (lowercase, punctuation to spaces,
    // collapsed whitespace) before comparing — "Ramayana: Rise of a
    // Legend" must score 100 for the query "ramayana rise of a legend".
    // Without the normalization the colon made the EXACT match score 0
    // while junky partial matches scored 70, and the movie the user
    // searched for was buried under unrelated results. The exact match
    // MUST be the top result, related results after it.
    fun normalize(s: String): String =
        s.lowercase()
            .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    val titleLower = normalize(title)
    val queryLower = normalize(query)
    if (queryLower.isEmpty()) return 0
    return when {
        titleLower == queryLower -> 100
        titleLower.startsWith(queryLower) -> 90
        titleLower.contains(" $queryLower") || titleLower.contains("$queryLower ") -> 80
        titleLower.contains(queryLower) -> 70
        else -> 0
    }
}

fun getProviderPriority(apiName: String): Int {
    val name = apiName.lowercase()
    return when {
        name.contains("vegamovies") || name.contains("vega movies") || name.contains("vegamovie") -> 1
        else -> 2
    }
}

fun sortKinoSearchResults(results: List<KinoSearchResult>, query: String): List<KinoSearchResult> =
    results.sortedWith(
        compareByDescending<KinoSearchResult> { getSearchRelevanceScore(it.name, query) }
            .thenBy { getProviderPriority(it.apiName) }
            .thenBy { it.name.lowercase() }
    )

class KinoSearchViewModel : ViewModel() {
    private val _results = MutableStateFlow<List<KinoSearchResult>>(emptyList())
    val results: StateFlow<List<KinoSearchResult>> = _results
    private val _trending = MutableStateFlow<List<KinoSearchResult>>(emptyList())
    val trending: StateFlow<List<KinoSearchResult>> = _trending
    private val _recentSearches = MutableStateFlow<List<String>>(emptyList())
    val recentSearches: StateFlow<List<String>> = _recentSearches
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading
    var query = MutableStateFlow("")

    private val mutex = Mutex()
    private val preferences by lazy { CloudStreamApp.context?.getSharedPreferences("kino_search", Context.MODE_PRIVATE) }

    init {
        _recentSearches.value = loadRecentSearches()
        viewModelScope.launch(Dispatchers.IO) { loadTrending() }
        viewModelScope.launch {
            // V72: collectLatest + 400ms debounce — every keystroke used
            // to fire a full multi-provider fan-out, so typing one word
            // flooded the network with five overlapping fan-outs (on a
            // slow link that IS "search takes too much time").
            // collectLatest cancels the previous block (and its running
            // fan-out) when a new keystroke lands; only the settled
            // query actually searches.
            query.collectLatest { value ->
                val trimmed = value.trim()
                if (trimmed.length < 2) {
                    _results.value = emptyList()
                    return@collectLatest
                }
                kotlinx.coroutines.delay(400)
                searchProviders(trimmed)
            }
        }
    }

    fun submitQuery() {
        val value = query.value.trim()
        if (value.length < 2) return
        _recentSearches.value = (listOf(value) + _recentSearches.value.filterNot { it.equals(value, true) }).take(10)
        preferences?.edit()?.putStringSet("recent_searches", _recentSearches.value.toSet())?.apply()
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        preferences?.edit()?.remove("recent_searches")?.apply()
    }

    private fun loadRecentSearches(): List<String> = preferences?.getStringSet("recent_searches", emptySet())?.toList()?.sorted() ?: emptyList()

    private suspend fun loadTrending() {
        runCatching {
            TMDBApi.create().getPopular(TMDBApi.API_KEY).results.take(10).map { movie ->
                KinoSearchResult(movie.displayTitle(), movie.providerUrl ?: "", movie.providerApiName ?: "TMDB",
                    movie.poster_path?.let { "https://image.tmdb.org/t/p/w500$it" },
                    if (movie.media_type.equals("tv", true)) TvType.TvSeries else TvType.Movie,
                    movie.release_date?.take(4) ?: movie.first_air_date?.take(4), null)
            }
        }.onSuccess { _trending.value = it }
    }

    private suspend fun searchProviders(searchQuery: String) {
        // V74: results are NO LONGER blanked at fan-out start. The old
        // clear made every keystroke flash the list away and replace it
        // with a spinner — Raj's race: "result shows instantly, then
        // goes loading/searching again, I tap the result in that exact
        // moment or it takes too much time to come". The list keeps the
        // previous results, still tappable, until the new query's rows
        // land; the re-sorts as rows arrive and in the finally.
        _isLoading.value = true
        // V68: search EVERY installed-and-enabled provider in parallel
        // (each call already has its own 8s timeout). The old code waited
        // up to 30s for a CNC Verse provider to appear — with CNC gone
        // that wait could never end and the spinner spun forever. If
        // plugins are still loading (first seconds after launch), a
        // short bounded wait lets them join this same search.
        var providers = APIHolder.apis.toList()
        if (providers.isEmpty()) {
            repeat(10) {
                if (providers.isNotEmpty()) return@repeat
                kotlinx.coroutines.delay(500)
                providers = APIHolder.apis.toList()
            }
        }
        Log.d("SEARCH_DEBUG", "Search providers: ${providers.map { it.name }}")
        val masterList = mutableListOf<KinoSearchResult>()
        // V63: the plugin types EVERY search result "Anime" (all four
        // providers build them with newAnimeSearchResponse — verified from
        // the plugin's dex — and the search URLs carry no type). Recover the
        // real types from ONE TMDB multi-search that runs BESIDE the
        // provider calls: movie -> Movie, tv + Animation genre + Japanese
        // original language -> Anime, other tv -> TvSeries. Rows re-emit
        // with the fixed types as soon as the call lands; unmatched rows
        // keep the provider's type. No extra latency, no per-row lookups.
        val tmdbTypes = java.util.concurrent.ConcurrentHashMap<String, TvType>()
        fun rowsWithTypes(snapshot: List<KinoSearchResult>) = snapshot.map { row ->
            tmdbTypes[searchTitleKey(row.name)]?.let { type -> row.copy(type = type) } ?: row
        }
        try {
            // V72: 20s backstop around the whole fan-out. Each provider
            // call is bounded (8s, unchanged) and the typing call is now
            // bounded (12s below), but a coroutine that swallows its
            // cancellation would leave join() waiting forever and the
            // spinner spinning forever — the backstop GUARANTEES the
            // finally block runs no matter what. Straggler providers may
            // still emit their rows late; those emissions are welcome
            // whenever they land.
            withTimeoutOrNull(20_000L) {
                coroutineScope {
                    launch(Dispatchers.IO) {
                        // V72: bounded typing call — a stalled TMDB no
                        // longer pins the whole search; rows just keep the
                        // provider's type until (if ever) it lands.
                        val search = withTimeoutOrNull(12_000L) {
                            runCatching { TMDBApi.create().searchMulti(apiKey = TMDBApi.API_KEY, query = searchQuery) }.getOrNull()
                        }
                        if (search != null) {
                            search.results.forEach { movie ->
                                val type = when {
                                    movie.media_type.equals("movie", true) -> TvType.Movie
                                    movie.media_type.equals("tv", true) &&
                                        movie.genre_ids?.contains(16) == true &&
                                        movie.original_language.equals("ja", true) -> TvType.Anime
                                    movie.media_type.equals("tv", true) -> TvType.TvSeries
                                    else -> null
                                }
                                if (type != null) tmdbTypes[searchTitleKey(movie.displayTitle())] = type
                            }
                            val snapshot = mutex.withLock { masterList.toList() }
                            _results.value = sortKinoSearchResults(rowsWithTypes(snapshot), searchQuery)
                        }
                    }
                    providers.map { api ->
                        launch(Dispatchers.IO) {
                            val providerResults = searchFromProvider(api, searchQuery)
                            if (providerResults.isNotEmpty()) mutex.withLock {
                                masterList.addAll(providerResults)
                                _results.value = sortKinoSearchResults(rowsWithTypes(masterList), searchQuery)
                            }
                        }
                    }.forEach { it.join() }
                }
            }
        } finally {
            // V72: clear the spinner FIRST — if this finally runs during
            // cancellation, the mutex below can throw before reaching the
            // old clear line and leave isLoading stuck true.
            _isLoading.value = false
            val snapshot = mutex.withLock { masterList.toList() }
            _results.value = sortKinoSearchResults(rowsWithTypes(snapshot), searchQuery)
        }
    }

    private suspend fun searchFromProvider(api: com.lagradost.cloudstream3.MainAPI, searchQuery: String): List<KinoSearchResult> {
        return try {
            Log.d("SEARCH_DEBUG", "Searching ${api.name} for: $searchQuery")
            val repository = APIRepository(api)
            val resource = withTimeoutOrNull(8_000L) { repository.search(searchQuery, 1) }
            var results = (resource as? Resource.Success)?.value?.items.orEmpty()
            Log.d("SEARCH_DEBUG", "${api.name} returned ${results.size} results")
            results.map { response ->
                KinoSearchResult(response.name, response.url, response.apiName.ifBlank { api.name }, response.posterUrl,
                    response.type, null, response.quality?.name)
            }
        } catch (error: Exception) {
            Log.e("SEARCH_DEBUG", "${api.name} search error: ${error.message}", error)
            emptyList()
        }
    }
}
