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

/** V64.1: the row a title opens from when several providers have it:
 *  the CNC studios first, then Kdesa, then Eclipsia, then everything
 *  else. The relevance score still decides first — this only breaks
 *  ties. (V64's playback merge adds the other providers' links at play
 *  time anyway, so the row choice loses nothing.) */
fun getProviderPriority(apiName: String): Int {
    val name = apiName.lowercase()
    return when {
        com.lagradost.cloudstream3.ui.result.isCncProviderName(name) -> 0
        name.contains("kdesa") || name.contains("7movies") -> 1
        name.contains("eclipsia") -> 2
        else -> 3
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
            query.collect { value ->
                if (value.trim().length >= 2) searchProviders(value.trim()) else _results.value = emptyList()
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
        _isLoading.value = true
        _results.value = emptyList()
        // V64.1: search EVERY enabled provider — the CNC studios,
        // Kdesa, Eclipsia, anything installed and enabled — not just
        // the CNC ones. A movie the CNC mirrors lack still appears if
        // any other provider has it.
        var allProviders = APIHolder.apis.toList()
        // Plugin loading is async at startup; wait briefly for
        // providers to appear before searching.
        repeat(20) {
            if (allProviders.isNotEmpty()) return@repeat
            kotlinx.coroutines.delay(500)
            allProviders = APIHolder.apis.toList()
        }
        val providers = allProviders
        Log.d("SEARCH_DEBUG", "Search providers: ${providers.map { it.name }}")
        val masterList = mutableListOf<KinoSearchResult>()
        // V63: the CNC plugin types EVERY search result "Anime" — the
        // real types are recovered from ONE TMDB multi-search running
        // BESIDE the provider calls (movie -> Movie, tv + Animation
        // genre + Japanese original language -> Anime, other tv ->
        // TvSeries). Rows re-emit with the fixed types as soon as the
        // call lands; unmatched rows keep the provider's type.
        val tmdbTypes = java.util.concurrent.ConcurrentHashMap<String, TvType>()
        fun rowsWithTypes(snapshot: List<KinoSearchResult>) = snapshot.map { row ->
            tmdbTypes[searchTitleKey(row.name)]?.let { type -> row.copy(type = type) } ?: row
        }
        // V64.1: one row per title — when several providers return the
        // same movie, keep the row of the highest-priority provider
        // (CNC -> Kdesa -> Eclipsia -> others). The playback merge
        // brings the other providers' links in at play time, so
        // collapsing the duplicates loses nothing.
        fun dedupe(rows: List<KinoSearchResult>): List<KinoSearchResult> =
            rows.groupBy { searchTitleKey(it.name) to it.type }
                .map { (_, group) -> group.minByOrNull { getProviderPriority(it.apiName) }!! }
        fun emit(snapshot: List<KinoSearchResult>) {
            _results.value = sortKinoSearchResults(dedupe(rowsWithTypes(snapshot)), searchQuery)
        }
        try {
            coroutineScope {
                launch(Dispatchers.IO) {
                    runCatching {
                        TMDBApi.create().searchMulti(apiKey = TMDBApi.API_KEY, query = searchQuery)
                    }.onSuccess { search ->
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
                        emit(snapshot)
                    }
                }
                providers.map { api ->
                    launch(Dispatchers.IO) {
                        val providerResults = searchFromProvider(api, searchQuery)
                        if (providerResults.isNotEmpty()) mutex.withLock {
                            masterList.addAll(providerResults)
                            emit(masterList)
                        }
                    }
                }.forEach { it.join() }
            }
        } finally {
            val snapshot = mutex.withLock { masterList.toList() }
            emit(snapshot)
            _isLoading.value = false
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
