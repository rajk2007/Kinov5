package com.lagradost.cloudstream3.ui.player

import android.util.Log
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.isMovieType
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.result.kinoLinkLanguageTier
import com.lagradost.cloudstream3.ui.result.kinoMergeOtherProviders
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * V64: plays a title from MORE than one provider. When the user opens a
 * movie/episode, this searches every other ENABLED provider for the same
 * title (the other CNC studios, KDesa, Eclipsia — anything installed and
 * enabled) and runs their loadLinks in parallel, streaming their links
 * into the player as extra source rows. A title the main provider lacks
 * in Hindi/1080p may have it elsewhere; the source list in the track
 * sheet now shows all of them. Disabled providers never appear: the
 * Extensions screen unloads them, so they are not in APIHolder.apis.
 */
object CompanionLinkLoader {
    private const val TAG = "CompanionLinks"

    /** One provider's search must answer within this. */
    private const val SEARCH_TIMEOUT_MS = 8_000L

    /** One provider's loadLinks (including a TV episode resolve) must finish within this. */
    private const val LOAD_TIMEOUT_MS = 9_000L

    /** At most this many links per companion provider (Eclipsia emits dozens). */
    private const val MAX_LINKS_PER_PROVIDER = 8

    /** Title matches below this score are ignored (100 exact, 90 prefix, 80/70 contains). */
    private const val MIN_TITLE_SCORE = 70

    /** Resolve answers are cached this long so replaying an episode does not re-search every provider. */
    private const val MATCH_CACHE_MS = 10 * 60_000L
    private data class CachedMatch(val at: Long, val data: String)
    private val matchCache = ConcurrentHashMap<String, CachedMatch>()

    suspend fun load(
        mainApiName: String,
        page: LoadResponse,
        episode: ResultEpisode,
        onReport: (String) -> Unit,
        deliver: (ExtractorLink) -> Unit,
    ) {
        if (!kinoMergeOtherProviders()) return
        val title = page.name.takeIf { it.isNotBlank() } ?: return
        val providers = APIHolder.apis.filter { it.name != mainApiName }
        if (providers.isEmpty()) return
        Log.d(TAG, "Searching ${providers.size} companion providers for \"$title\"")
        coroutineScope {
            providers.forEach { api ->
                launch(Dispatchers.IO) {
                    try {
                        loadFromProvider(api.name, title, page, episode, onReport, deliver)
                    } catch (e: Exception) {
                        onReport("${api.name}: failed — ${e.message}")
                    }
                }
            }
        }
    }

    private suspend fun loadFromProvider(
        apiName: String,
        title: String,
        page: LoadResponse,
        episode: ResultEpisode,
        onReport: (String) -> Unit,
        deliver: (ExtractorLink) -> Unit,
    ) {
        val api = APIHolder.getApiFromNameNull(apiName) ?: return
        val repository = APIRepository(api)
        val wantMovie = page.type.isMovieType()

        // 1. Search the provider for the same title.
        val results: List<SearchResponse> = withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
            (repository.search(title, 1) as? Resource.Success)?.value?.items
        } ?: run {
            onReport("$apiName: search empty/timeout")
            return
        }

        // 2. Pick the best same-type match: title relevance first, then
        // year agreement when the provider's concrete search result has
        // one. Years that disagree by more than 1 are different titles.
        val match = results
            .filter { response ->
                val typeOk = if (wantMovie) {
                    response.type?.isMovieType() == true
                } else {
                    response.type?.isMovieType() == false && response.type != com.lagradost.cloudstream3.TvType.NSFW
                }
                typeOk && com.lagradost.cloudstream3.ui.search.getSearchRelevanceScore(response.name, title) >= MIN_TITLE_SCORE
            }
            .filter { response ->
                val responseYear = searchYear(response)
                val pageYear = page.year
                responseYear == null || pageYear == null || kotlin.math.abs(responseYear - pageYear) <= 1
            }
            .maxByOrNull { response ->
                val responseYear = searchYear(response)
                com.lagradost.cloudstream3.ui.search.getSearchRelevanceScore(response.name, title) +
                    (if (responseYear != null && responseYear == page.year) 5 else 0)
            }
        if (match == null) {
            onReport("$apiName: no matching title")
            return
        }

        // 3. Resolve the watch URL (movies: the match url; TV: load the
        // show and find the same season/episode).
        val cacheKey = "$apiName|${match.url}|${episode.season ?: 0}|${episode.episode}"
        val data: String = matchCache[cacheKey]
            ?.takeIf { System.currentTimeMillis() - it.at < MATCH_CACHE_MS }?.data
            ?: resolveWatchData(repository, match.url, wantMovie, episode)?.also {
                matchCache[cacheKey] = CachedMatch(System.currentTimeMillis(), it)
            }
            ?: return

        // 4. Run the provider's loadLinks, buffer what comes back, then
        // deliver only the best rows (language tier first, quality
        // second) — the full flood from a 35-scraper provider would
        // bury the sheet.
        val collected = CopyOnWriteArrayList<ExtractorLink>()
        try {
            withTimeoutOrNull(LOAD_TIMEOUT_MS) {
                repository.loadLinks(
                    data = data,
                    isCasting = false,
                    subtitleCallback = { }, // the main provider's subtitles stay the ones used
                    callback = { link -> collected.add(link) },
                )
            }
        } catch (e: Exception) {
            Log.d(TAG, "Companion $apiName loadLinks failed: ${e.message}")
        }
        val top = collected
            .sortedWith(
                compareBy<ExtractorLink> { kinoLinkLanguageTier(it.name) }
                    .thenByDescending { nameQualityScore(it) }
            )
            .take(MAX_LINKS_PER_PROVIDER)
        onReport("$apiName: matched \"${match.name}\" → ${top.size} links")
        top.forEach(deliver)
    }

    private suspend fun resolveWatchData(
        repository: APIRepository,
        matchUrl: String,
        wantMovie: Boolean,
        episode: ResultEpisode,
    ): String? {
        if (wantMovie) return matchUrl
        val response = withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            (repository.load(matchUrl) as? Resource.Success)?.value
        } ?: return null
        val episodes = when (response) {
            is TvSeriesLoadResponse -> response.episodes
            is AnimeLoadResponse -> response.episodes.values.flatten()
            else -> return null
        }
        val exact = episodes.firstOrNull {
            it.season != null && it.season == episode.season && it.episode == episode.episode
        } ?: episodes.firstOrNull { it.episode == episode.episode } ?: return null
        return exact.data.takeIf { !APIRepository.isInvalidData(it) } ?: matchUrl
    }

    private fun searchYear(response: SearchResponse): Int? = when (response) {
        is MovieSearchResponse -> response.year
        is TvSeriesSearchResponse -> response.year
        else -> null
    }

    /** Cheap name-based quality guess for ranking within a provider — the manifest probe fixes the label later. */
    private fun nameQualityScore(link: ExtractorLink): Int {
        val fromName = Regex("""\b(2160|1440|1080|720|480|360)p?\b""", RegexOption.IGNORE_CASE)
            .find(link.name)?.groupValues?.get(1)?.toIntOrNull()
        return fromName ?: (link.quality.takeIf { it > 0 } ?: 0)
    }
}
