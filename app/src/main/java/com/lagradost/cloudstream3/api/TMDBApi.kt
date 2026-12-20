package com.lagradost.cloudstream3.api

import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface TMDBApi {
    @GET("trending/movie/week")
    suspend fun getTrending(@Query("api_key") apiKey: String): TMDBResponse

    @GET("movie/popular")
    suspend fun getPopular(@Query("api_key") apiKey: String): TMDBResponse

    @GET("movie/top_rated")
    suspend fun getTopRated(@Query("api_key") apiKey: String): TMDBResponse

    @GET("movie/now_playing")
    suspend fun getNowPlaying(@Query("api_key") apiKey: String): TMDBResponse

    @GET("movie/upcoming")
    suspend fun getUpcoming(@Query("api_key") apiKey: String): TMDBResponse

    @GET("tv/popular")
    suspend fun getPopularTV(@Query("api_key") apiKey: String): TMDBResponse

    @GET("tv/top_rated")
    suspend fun getTopRatedTV(@Query("api_key") apiKey: String): TMDBResponse

    @GET("search/multi")
    suspend fun searchMulti(
        @Query("api_key") apiKey: String,
        @Query("query") query: String
    ): TMDBResponse

    @GET("trending/tv/week")
    suspend fun getTrendingTv(@Query("api_key") apiKey: String): TMDBResponse

    // V45: home discovery feed
    @GET("trending/all/day")
    suspend fun getTrendingAllDay(@Query("api_key") apiKey: String): TMDBResponse

    @GET("trending/all/week")
    suspend fun getTrendingAllWeek(@Query("api_key") apiKey: String): TMDBResponse

    /** V45: recommendations for a watched title (type is "movie" or "tv"). */
    @GET("{type}/{id}/recommendations")
    suspend fun getRecommendations(
        @Path(value = "type", encoded = true) type: String,
        @Path(value = "id", encoded = true) id: Int,
        @Query("api_key") apiKey: String
    ): TMDBResponse

    @GET("discover/movie")
    suspend fun discoverMovie(
        @Query("api_key") apiKey: String,
        @Query("with_genres") withGenres: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("sort_by") sortBy: String? = null,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("vote_average.gte") voteAverageGte: Double? = null,
        @Query("primary_release_date.lte") primaryReleaseDateLte: String? = null
    ): TMDBResponse

    /** V39: cast + trailer for the details screen (KDesa sends neither). */
    @GET("{type}/{id}")
    suspend fun getDetailsEnrichment(
        @Path(value = "type", encoded = true) type: String,
        @Path(value = "id", encoded = true) id: Int,
        @Query("api_key") apiKey: String,
        // V84: release_dates joins the append so the details can show the
        // real age rating (Raj: "HD 16+ / HD 18+ / HD 12+ whatever the
        // movie would be").
        @Query("append_to_response") appendToResponse: String = "credits,videos,release_dates"
    ): TmdbEnrichResponse

    @GET("discover/tv")
    suspend fun discoverTv(
        @Query("api_key") apiKey: String,
        @Query("with_genres") withGenres: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("sort_by") sortBy: String? = null,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("vote_average.gte") voteAverageGte: Double? = null,
        @Query("first_air_date.lte") firstAirDateLte: String? = null
    ): TMDBResponse

    companion object {
        const val BASE_URL = "https://api.themoviedb.org/3/"
        const val IMAGE_BASE_URL = "https://image.tmdb.org/t/p/w500"
        const val BACKDROP_BASE_URL = "https://image.tmdb.org/t/p/w1280"
        const val IMAGE_ORIGINAL_ROOT = "https://image.tmdb.org/t/p/original"
        const val API_KEY = "cf5a2b948bb3cbe03332dc70594b4ba7"

        fun posterUrlOriginal(poster: String?): String? {
            val url = poster?.trim().orEmpty()
            if (url.isEmpty()) return null
            val root = IMAGE_BASE_URL.substringBeforeLast('/')
            if (!url.startsWith("$root/")) return url
            val sizeAndPath = url.removePrefix("$root/").split('/', limit = 2)
            return if (sizeAndPath.size < 2 || sizeAndPath[1].isEmpty()) {
                url
            } else {
                "$IMAGE_ORIGINAL_ROOT/${sizeAndPath[1]}"
            }
        }

        /**
         * V89: the sharpest TMDB poster a card of the given pixel width can
         * actually show (Raj: "make the poster 4k or the highest quality
         * it can show for poster"). TMDB serves w500, w780 and original.
         * The home hero used the w500 file the small section rows share,
         * which the front card has to enlarge. The smallest size that still
         * covers the card wins: w780 on a phone, original on a wide screen.
         * The picture is never scaled up and the bitmap is never bigger
         * than the card needs — V87's scroll stutter came from decoding a
         * full "original" file for every card. A poster TMDB does not host
         * (a provider's own URL) or a file that is already at least as
         * large as the card needs (a w1280 backdrop, original) is returned
         * unchanged — a picture is never swapped for a smaller one.
         */
        fun posterUrlForWidth(poster: String?, widthPx: Int): String? {
            val url = poster?.trim().orEmpty()
            if (url.isEmpty()) return null
            val root = IMAGE_BASE_URL.substringBeforeLast('/')
            if (!url.startsWith("$root/")) return url
            val sizeAndPath = url.removePrefix("$root/").split('/', limit = 2)
            if (sizeAndPath.size < 2 || sizeAndPath[1].isEmpty()) return url
            val wanted = when {
                widthPx <= 500 -> 500
                widthPx <= 780 -> 780
                else -> Int.MAX_VALUE
            }
            val token = sizeAndPath[0]
            val current = when {
                token.startsWith("w") -> token.drop(1).toIntOrNull() ?: Int.MAX_VALUE
                else -> Int.MAX_VALUE
            }
            if (current >= wanted) return url
            val size = when (wanted) {
                Int.MAX_VALUE -> "original"
                500 -> "w500"
                else -> "w780"
            }
            return "$root/$size/${sizeAndPath[1]}"
        }

        fun create(): TMDBApi {
            // V72: two client-level fixes for the "home never loads" hang.
            // (1) OkHttp's default dispatcher allows only 5 requests per
            // host — the home's ~24 TMDB section calls queued 5-at-a-time,
            // so a stalled TMDB meant minutes of queued connection attempts
            // before the first failure. maxRequestsPerHost=32 lets all
            // sections fire at once: the home's wall time becomes the
            // slowest single call. (2) callTimeout(45s) caps the WHOLE
            // call (connect + read) — a connection that connects but
            // trickles forever can no longer keep the coroutine graph
            // alive indefinitely. Healthy calls finish in 1–3s and never
            // see either bound; only dead calls hit 45s.
            val dispatcher = Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 32
            }
            val client = OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .callTimeout(45, TimeUnit.SECONDS)
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()

            return Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(TMDBApi::class.java)
        }
    }
}

data class TMDBResponse(val results: List<MovieResult>)

/** V39: only the fields the details enrichment needs (Gson ignores the rest). */
data class TmdbEnrichResponse(
    val original_language: String? = null,
    val release_date: String? = null,
    val first_air_date: String? = null,
    val vote_average: Double? = null,
    val credits: TmdbEnrichCredits? = null,
    val videos: TmdbEnrichVideos? = null,
    // V62.1: the /3/{type}/{id} details object carries the art at the top
    // level, exactly like the search results do. Gson was dropping it —
    // these fields were missing here, and the V62 poster swap referenced
    // them, so the build failed with "Unresolved reference 'poster_path'".
    val poster_path: String? = null,
    val backdrop_path: String? = null,
    // V80: the details object also carries its genres — needed so the
    // enrichment can fill a movie's tags (HDHub4u movies have NO genre
    // tags, which left "More Like This" with zero genres to match).
    val genres: List<TmdbEnrichGenre>? = null,
    // V84: runtime (minutes) for the meta chip, the tagline for the
    // description's quote card, and release_dates for the age rating.
    val runtime: Int? = null,
    val episode_run_time: List<Int>? = null,
    val tagline: String? = null,
    val release_dates: TmdbEnrichReleaseDates? = null,
)

/** V84: /release_dates shape — results[] holds per-country lists. */
data class TmdbEnrichReleaseDates(
    val results: List<TmdbEnrichReleaseDateResult>? = null
)

data class TmdbEnrichReleaseDateResult(
    val iso_3166_1: String? = null,
    val release_dates: List<TmdbEnrichReleaseDateEntry>? = null
)

data class TmdbEnrichReleaseDateEntry(
    val certification: String? = null,
    val type: Int? = null
)

data class TmdbEnrichGenre(val id: Int? = null, val name: String? = null)

data class TmdbEnrichCredits(val cast: List<TmdbEnrichCast>? = null)

data class TmdbEnrichCast(
    val name: String? = null,
    val character: String? = null,
    val profile_path: String? = null,
)

data class TmdbEnrichVideos(val results: List<TmdbEnrichVideo>? = null)

data class TmdbEnrichVideo(
    val key: String? = null,
    val site: String? = null,
    val type: String? = null,
)

data class MovieResult(
    val id: Int,
    val title: String? = null,
    val name: String? = null, // For TV shows
    val poster_path: String? = null,
    val backdrop_path: String? = null,
    val overview: String? = null,
    val vote_average: Double? = null,
    val release_date: String? = null,
    val first_air_date: String? = null,
    val media_type: String? = null,
    val original_language: String? = null,
    val genre_ids: List<Int>? = null,
    val providerUrl: String? = null,
    val providerApiName: String? = null
) {
    fun displayTitle(): String = title ?: name ?: "Unknown"
}
