package com.lagradost.cloudstream3.ui.result

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.view.View
import android.view.ViewGroup
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.DecelerateInterpolator
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.discord.panels.OverlappingPanelsLayout
import com.discord.panels.PanelState
import com.discord.panels.PanelsChildGestureRegionObserver
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.tabs.TabLayout
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.isMovie
import com.lagradost.cloudstream3.MainActivity.Companion.afterPluginsLoadedEvent
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.base64Encode
import com.lagradost.cloudstream3.databinding.FragmentResultBinding
import com.lagradost.cloudstream3.databinding.FragmentResultSwipeBinding
import com.lagradost.cloudstream3.databinding.ResultRecommendationsBinding
import com.lagradost.cloudstream3.databinding.ResultSyncBinding
import com.lagradost.cloudstream3.databinding.TrailerCustomLayoutBinding
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.launchSafe
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.mvvm.observe
import com.lagradost.cloudstream3.mvvm.observeNullable
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.services.SubscriptionWorkManager
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.APP_STRING_SHARE
import com.lagradost.cloudstream3.ui.BaseFragment
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_ACTION_DOWNLOAD
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_ACTION_LONG_CLICK
import com.lagradost.cloudstream3.ui.download.DownloadButtonSetup
import com.lagradost.cloudstream3.ui.player.CS3IPlayer
import com.lagradost.cloudstream3.ui.player.CSPlayerEvent
import com.lagradost.cloudstream3.ui.player.IPlayer
import com.lagradost.cloudstream3.ui.player.PlayerView
import com.lagradost.cloudstream3.ui.player.source_priority.QualityProfileDialog
import com.lagradost.cloudstream3.ui.quicksearch.QuickSearchFragment
import com.lagradost.cloudstream3.ui.result.ResultFragment.bindLogo
import com.lagradost.cloudstream3.ui.result.ResultFragment.getStoredData
import com.lagradost.cloudstream3.ui.result.ResultFragment.updateUIEvent
import com.lagradost.cloudstream3.ui.search.SearchAdapter
import com.lagradost.cloudstream3.ui.search.SearchHelper
import com.lagradost.cloudstream3.ui.result.MltAdapter
import com.lagradost.cloudstream3.ui.setRecycledViewPool
import com.lagradost.cloudstream3.ui.search.SearchClickCallback
import com.lagradost.cloudstream3.ui.settings.SettingsGeneral.Companion.pickDownloadPath
import com.lagradost.cloudstream3.ui.settings.utils.getChooseFolderLauncher
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.secondsToReadable
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStore.setKey
import com.lagradost.cloudstream3.utils.AppContextUtils.getNameFull
import com.lagradost.cloudstream3.utils.AppContextUtils.isCastApiAvailable
import com.lagradost.cloudstream3.utils.AppContextUtils.loadCache
import com.lagradost.cloudstream3.utils.AppContextUtils.openBrowser
import com.lagradost.cloudstream3.utils.AppContextUtils.updateHasTrailers
import com.lagradost.cloudstream3.utils.BackPressedCallbackHelper.attachBackPressedCallback
import com.lagradost.cloudstream3.utils.BackPressedCallbackHelper.detachBackPressedCallback
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.QualityProbe
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.ImageLoader.loadImage
import com.lagradost.cloudstream3.utils.SingleSelectionHelper.showBottomDialog
import com.lagradost.cloudstream3.utils.SingleSelectionHelper.showBottomDialogInstant
import com.lagradost.cloudstream3.utils.SingleSelectionHelper.showDialog
import com.lagradost.cloudstream3.utils.UIHelper.clipboardHelper
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import com.lagradost.cloudstream3.utils.UiText
import com.lagradost.cloudstream3.utils.UIHelper.dismissSafe
import com.lagradost.cloudstream3.utils.UIHelper.fixSystemBarsPadding
import com.lagradost.cloudstream3.utils.UIHelper.hideKeyboard
import com.lagradost.cloudstream3.utils.UIHelper.popCurrentPage
import com.lagradost.cloudstream3.utils.UIHelper.populateChips
import com.lagradost.cloudstream3.utils.UIHelper.popupMenuNoIconsAndNoStringRes
import com.lagradost.cloudstream3.utils.UIHelper.setListViewHeightBasedOnItems
import com.lagradost.cloudstream3.utils.UIHelper.setNavigationBarColorCompat
import com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.getBasePath
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import com.lagradost.cloudstream3.utils.downloader.DirectDownloadManager
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import com.lagradost.cloudstream3.utils.getImageFromDrawable
import com.lagradost.cloudstream3.utils.setText
import com.lagradost.cloudstream3.utils.setTextHtml
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.os.SystemClock
import com.lagradost.cloudstream3.utils.txt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.math.roundToInt

/**
 * V61: CNC Verse's tags are the site's category paths — "Sci-Fi
 * Movies", "US Movies", "Action & Adventure Movies". Strip the
 * trailing "Movies"/"Movie"/"TV Shows"/"Shows"/"Series" suffix (the
 * user gets "Sci-Fi", not "Sci-Fi Movies") and drop country or region
 * lists entirely ("US Movies" is not a genre).
 */
/**
 * V84: KINO's description HIGHLIGHTER. Raj's design logic:
 *  - white/near-white: normal story text (the TextView's own color)
 *  - RED (#E50914): important plot points and standout phrases
 *  - PURPLE (#A78BFA): unique story concepts or twists
 *  - GOLD (#FBBF24): special details worth noticing
 *  - bold on the highlighted phrases ONLY, never whole paragraphs
 * The engine is CURATED-WORD driven with per-color caps (max 3 red, 3
 * purple, 3 gold hits) so the text stays readable and never a rainbow;
 * matches are case-insensitive and whole-word.
 */
fun cleanDetailTags(tags: List<String>?): List<String> {
    val regions = setOf(
        "us", "usa", "uk", "british", "american", "international", "indian",
        "korean", "japanese", "chinese", "spanish", "french", "german",
        "italian", "canadian", "australian", "mexican", "brazilian",
        "russian", "turkish", "thai", "nigerian", "arabic", "african",
        "asian", "european", "latino", "world",
    )
    val bare = setOf("tv", "movie", "movies", "shows", "series")
    return tags.orEmpty().mapNotNull { raw ->
        val cleaned = raw.trim()
            .replace(Regex("""\s*(Movies|Movie|TV Shows|Shows|Series)$""", RegexOption.IGNORE_CASE), "")
            .trim()
        when {
            cleaned.isEmpty() -> null
            cleaned.lowercase() in regions -> null
            cleaned.lowercase() in bare -> null
            else -> cleaned
        }
    }.distinct()
}

fun isoLanguageName(code: String): String = when (code.lowercase()) {
    "hi" -> "Hindi"
    "en" -> "English"
    "te" -> "Telugu"
    "ta" -> "Tamil"
    "ml" -> "Malayalam"
    "kn" -> "Kannada"
    "bn" -> "Bengali"
    "mr" -> "Marathi"
    "gu" -> "Gujarati"
    "pa" -> "Punjabi"
    "ur" -> "Urdu"
    "ar" -> "Arabic"
    "fr" -> "French"
    "de" -> "German"
    "es" -> "Spanish"
    "ja" -> "Japanese"
    "ko" -> "Korean"
    "zh" -> "Chinese"
    "ru" -> "Russian"
    "it" -> "Italian"
    "pt" -> "Portuguese"
    "tr" -> "Turkish"
    "th" -> "Thai"
    "id" -> "Indonesian"
    else -> code.uppercase()
}

fun formatRuntimeMinutes(minutes: Int): String = when {
    minutes < 60 -> "${minutes}m"
    minutes % 60 == 0 -> "${minutes / 60}h"
    else -> "${minutes / 60}h ${minutes % 60}m"
}

open class ResultFragmentPhone : BaseFragment<FragmentResultSwipeBinding>(
    BindingCreator.Inflate(FragmentResultSwipeBinding::inflate)
), PlayerView.Callbacks {
    // Links are expensive to resolve, so keep them across result-fragment recreation.
    private val prefetchingDownloadLinks = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var lastDownloadSheetClickAt = 0L
    /** Search/navigation title is fuller than some provider LoadResponse display names. */
    private var fullResultName: String? = null

    companion object {
        private var activeDownloadSheet: BottomSheetDialog? = null
        private val persistentDownloadLinks =
            java.util.concurrent.ConcurrentHashMap<String, List<ExtractorLink>>()

        private fun cacheDownloadLinks(key: String, links: List<ExtractorLink>) {
            if (links.isNotEmpty()) persistentDownloadLinks[key] = links
        }

        private fun getCachedDownloadLinks(key: String): List<ExtractorLink>? = persistentDownloadLinks[key]
    }

    private fun downloadCacheKey(pageUrl: String, episode: ResultEpisode): String {
        val data = episode.data.takeIf { !APIRepository.isInvalidData(it) } ?: pageUrl
        return "$pageUrl|$data"
    }

    private fun normalizeDownloadLink(link: ExtractorLink): ExtractorLink {
        val quality = if (link.quality == Qualities.Unknown.value || link.quality == 0) {
            parseQualityFromLinkName(link.name)?.let(::getQualityFromName) ?: link.quality
        } else link.quality
        return if (quality == link.quality) link else ExtractorLink(
            source = link.source,
            name = link.name,
            url = link.url,
            referer = link.referer,
            quality = quality,
            headers = link.headers,
            extractorData = link.extractorData,
            type = link.type,
            audioTracks = link.audioTracks,
        )
    }

    private fun filterDownloadLinks(links: List<ExtractorLink>): List<ExtractorLink> =
        links.asSequence()
            .filter { it.type != ExtractorLinkType.TORRENT && it.type != ExtractorLinkType.MAGNET }
            .map(::normalizeDownloadLink)
            .distinctBy { it.url }
            .toList()

    /** Resolve links and warm quality/size probes for the first episodes as soon as the result page has media data. */
    private fun prefetchDownloadLinks(episodes: List<ResultEpisode>) {
        val pageUrl = arguments?.getString("url") ?: return
        val apiName = arguments?.getString("apiName") ?: return
        val candidates = episodes.sortedBy { it.episode }.take(20)
        if (candidates.isEmpty()) return
        lifecycleScope.launch(Dispatchers.IO) {
            for (episode in candidates) {
                val data = episode.data.takeIf { !APIRepository.isInvalidData(it) } ?: pageUrl
                val cacheKey = downloadCacheKey(pageUrl, episode)
                if (!getCachedDownloadLinks(cacheKey).isNullOrEmpty() ||
                    !prefetchingDownloadLinks.add(cacheKey)
                ) continue
                try {
                    val api = APIHolder.getApiFromNameNull(apiName) ?: return@launch
                    android.util.Log.d("BG_PREFETCH", "Fetching download links for $data")
                    val links = mutableListOf<ExtractorLink>()
                    APIRepository(api).loadLinks(
                        data = data,
                        isCasting = false,
                        subtitleCallback = { },
                        callback = { link -> links += link },
                    )
                    val filteredLinks = filterDownloadLinks(links)
                    cacheDownloadLinks(cacheKey, filteredLinks)
                    android.util.Log.d("BG_PREFETCH", "Cached ${filteredLinks.size} links for $data")
                    android.util.Log.d("BG_PREFETCH_PROBE", "Probing up to 6 links for $data")
                    // V37: warming QualityProbe here makes the download sheet open
                    // with qualities already resolved (sessionCache hit).
                    filteredLinks.take(6).map { link ->
                        async(Dispatchers.IO) {
                            runCatching { QualityProbe.probeVideoQualities(link) }
                                .onFailure {
                                    android.util.Log.d(
                                        "BG_PREFETCH_PROBE",
                                        "Probe failed for ${link.url.take(80)}",
                                        it,
                                    )
                                }
                        }
                    }.awaitAll()
                } catch (error: Exception) {
                    android.util.Log.d("BG_PREFETCH", "Prefetch failed for $data", error)
                } finally {
                    prefetchingDownloadLinks.remove(cacheKey)
                }
            }
        }
    }
    private val gestureRegionsListener =
        object : PanelsChildGestureRegionObserver.GestureRegionsListener {
            override fun onGestureRegionsUpdate(gestureRegions: List<Rect>) {
                binding?.resultOverlappingPanels?.setChildGestureRegions(gestureRegions)
            }
        }

    /** Queue of pending actions that is deferred to after a custom path is set */
    private val pendingPathActions = ConcurrentLinkedDeque<Pair<Int, ResultEpisode>>()

    /**
     * Appends all actions to a queue, and asks for a user to enter the download folder if not already set up.
     *
     * Then processes the queue in the given order, only after the user has selected a folder.
     * This is to defer the download to after a file path is set, due to perms.
     * */
    private fun requirePathForActions(list: Collection<Pair<Int, ResultEpisode>>) {
        pendingPathActions.addAll(list)
        val (_, path) = context?.getBasePath() ?: return
        if (path == null) {
            /** If we have not set any download path, then ask the user for it before we download it */
            try {
                /** Give the user some info of what we are doing and why, even if it may be missed */
                showToast(R.string.download_path_pref)
                pathPicker.launch(Uri.EMPTY)
            } catch (t: Throwable) {
                logError(t)
                /** Something went wrong, TV Device?
                 * Use the fallback behavior of just downloading it even if no path is selected,
                 * and hope it works */
                processPendingActions()
            }
        } else {
            /**
             * Otherwise dispatch everything, as we already have a valid download path
             * Even if this is "wrong", we do not care as the user has entered something
             * */
            processPendingActions()
        }
    }

    /** Clear all the items in the queue and dispatch them to the viewmodel in order */
    private fun processPendingActions() = viewModel.viewModelScope.launchSafe {
        while (!pendingPathActions.isEmpty()) {
            try {
                val (action, data) = pendingPathActions.pop()
                viewModel.handleAction(
                    EpisodeClickEvent(
                        action,
                        data
                    )
                )
            } catch (_: NoSuchElementException) {
                /** In case of a race */
            }
        }
    }

    /** Opens the same selector used by an individual episode for a season download. */
    private fun handleDownloadAllEpisodes(episodes: List<ResultEpisode>) {
        val firstEpisode = episodes.firstOrNull() ?: return
        android.util.Log.d("SEASON_DL", "Download All clicked for ${episodes.size} episodes")
        showDownloadBottomSheet(firstEpisode, episodes)
    }

    // V53: the title's TMDB original language — used to relabel "Original"
    // audio rows in the download sheet with the REAL language (a Hindi
    // movie's mirror rows are Hindi audio). Resolved best-effort below.
    private val tmdbOriginalLanguage = androidx.compose.runtime.mutableStateOf<String?>(null)

    private fun showDownloadBottomSheet(
        ep: ResultEpisode,
        downloadEpisodes: List<ResultEpisode> = listOf(ep),
    ) {
        if (activeDownloadSheet?.isShowing == true) return
        activeDownloadSheet?.dismiss()
        activeDownloadSheet = null
        val now = SystemClock.elapsedRealtime()
        if (now - lastDownloadSheetClickAt < 400L) return
        lastDownloadSheetClickAt = now
        val activityContext = activity ?: return
        val pageUrl = arguments?.getString("url") ?: run {
            Toast.makeText(activityContext, "Missing url", Toast.LENGTH_SHORT).show()
            return
        }
        val apiName = arguments?.getString("apiName") ?: run {
            Toast.makeText(activityContext, "Missing apiName", Toast.LENGTH_SHORT).show()
            return
        }
        val cacheKey = downloadCacheKey(pageUrl, ep)
        val cachedLinks = getCachedDownloadLinks(cacheKey).orEmpty()
        val dialog = BottomSheetDialog(activityContext)
        val composeView = androidx.compose.ui.platform.ComposeView(activityContext).apply {
            setViewCompositionStrategy(
                androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
            )
        }

        val loadedResponse = viewModel.getCurrentResponse() ?: run {
            Toast.makeText(activityContext, "Media details are still loading", Toast.LENGTH_SHORT).show()
            return
        }
        android.util.Log.i(
            "SheetOpen",
            "result=${loadedResponse.name} candidates=${cachedLinks.size} union=${cachedLinks.map { it.languageKey(tmdbOriginalLanguage.value) }} source=${if (cachedLinks.isEmpty()) "fresh" else "cache"}",
        )
        // V78: the external original-language lookup is gone; "Original" stays as-is.
        val linksState = androidx.compose.runtime.mutableStateOf(cachedLinks.distinctBy { it.url })
        composeView.setContent {
            val links = linksState.value
            val selectedLang = links.firstOrNull()?.languageKey(tmdbOriginalLanguage.value).orEmpty()
            val currentDownloadedHeights = if (downloadEpisodes.size == 1) {
                val isMovie = loadedResponse is MovieLoadResponse
                val season = ep.season ?: 1
                DirectDownloadManager.activeDownloads.value.values
                    .filter {
                        it.parentTitle == loadedResponse.name &&
                            it.status == com.lagradost.cloudstream3.utils.downloader.DirectDownloadStatus.COMPLETED &&
                            (it.language == null || it.language.equals(selectedLang, ignoreCase = true)) &&
                            if (isMovie) {
                                it.season == null && it.episode == null
                            } else {
                                it.season == season && it.episode == ep.episode
                            }
                    }
                    .map { it.selectedHeight }
                    .toSet()
            } else {
                emptySet()
            }
            androidx.compose.material3.MaterialTheme {
                if (links.isEmpty()) {
                    DownloadOptionsSheetWithFallback(
                        isDetecting = true,
                        onDismiss = { dialog.dismiss() },
                    )
                } else {
                        DownloadOptionsSheet(
                            links = links,
                            title = fullResultName?.takeIf { it.isNotBlank() } ?: loadedResponse.name,
                            apiName = apiName,
                            pageUrl = pageUrl,
                            isMovie = loadedResponse is MovieLoadResponse,
                            originalLanguage = tmdbOriginalLanguage.value,
                            downloadedHeights = currentDownloadedHeights,
                            posterUrl = loadedResponse.posterUrl,
                            metaYear = loadedResponse.year?.toString(),
                            metaGenres = loadedResponse.tags.orEmpty(),
                            metaRating = loadedResponse.score?.toStringNull(0.1, 10, 1, false, '.')?.toString(),
                            metaAgeCert = loadedResponse.contentRating,
                            metaRuntimeText = loadedResponse.duration?.let(::formatRuntimeMinutes),
                            metaSynopsis = loadedResponse.plot,
                            selectedCount = downloadEpisodes.size,
                            onDownload = { selectedLink, selectedHeight, estimatedSizeBytes ->
                            dialog.dismiss()
                            lifecycleScope.launch(Dispatchers.IO) {
                                try {
                                    val api = APIHolder.getApiFromNameNull(apiName) ?: return@launch
                                    val response = loadedResponse
                                    val isMovie = response is MovieLoadResponse
                                    val selectedLanguage = selectedLink.languageKey(tmdbOriginalLanguage.value)
                                    val selectedQuality = selectedLink.effectiveQuality()

                                    downloadEpisodes.forEachIndexed { index, episode ->
                                        val episodeLink = if (downloadEpisodes.size == 1) {
                                            selectedLink
                                        } else {
                                            val episodeData = episode.data.takeIf { !APIRepository.isInvalidData(it) } ?: pageUrl
                                            val episodeLinks = mutableListOf<ExtractorLink>()
                                            APIRepository(api).loadLinks(
                                                data = episodeData,
                                                isCasting = false,
                                                subtitleCallback = { },
                                                callback = { candidate -> episodeLinks += candidate },
                                            )
                                            val usable = filterDownloadLinks(episodeLinks)
                                            val sameSource = usable.filter { it.source.equals(selectedLink.source, true) }
                                            val sameLanguage = usable.filter { it.languageKey(tmdbOriginalLanguage.value).equals(selectedLanguage, true) }
                                            sameSource.firstOrNull {
                                                it.effectiveQuality() == selectedQuality &&
                                                    it.languageKey(tmdbOriginalLanguage.value).equals(selectedLanguage, true)
                                            } ?: sameSource.firstOrNull { it.effectiveQuality() == selectedQuality }
                                                ?: sameLanguage.firstOrNull { it.effectiveQuality() == selectedQuality }
                                                ?: sameLanguage.firstOrNull()
                                                ?: usable.maxByOrNull { it.effectiveQuality() }
                                        } ?: return@forEachIndexed

                                        val season = episode.season ?: 1
                                        val title = if (isMovie) response.name else "${response.name} - S${season}E${episode.episode}"
                                        val langTag = selectedLanguage.replace(Regex("[^A-Za-z0-9]"), "").take(12).ifEmpty { "default" }
                                        val fileName = if (isMovie) "${response.name}_${langTag}_${selectedHeight}p"
                                        else "${response.name}_S${season}E${episode.episode}_${langTag}_${selectedHeight}p"
                                        ensureDownloadPath(activityContext)
                                        val started = DirectDownloadManager.startDownload(
                                            context = activityContext,
                                            link = episodeLink,
                                            title = title,
                                            fileName = fileName,
                                            posterUrl = response.posterUrl,
                                            apiName = apiName,
                                            selectedHeight = selectedHeight,
                                            parentTitle = response.name,
                                            language = selectedLanguage,
                                            season = if (isMovie) null else season,
                                            episode = if (isMovie) null else episode.episode,
                                            estimatedSizeBytes = estimatedSizeBytes,
                                            dataUrl = episode.data.takeIf { !APIRepository.isInvalidData(it) } ?: pageUrl,
                                        )
                                        if (started) {
                                            withContext(Dispatchers.Main) {
                                                Toast.makeText(activityContext, "Download started: $title", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                } catch (error: Exception) {
                                    logError(error)
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(activityContext, "Failed to start download: ${error.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        },
                        onDismiss = { dialog.dismiss() },
                    )
                }
            }
        }

        // Render the selector once. Cached links are immediately usable; otherwise the same
        // selector shape is visible while links are resolved in the background.
        dialog.setContentView(composeView)
        activeDownloadSheet = dialog
        dialog.setOnDismissListener {
            if (activeDownloadSheet === dialog) activeDownloadSheet = null
        }
        dialog.show()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val api = APIHolder.getApiFromNameNull(apiName) ?: return@launch
                // V90: the links are ALWAYS resolved again (Raj: "please fix
                // the download, we tried multiple times but it's still same").
                // Cached links only fill the sheet until fresh links arrive —
                // they can be minutes old by now, and a signed link that old
                // is refused. The Compose state grows without replacing the UI.
                val links = run {
                    val resolved = mutableListOf<ExtractorLink>()
                    val seenUrls = mutableSetOf<String>()
                    val accumulated = LinkedHashMap<String, ExtractorLink>()
                    linksState.value.forEach { cached ->
                        accumulated[cached.url] = cached
                        seenUrls += cached.url
                    }
                    val data = ep.data.takeIf { !APIRepository.isInvalidData(it) } ?: pageUrl
                    APIRepository(api).loadLinks(
                        data = data,
                        isCasting = false,
                        subtitleCallback = { },
                        callback = { link ->
                            if (seenUrls.add(link.url)) resolved += link
                            // Do not publish progressive results. A sheet must render either the
                            // complete cached set or the complete fresh union, never a half-loaded set.
                        },
                    )
                    filterDownloadLinks(resolved).also { filtered ->
                        filtered.forEach { candidate -> accumulated.putIfAbsent(candidate.url, candidate) }
                        cacheDownloadLinks(cacheKey, accumulated.values.toList())
                    }
                }
                withContext(Dispatchers.Main) {
                    if (isAdded && dialog.isShowing) {
                        val merged = LinkedHashMap<String, ExtractorLink>()
                        linksState.value.forEach { current -> merged[current.url] = current }
                        links.forEach { current -> merged.putIfAbsent(current.url, current) }
                        linksState.value = merged.values.toList()
                        android.util.Log.i(
                            "SheetOpen",
                            "result=${loadedResponse.name} candidates=${linksState.value.size} union=${linksState.value.map { it.languageKey(tmdbOriginalLanguage.value) }} source=fresh",
                        )
                    }
                }
            } catch (error: Exception) {
                logError(error)
                withContext(Dispatchers.Main) {
                    if (isAdded && dialog.isShowing) {
                        Toast.makeText(activityContext, "Failed to load download options", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun ensureDownloadPath(context: android.content.Context) {
        val settings = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        val pathKey = getString(com.lagradost.cloudstream3.R.string.download_path_key)
        if (settings.getString(pathKey, null).isNullOrBlank()) {
            val downloadDir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES)
                ?.apply { mkdirs() }?.absolutePath
                ?: java.io.File(context.filesDir, "downloads").apply { mkdirs() }.absolutePath
            settings.edit().putString(pathKey, downloadDir).apply()
        }
    }

    @androidx.compose.runtime.Composable
    private fun DownloadOptionsSheetWithFallback(
        isDetecting: Boolean,
        onDismiss: () -> Unit,
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = androidx.compose.ui.Modifier
                .fillMaxWidth()
                .background(Color(0xFF121212))
                .height(120.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            if (isDetecting) {
                androidx.compose.material3.CircularProgressIndicator(
                    color = Color(0xFFE50914),
                    modifier = androidx.compose.ui.Modifier.height(24.dp),
                )
            }
        }
    }
    private val pathPicker = getChooseFolderLauncher { uri, path ->
        if (uri == null) {
            /** No path selected, clear the list without acting on it, canceling */
            if (!pendingPathActions.isEmpty()) {
                /** Only show on non-empty, just in case */
                showToast(R.string.download_canceled)
                pendingPathActions.clear()
            }
        } else {
            /** Select the folder, and dispatch everything */
            pickDownloadPath(uri, path)
            processPendingActions()
        }
    }

    protected lateinit var viewModel: ResultViewModel2
    protected lateinit var syncModel: SyncViewModel

    protected var resultBinding: FragmentResultBinding? = null
    protected var recommendationBinding: ResultRecommendationsBinding? = null
    protected var syncBinding: ResultSyncBinding? = null

    var player: IPlayer = CS3IPlayer()
    protected open var hasPipModeSupport: Boolean = false
    protected open var isFullScreenPlayer: Boolean = true
    protected open var lockRotation: Boolean = true
    protected var playerBinding: TrailerCustomLayoutBinding? = null
    protected var isShowing: Boolean = false

    protected var playerHostView: PlayerView? = null

    open fun updateUIVisibility() {}

    protected fun uiReset() {
        isShowing = false
        updateUIVisibility()
    }

    open fun showMirrorsDialogue() {}
    open fun showTracksDialogue() {}
    open fun openOnlineSubPicker(
        context: android.content.Context,
        loadResponse: LoadResponse?,
        dismissCallback: () -> Unit
    ) {}

    override fun fixLayout(view: View) {
        fixSystemBarsPadding(view)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // V61: the gesture-region registration moved into the page
        // observer below. It used to live here, but onCreate runs BEFORE
        // the binding exists (resultBinding is always null here), so it
        // never registered anything — and "More Like This" relied on it.
    }

    var currentTrailers: List<Pair<ExtractorLink, String>> = emptyList()
    var currentTrailerIndex = 0

    override fun nextMirror() {
        currentTrailerIndex++
        loadTrailer()
    }

    override fun hasNextMirror(): Boolean {
        return currentTrailerIndex + 1 < currentTrailers.size
    }

    override fun playerError(exception: Throwable) {
        if (player.getIsPlaying()) { // because we don't want random toasts in player
            playerHostView?.playerError(exception)
        } else {
            nextMirror()
        }
    }

    // V43: play a YouTube trailer IN-APP over the poster area (ExoPlayer
    // cannot stream youtube.com/watch pages).
    // V49: the IFrame embed ALWAYS errored on this device — every tap
    // flashed YouTube's "This video is unavailable / Error code: 152-4 /
    // Watch video on YouTube" page before the fallback kicked in, and the
    // fallback then rendered a zoomed-out DESKTOP watch page (~55% width
    // player, no pause/seek). The embed is gone entirely now: the STRIPPED
    // MOBILE WATCH PAGE is the one and only path, loaded directly.
    // V50: the watch page alone was STILL not enough — YouTube served a
    // small ~54%-width player inside the full-width WebView, and its
    // mobile control chrome never rendered (only tap-to-pause worked),
    // whatever UA was sent. So the page is TAKEN OVER now: the takeover
    // script re-parents the <video> to the body, PINS it to the whole
    // WebView (the full poster area, full screen width) and builds OUR
    // OWN control bar — pause/resume, -10s/+10s skips and a draggable
    // red seekbar with a time label. If the watch page shows an error,
    // the probe still restores the poster and the play button.
    // V51: UNMUTED (YouTube autoplays muted and its "Tap to unmute"
    // button dies with the hidden chrome — the video is unmuted at pin
    // time and re-asserted while it plays), NO tap-to-pause (a stray tap
    // must not stop the trailer — the pause BUTTON is the only pauser),
    // the control bar is ALWAYS visible (V50's 3s auto-hide read like
    // the controls vanishing), and the lag is gone: the error probe
    // stops for good once real playback has started (it used to re-read
    // the whole page text every 1.5s) and the periodic passes run half
    // as often.
    // V52: the bar is built the moment the takeover starts (V51 built it
    // only once a <video> appeared — hence "the buttons sometimes come
    // and sometimes not") and it starts HIDDEN: a SINGLE TAP on the
    // video brings it up, the next tap puts it away. Double tap (left/
    // right half) seeks -/+10 seconds (the -10 button is gone — the
    // double tap covers it), press-and-hold runs 2x, and a vertical
    // swipe sets volume (right half) or brightness (left half — a
    // filter on the video; a page cannot touch the device backlight).
    // The seekbar is thinner, and our gesture code swallows the tap so
    // YouTube's own handlers never see it.
    // V53: the +10 button is replaced by a FULLSCREEN button (⛶) — the
    // double tap already covers ±10 seconds both ways. Tapping it moves
    // the whole WebView onto the activity's content view, so the trailer
    // (with OUR bar and gestures — the same page keeps running) covers
    // the entire screen; the same button, or Back, puts it back. And the
    // "2x" hold badge never showed: the V49 sibling-hiding walk hid every
    // body child that is not the video or the bar — the badge pill joins
    // that whitelist.
    // V54: the double tap no longer seeks — it PAUSES / RESUMES now (a
    // "II"/"▶" pill shows it; the draggable seekbar is the only seeker
    // again). Everything else is unchanged: single tap = bar, hold = 2x,
    // swipes = volume/brightness, ⛶ = full-screen.
    // V55: the double tap is ZONED now: the LEFT third seeks -10s and
    // the RIGHT third +10s (the « / » ripples are back), and only the
    // MIDDLE third pauses / resumes. Nothing else changes.
    private fun showTrailerEmbed(url: String): Boolean {
        val key = Regex("""(?:v=|youtu\.be/|embed/)([\w-]{11})""").find(url)
            ?.groupValues?.getOrNull(1) ?: return false
        val web = resultBinding?.resultTrailerWebview ?: return false
        resultBinding?.resultTrailerPlay?.isVisible = false
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        // V49: no overview mode, no wide viewport — the mobile page renders
        // at the device width (the old settings rendered a desktop-width
        // page zoomed out, which is why the player looked small).
        web.settings.loadWithOverviewMode = false
        web.settings.useWideViewPort = false
        // V49: a plain mobile-Chrome UA so YouTube serves its MOBILE page
        // (the "; wv)" suffix made YouTube serve the desktop layout to the
        // WebView).
        web.settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6776.39 Mobile Safari/537.36"
        web.setBackgroundColor(android.graphics.Color.BLACK)
        runCatching {
            val cookies = android.webkit.CookieManager.getInstance()
            cookies.setAcceptCookie(true)
            cookies.setAcceptThirdPartyCookies(web, true)
        }
        web.webChromeClient = android.webkit.WebChromeClient()
        // bridge: if the watch page shows an error, the poster and the play
        // button come back — the app can never get stuck on an error screen.
        val bridge = object {
            var restored = false

            @android.webkit.JavascriptInterface
            fun onWatchPageFailed() {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (!restored) {
                        restored = true
                        web.stopLoading()
                        web.isVisible = false
                        resultBinding?.resultTrailerWebHolder?.isVisible = false
                        resultBinding?.apply {
                            // put the poster back, like a failed trailer
                            // load in loadTrailer()
                            resultPosterBackgroundHolder.apply {
                                clearAnimation()
                                alpha = 1.0f
                            }
                            resultSmallscreenHolder.isVisible = true
                            resultTrailerPlay.isVisible = currentTrailers.isNotEmpty()
                        }
                    }
                }
            }

            // V53: the FULLSCREEN button in the injected bar calls this —
            // Back while full-screen goes through the same path.
            @android.webkit.JavascriptInterface
            fun toggleFullscreen() {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    setTrailerFullscreen(!trailerFullscreen)
                }
            }
        }
        web.addJavascriptInterface(bridge, "KinoTrailer")
        // Block every non-http(s) link so YouTube cannot bounce the user out
        // of the app; hide YouTube's own page chrome so ONLY the player
        // shows, and probe for its error page (best-effort: a missed
        // selector only leaves an element visible — it can never break the
        // player).
        val stripWatchPageChrome = """
            (function(){
                try{
                    var css='header,#header,#appbar-guide-menu,#appbar,#below,#comments,#comments-teaser,ytm-comments,ytm-comments-entry-point-header-renderer,ytm-comment-section-renderer,ytm-related-chips-slot-renderer,ytm-item-section-renderer,ytm-pivot-bar-renderer,ytm-watch-metadata-renderer,ytm-video-description-renderer,#related,footer{display:none !important}#player,#player-container,#movie_player{width:100vw !important;max-width:100vw !important}.kbrange{-webkit-appearance:none;appearance:none;background:transparent;flex:1;height:22px;margin:0;cursor:pointer}.kbrange::-webkit-slider-runnable-track{height:3px;background:rgba(255,255,255,0.28);border-radius:2px}.kbrange::-webkit-slider-thumb{-webkit-appearance:none;appearance:none;width:13px;height:13px;border-radius:50%;background:#E50914;margin-top:-5px}';
                    var st=document.createElement('style');st.textContent=css;document.documentElement.appendChild(st);
                    document.body.style.background='#000';
                    var lock=function(){try{document.body.style.overflow='hidden';window.scrollTo(0,0);}catch(e){}};
                    lock();setInterval(lock,2400);
                    // V52 CONTROLS: the bar is built the moment the takeover
                    // starts — V51 built it only once a <video> appeared, so
                    // during the YouTube-logo load it was "sometimes there,
                    // sometimes not". It starts HIDDEN: a single tap on the
                    // video brings it up, the next tap puts it away. The
                    // seekbar is thinner; the double tap seeks ±10s both
                    // ways already (V53: the +10 button became a
                    // FULLSCREEN button — ⛶ toggles the whole WebView onto
                    // the screen, via KinoTrailer.toggleFullscreen).
                    var bar=null,v=null,vr=null,tlabel=null,playBtn=null,dragHold=false;
                    bar=document.createElement('div');
                    bar.style.cssText='position:fixed;left:0;right:0;bottom:0;z-index:2147483647;display:none;align-items:center;gap:12px;padding:8px 14px 14px;background:linear-gradient(to top,rgba(0,0,0,0.9),rgba(0,0,0,0));-webkit-user-select:none;user-select:none;font-family:sans-serif';
                    function mkbtn(txt,fn){
                        var b=document.createElement('div');
                        b.textContent=txt;
                        b.style.cssText='color:#fff;font-size:20px;font-weight:bold;line-height:1;padding:8px;cursor:pointer;text-shadow:0 1px 2px #000';
                        b.onclick=function(e){e.stopPropagation();fn()};
                        return b;
                    }
                    playBtn=mkbtn('II',function(){if(!v){return}if(v.paused){v.play().catch(function(){})}else{v.pause()}});
                    var full=mkbtn('⛶',function(){try{KinoTrailer.toggleFullscreen()}catch(e){}});
                    vr=document.createElement('input');
                    vr.type='range';vr.min='0';vr.max='100';vr.step='0.1';vr.value='0';
                    vr.className='kbrange';vr.style.cssText='flex:1;margin:0;cursor:pointer';
                    tlabel=document.createElement('div');
                    tlabel.style.cssText='color:#fff;font-size:12px;min-width:88px;text-align:right;text-shadow:0 1px 2px #000';
                    bar.appendChild(playBtn);bar.appendChild(full);bar.appendChild(vr);bar.appendChild(tlabel);
                    document.body.appendChild(bar);
                    vr.addEventListener('input',function(){
                        if(v&&v.duration){v.currentTime=(parseFloat(vr.value)/100)*v.duration}
                    });
                    vr.addEventListener('pointerdown',function(){dragHold=true});
                    vr.addEventListener('pointerup',function(){dragHold=false});
                    vr.addEventListener('change',function(){dragHold=false});
                    function fmt(s){
                        s=Math.max(0,Math.floor(s||0));
                        var m=Math.floor(s/60);
                        return m+':'+('0'+(s%60)).slice(-2);
                    }
                    function sync(){
                        if(!v||!bar){return}
                        if(v.muted){v.muted=false}
                        var t=v.paused?'▶':'II';
                        if(playBtn.textContent!==t){playBtn.textContent=t}
                        if(v.duration&&!dragHold){
                            var val=String((v.currentTime/v.duration)*100);
                            if(vr.value!==val){vr.value=val}
                        }
                        var lab=fmt(v.currentTime)+' / '+fmt(v.duration);
                        if(tlabel.textContent!==lab){tlabel.textContent=lab}
                    }
                    setInterval(sync,250);
                    // V52 BADGE: one transient hint pill — the double-tap
                    // seek ripple, the 2x hold marker, the volume and
                    // brightness levels.
                    var bd=null,bdt=null;
                    function badge(txt,pos,ms){
                        if(!bd){
                            bd=document.createElement('div');
                            bd.style.cssText='position:fixed;top:50%;z-index:2147483647;background:rgba(0,0,0,0.72);color:#fff;font-size:15px;font-weight:bold;padding:10px 18px;border-radius:26px;font-family:sans-serif;pointer-events:none;opacity:0;transition:opacity 0.15s;-webkit-user-select:none;user-select:none';
                            document.body.appendChild(bd);
                        }
                        if(bdt){clearTimeout(bdt);bdt=null}
                        bd.textContent=txt;
                        bd.style.left=(pos==='left')?'10%':(pos==='right'?'auto':'50%');
                        bd.style.right=(pos==='right')?'10%':'auto';
                        bd.style.transform='translateY(-50%)'+(pos==='center'?' translateX(-50%)':'');
                        bd.style.opacity='1';
                        if(ms){bdt=setTimeout(function(){if(bd){bd.style.opacity='0'}},ms)}
                    }
                    function badgeSoon(ms){
                        if(bdt){clearTimeout(bdt)}
                        bdt=setTimeout(function(){if(bd){bd.style.opacity='0'}},ms);
                    }
                    function badgeHide(){
                        if(bdt){clearTimeout(bdt);bdt=null}
                        if(bd){bd.style.opacity='0'}
                    }
                    // V55 GESTURES (all on the video itself): single tap
                    // toggles the bar, a double tap on the LEFT / RIGHT third
                    // seeks -/+10 seconds, a double tap in the MIDDLE pauses /
                    // resumes, press-and-hold runs 2x, a vertical swipe sets
                    // volume (right half) or brightness (left half — a filter on
                    // the video; a page cannot touch the device backlight).
                    var lastTap=0,tapTimer=null,downX=0,downY=0,downT=0,moved=false,holding=false,swiped=false,holdTimer=null,brt=1.0,startVol=1.0,startBrt=1.0;
                    function attachGestures(el){
                        el.addEventListener('pointerdown',function(e){
                            try{e.preventDefault()}catch(_){}
                            downX=e.clientX;downY=e.clientY;downT=Date.now();
                            moved=false;holding=false;swiped=false;
                            holdTimer=setTimeout(function(){holding=true;if(v){v.playbackRate=2.0}badge('2x','center',0)},350);
                        });
                        el.addEventListener('pointermove',function(e){
                            if(!downT||holding||!v){return}
                            var dx=e.clientX-downX,dy=e.clientY-downY;
                            if(!moved){
                                if(Math.abs(dx)<12&&Math.abs(dy)<12){return}
                                moved=true;clearTimeout(holdTimer);
                            }
                            if(Math.abs(dy)<=Math.abs(dx)){return}
                            if(!swiped){swiped=true;startVol=v.volume;startBrt=brt}
                            var step=dy/((window.innerHeight||1)*0.55);
                            if(downX<(window.innerWidth/2)){
                                brt=Math.min(1,Math.max(0.2,startBrt-step));
                                v.style.filter='brightness('+brt.toFixed(2)+')';
                                badge('BRIGHTNESS '+Math.round(brt*100)+'%','center',0);
                            }else{
                                var vol=Math.min(1,Math.max(0,startVol-step));
                                v.volume=vol;v.muted=false;
                                badge('VOLUME '+Math.round(vol*100)+'%','center',0);
                            }
                        });
                        function release(e,iscancel){
                            clearTimeout(holdTimer);
                            if(holding){
                                holding=false;if(v){v.playbackRate=1.0}
                                badgeHide();
                            }else if(moved){
                                if(swiped){badgeSoon(600)}
                            }else if(!iscancel){
                                var now=Date.now();
                                if(now-lastTap<300){
                                    lastTap=0;clearTimeout(tapTimer);
                                    if(v){
                                        var third=(window.innerWidth||1)/3;
                                        if(downX<third){
                                            v.currentTime=Math.max(0,(v.currentTime||0)-10);
                                            badge('« 10 seconds','left',550);
                                        }else if(downX>third*2){
                                            v.currentTime=Math.min(v.duration||9e9,(v.currentTime||0)+10);
                                            badge('10 seconds »','right',550);
                                        }else if(v.paused){
                                            v.play().catch(function(){});badge('▶','center',550);
                                        }else{
                                            v.pause();badge('II','center',550);
                                        }
                                    }
                                }else{
                                    lastTap=now;
                                    tapTimer=setTimeout(function(){
                                        if(bar){bar.style.display=(bar.style.display==='none')?'flex':'none'}
                                    },320);
                                }
                            }
                            downT=0;
                        }
                        el.addEventListener('pointerup',function(e){release(e,false)});
                        el.addEventListener('pointercancel',function(e){release(e,true)});
                        el.addEventListener('pointerleave',function(e){release(e,true)});
                    }
                    // V50 SIZE: the <video> itself is re-parented to the
                    // body and pinned to the WHOLE WebView — the full
                    // poster area, full screen width — whatever layout
                    // YouTube serves. object-fit:contain keeps the 16:9
                    // frame with no crop; stale videos stay hidden.
                    function pin(){
                        var el=document.querySelector('video');
                        if(!el){return}
                        if(el.parentElement!==document.body){
                            var others=document.querySelectorAll('video');
                            for(var i=0;i<others.length;i++){if(others[i]!==el){others[i].style.display='none'}}
                            v=el;
                            el.style.cssText='position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;object-fit:contain!important;background:#000!important;z-index:2147483646;touch-action:none;-webkit-user-select:none;user-select:none';
                            // V51: unmute HERE — YouTube autoplays muted and
                            // its own "Tap to unmute" button dies with the
                            // hidden player chrome.
                            el.muted=false;el.volume=1.0;
                            // V52: swallow the click — YouTube's own
                            // document-level handlers must never see our
                            // taps; the gesture code above owns them.
                            el.addEventListener('click',function(e){e.stopPropagation()},true);
                            document.body.appendChild(el);
                            attachGestures(el);
                            if(el.paused){el.play().catch(function(){})}
                        }
                    }
                    pin();setInterval(pin,900);
                    // V49 sibling-hiding walk, still from the PLAYER ROOT
                    // (before pin() succeeds) or from the <video> itself
                    // (after it moved to the body): everything that is not
                    // the video, our bar or our badge pill gets hidden,
                    // however YouTube names its nodes. (V53: the badge was
                    // NOT whitelisted before — this walk is what hid the
                    // "2x" pill.)
                    var clean=function(){
                        try{
                            var el=document.querySelector('video');
                            if(!el){return}
                            var root=el.closest('#player,#movie_player,#player-container,ytm-video-player-renderer,.html5-video-player')||el;
                            for(var n=root;n&&n!==document.body;n=n.parentElement){
                                var p=n.parentElement;
                                if(!p){continue}
                                var kids=p.children;
                                for(var i=0;i<kids.length;i++){
                                    var c=kids[i];
                                    if(c!==n&&c!==bar&&c!==bd&&c.style&&c.style.display!=='none'){c.style.display='none'}
                                }
                            }
                        }catch(e){}
                    };
                    clean();setInterval(clean,2400);
                    // V51: this probe's full-page innerText read was the
                    // lag — it runs ONLY until real playback starts, then
                    // stops for good.
                    var played=false;
                    var probe=function(){
                        if(played){return}
                        try{
                            if(v&&v.currentTime>0.5&&!v.paused){played=true;return}
                            var t=((document.body&&document.body.innerText)||'');
                            if(/this video is unavailable|error code/i.test(t)){
                                try{KinoTrailer.onWatchPageFailed()}catch(e){}
                            }
                        }catch(e){}
                    };
                    probe();setInterval(probe,1500);
                }catch(e){}
            })()
        """.trimIndent()
        web.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: android.webkit.WebView?,
                request: android.webkit.WebResourceRequest?
            ): Boolean {
                val scheme = request?.url?.scheme?.lowercase()
                return scheme != "http" && scheme != "https"
            }

            override fun onPageFinished(view: android.webkit.WebView?, pageUrl: String?) {
                super.onPageFinished(view, pageUrl)
                if (pageUrl?.contains("watch") == true) {
                    view?.evaluateJavascript(stripWatchPageChrome, null)
                }
            }
        }
        // V49: straight to the stripped mobile watch page — no embed hop,
        // no 152-4 error flash.
        web.loadUrl("https://m.youtube.com/watch?v=$key")
        resultBinding?.resultTrailerWebHolder?.isVisible = true
        return true
    }
    // V42: YouTube trailer links come from the raw fallback (the bundled
    // NewPipe extractor is broken); they cannot play in-app.
    private fun isYouTubeUrl(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("youtube.com") || u.contains("youtu.be")
    }

    private fun loadTrailer(index: Int? = null) {

        val isSuccess =
            currentTrailers.getOrNull(index ?: currentTrailerIndex)
                ?.let { (extractedTrailerLink, _) ->
                    // V43: never hand a raw YouTube page url to the player —
                    // it cannot play it and the poster flips to black.
                    if (isYouTubeUrl(extractedTrailerLink.url)) {
                        false
                    } else context?.let { ctx ->
                        player.onPause()
                        player.loadPlayer(
                            ctx,
                            false,
                            extractedTrailerLink,
                            null,
                            startPosition = 0L,
                            subtitles = emptySet(),
                            subtitle = null,
                            autoPlay = false,
                            preview = false
                        )
                        true
                    } ?: run {
                        false
                    }
                } ?: run {
                false
            }
        //result_trailer_thumbnail?.setImageBitmap(result_poster_background?.drawable?.toBitmap())


        // result_trailer_loading?.isVisible = isSuccess
        val turnVis = !isSuccess && !isFullScreenPlayer
        resultBinding?.apply {
            // If we load a trailer, then cancel the big logo and only show the small title
            if (isSuccess) {
                // This is still a bit of a race condition, but it should work if we have the
                // trailers observe after the page observe!
                bindLogo(
                    url = null,
                    headers = null,
                    logoView = backgroundPosterWatermarkBadge,
                    titleView = resultTitle
                )
            }
            resultSmallscreenHolder.isVisible = turnVis
            // V39: the trailer replaced the poster — the play overlay must go
            resultTrailerPlay.isVisible = !turnVis && currentTrailers.isNotEmpty()
            resultPosterBackgroundHolder.apply {
                val fadeIn: Animation = AlphaAnimation(alpha, if (turnVis) 1.0f else 0.0f).apply {
                    interpolator = DecelerateInterpolator()
                    duration = 200
                    fillAfter = true
                }
                clearAnimation()
                startAnimation(fadeIn)
            }

            // We don't want the trailer to be focusable if it's not visible
            resultSmallscreenHolder.descendantFocusability = if (isSuccess) {
                ViewGroup.FOCUS_AFTER_DESCENDANTS
            } else {
                ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            binding?.resultFullscreenHolder?.isVisible = !isSuccess && isFullScreenPlayer
        }
        //player_view?.apply {
        //alpha = 0.0f
        //ObjectAnimator.ofFloat(player_view, "alpha", 1f).apply {
        //    duration = 200
        //    start()
        //}

        //val fadeIn: Animation = AlphaAnimation(0.0f, 1f).apply {
        //    interpolator = DecelerateInterpolator()
        //    duration = 2000
        //    fillAfter = true
        //}
        //startAnimation(fadeIn)
        //}
    }

    private fun setTrailers(trailers: List<Pair<ExtractorLink, String>>?) {
        context?.updateHasTrailers()
        if (!LoadResponse.isTrailersEnabled) return
        currentTrailers = trailers?.sortedBy { -it.first.quality } ?: emptyList()
        // V39: offer the trailer on the poster as a tap target. The trailer view
        // itself is only laid out later (loadTrailer flips the holders), so the
        // button is safe to show here and loadTrailer() hides it once played.
        resultBinding?.resultTrailerPlay?.isVisible = currentTrailers.isNotEmpty()
        // V43: never auto-load a raw YouTube trailer — ExoPlayer cannot
        // stream it, and the old auto-load flipped the poster to a dead black
        // surface. Keep the poster + pill; the pill plays the embed on tap.
        val inAppPlayable = currentTrailers.any { !isYouTubeUrl(it.first.url) }
        if (inAppPlayable) loadTrailer()
    }

    // V53: full-screen trailer. The ⛶ button in the injected bar moves the
    // WebView ITSELF from the poster area onto the activity's content view
    // (MATCH_PARENT) — the whole takeover page (video + our bar + gestures)
    // keeps running and covers the entire screen. The same button, or Back,
    // puts it back; the video never pauses through the move.
    private var trailerFullscreen = false
    private var trailerParent: ViewGroup? = null
    private var trailerIndex = 0
    private var trailerParams: ViewGroup.LayoutParams? = null

    private fun setTrailerFullscreen(on: Boolean) {
        val web = resultBinding?.resultTrailerWebview ?: return
        val act = activity ?: return
        val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (trailerFullscreen == on) return
        if (on) {
            val parent = web.parent as? ViewGroup ?: return
            trailerParent = parent
            trailerIndex = parent.indexOfChild(web)
            trailerParams = web.layoutParams
            parent.removeView(web)
            content.addView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            trailerFullscreen = true
            // Back while full-screen exits full-screen, not the page.
            act.attachBackPressedCallback("kino_trailer_fullscreen") { setTrailerFullscreen(false) }
        } else {
            trailerFullscreen = false
            act.detachBackPressedCallback("kino_trailer_fullscreen")
            val parent = trailerParent ?: return
            (web.parent as? ViewGroup)?.removeView(web)
            parent.addView(web, trailerIndex, trailerParams)
        }
    }

    override fun onDestroyView() {
        // V53: a full-screen trailer lives on the ACTIVITY's content view —
        // put it back before the fragment view dies.
        if (trailerFullscreen) runCatching { setTrailerFullscreen(false) }
        // V43: stop the in-app trailer embed along with the view
        resultBinding?.resultTrailerWebview?.apply {
            runCatching { loadUrl("about:blank") }
            runCatching { onDestroy() }
        }
        PanelsChildGestureRegionObserver.Provider.get().let { obs ->
            resultBinding?.resultCastItems?.let {
                obs.unregister(it)
            }

            resultBinding?.resultMltList?.let {
                obs.unregister(it)
            }

            obs.removeGestureRegionsUpdateListener(gestureRegionsListener)
        }

        updateUIEvent -= ::updateUI
        playerHostView?.release()
        playerBinding = null
        resultBinding?.resultScroll?.setOnClickListener(null)
        resultBinding = null
        syncBinding = null
        recommendationBinding = null
        activity?.detachBackPressedCallback(this@ResultFragmentPhone.toString())
        activeDownloadSheet?.dismiss()
        activeDownloadSheet = null
        super.onDestroyView()
    }

    var loadingDialog: Dialog? = null
    var popupDialog: Dialog? = null

    /**
     * Sets next focus to allow navigation up and down between 2 views
     * if either of them is null nothing happens.
     **/
    private fun setFocusUpAndDown(upper: View?, down: View?) {
        if (upper == null || down == null) return
        upper.nextFocusDownId = down.id
        down.nextFocusUpId = upper.id
    }

    var selectSeason: String? = null
    var selectEpisodeRange: String? = null

    private fun setUrl(url: String?) {
        if (url == null) return

        resultBinding?.resultReloadConnectionOpenInBrowser?.setOnClickListener {
            view?.context?.openBrowser(url)
        }

        // V84: the HDHub4u/source pill is gone from the design, so its
        // click listener goes with it.
    }

    private fun reloadViewModel(forceReload: Boolean) {
        if (!viewModel.hasLoaded() || forceReload) {
            val storedData = getStoredData() ?: return
            viewModel.load(
                activity,
                storedData.url,
                storedData.apiName,
                storedData.showFillers,
                storedData.dubStatus,
                storedData.start
            )
        }
    }

    override fun onResume() {
        afterPluginsLoadedEvent += ::reloadViewModel
        activity?.setNavigationBarColorCompat(R.attr.primaryBlackBackground)
        context?.let { ctx ->
            playerHostView?.onResume(ctx)
            playerHostView?.setupKeyEventListener()
        }
        super.onResume()
        PanelsChildGestureRegionObserver.Provider.get()
            .addGestureRegionsUpdateListener(gestureRegionsListener)
    }

    override fun onStop() {
        afterPluginsLoadedEvent -= ::reloadViewModel
        playerHostView?.onStop()
        super.onStop()
    }

    @Suppress("UNUSED_PARAMETER")
    private fun updateUI(id: Int?) {
        syncModel.updateUserData()
        viewModel.reloadEpisodes()
    }

    override fun onBindingCreated(binding: FragmentResultSwipeBinding, savedInstanceState: Bundle?) {
        // Set up sub-binding references
        viewModel = ViewModelProvider(this)[ResultViewModel2::class.java]
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.originalLanguageCode.collect { code ->
                tmdbOriginalLanguage.value = code?.let(::isoLanguageName)
            }
        }
        syncModel = ViewModelProvider(this)[SyncViewModel::class.java]
        updateUIEvent += ::updateUI

        resultBinding = binding.fragmentResult
        recommendationBinding = binding.resultRecommendations
        syncBinding = binding.resultSync

        // Set up trailer player
        val ctx = context ?: return
        playerHostView = PlayerView(ctx)
        playerHostView?.player = player
        playerHostView?.hasPipModeSupport = hasPipModeSupport
        playerHostView?.callbacks = this
        playerHostView?.bindViews(binding.root)
        playerBinding = binding.root.findViewById<View?>(R.id.player_holder)?.let {
            TrailerCustomLayoutBinding.bind(it)
        }
        playerHostView?.initialize()

        // ===== setup =====
        val storedData = getStoredData() ?: return
        fullResultName = storedData.name
        activity?.window?.decorView?.clearFocus()
        activity?.loadCache()
        context?.updateHasTrailers()
        hideKeyboard(binding.root)
        if (storedData.restart || !viewModel.hasLoaded())
            viewModel.load(
                activity,
                storedData.url,
                storedData.apiName,
                storedData.showFillers,
                storedData.dubStatus,
                storedData.start
            )

        setUrl(storedData.url)
        syncModel.addFromUrl(storedData.url)
        val api = APIHolder.getApiFromNameNull(storedData.apiName)

        // This may not be 100% reliable, and may delay for small period
        // before resultCastItems will be scrollable again, but this does work
        // most of the time.
        binding.resultOverlappingPanels.registerEndPanelStateListeners(
            object : OverlappingPanelsLayout.PanelStateListener {
                override fun onPanelStateChange(panelState: PanelState) {
                    PanelsChildGestureRegionObserver.Provider.get().apply {
                        resultBinding?.resultCastItems?.let { register(it) }
                        resultBinding?.resultMltList?.let { register(it) }
                    }
                }
            }
        )

        // ===== ===== =====

        resultBinding?.apply {
            resultReloadConnectionerror.setOnClickListener {
                viewModel.load(
                    activity,
                    storedData.url,
                    storedData.apiName,
                    storedData.showFillers,
                    storedData.dubStatus,
                    storedData.start
                )
            }

            // V43: tap the Trailer pill -> play the trailer. Raw YouTube
            // links cannot stream in ExoPlayer, so they play IN-APP via the
            // official embed over the poster; only a non-YouTube unplayable
            // link falls back to the system player.
            resultTrailerPlay.setOnClickListener {
                if (currentTrailers.isEmpty()) return@setOnClickListener
                val current = currentTrailers.getOrNull(currentTrailerIndex) ?: return@setOnClickListener
                when {
                    !isYouTubeUrl(current.first.url) -> {
                        loadTrailer()
                        player.handleEvent(CSPlayerEvent.Play)
                    }
                    // V69: the in-app embed gets ONE shot; when it cannot
                    // even start (no key parsed = false), hand the trailer
                    // to the browser instead of silently doing nothing.
                    isYouTubeUrl(current.second) && runCatching { showTrailerEmbed(current.second) }.getOrDefault(false) -> Unit
                    else -> {
                        runCatching {
                            startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(current.second))
                            )
                        }
                    }
                }
            }

            // V43: closing the in-app trailer embed restores the poster + pill
            resultTrailerClose.setOnClickListener {
                runCatching { resultTrailerWebview.loadUrl("about:blank") }
                resultTrailerWebHolder.isVisible = false
                resultTrailerPlay.isVisible = currentTrailers.isNotEmpty()
            }

            // V43: tapping the "More" label expands the plot like tapping the text
            resultDescriptionMore.setOnClickListener {
                resultDescription.performClick()
            }

            resultCastItems.setLinearListLayout(
                isHorizontal = true,
                nextLeft = FOCUS_SELF,
                nextRight = FOCUS_SELF
            )
            /*resultCastItems.layoutManager = object : LinearListLayout(view.context) {
                override fun onRequestChildFocus(
                    parent: RecyclerView,
                    state: RecyclerView.State,
                    child: View,
                    focused: View?
                ): Boolean {
                    // Make the cast always focus the first visible item when focused
                    // from somewhere else. Otherwise, it jumps to the last item.
                    return if (parent.focusedChild == null) {
                        scrollToPosition(this.findFirstCompletelyVisibleItemPosition())
                        true
                    } else {
                        super.onRequestChildFocus(parent, state, child, focused)
                    }
                }
            }.apply {
                this.orientation = RecyclerView.HORIZONTAL
            }*/
            resultCastItems.setRecycledViewPool(ActorAdaptor.sharedPool)
            resultCastItems.adapter = ActorAdaptor()
            resultEpisodes.setRecycledViewPool(EpisodeAdapter.sharedPool)
            val episodeAdapter = EpisodeAdapter(
                    api?.hasDownloadSupport == true,
                        { episodeClick ->
                            when (episodeClick.action) {
                            ACTION_DOWNLOAD_EPISODE, ACTION_DOWNLOAD_MIRROR -> {
                                showDownloadBottomSheet(episodeClick.data)
                            }

                            else -> viewModel.handleAction(episodeClick)
                        }
                    },
                    { downloadClickEvent ->
                        DownloadButtonSetup.handleDownloadClick(downloadClickEvent)
                    }

                )
            resultEpisodes.adapter = episodeAdapter

            observeNullable(viewModel.selectedSorting) {
                resultSortButton.setText(it)
            }

            observe(viewModel.sortSelections) { sort ->
                // V33: selectors are only shown when there is something to choose
                resultBinding?.resultSortButton?.isVisible = sort.size > 1
                updatePillSpacer()
                resultBinding?.resultSortButton?.setOnClickListener { view ->
                    view?.context?.let { ctx ->
                        val names = sort
                            .mapNotNull { (text, r) ->
                                r to (text.asStringNull(ctx) ?: return@mapNotNull null)
                            }

                        activity?.showDialog(
                            names.map { it.second },
                            viewModel.selectedSortingIndex.value ?: -1,
                            ctx.getString(R.string.sort_by),
                            false,
                            {}) { itemId ->
                            viewModel.setSort(names[itemId].first)
                        }
                    }
                }
            }

            resultScroll.setOnScrollChangeListener(NestedScrollView.OnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
                val dy = scrollY - oldScrollY
                if (dy > 0) { //check for scroll down
                } else if (dy < -5) {
                }
                if (!isFullScreenPlayer && player.getIsPlaying()) {
                    if (scrollY > (resultBinding?.fragmentTrailer?.playerBackground?.height
                            ?: scrollY)
                    ) {
                        player.handleEvent(CSPlayerEvent.Pause)
                    }
                }
            })
        }

        binding.apply {
            resultOverlappingPanels.setStartPanelLockState(OverlappingPanelsLayout.LockState.CLOSE)
            resultOverlappingPanels.setEndPanelLockState(OverlappingPanelsLayout.LockState.CLOSE)
            resultBack.setOnClickListener {
                activity?.popCurrentPage()
            }

            activity?.attachBackPressedCallback(this@ResultFragmentPhone.toString()) {
                if (resultOverlappingPanels.getSelectedPanel().ordinal == 1) {
                    runDefault()
                } else resultOverlappingPanels.closePanels()
            }

            resultMiniSync.setOnClickListener {
                if (resultOverlappingPanels.getSelectedPanel().ordinal == 1) {
                    resultOverlappingPanels.openStartPanel()
                } else resultOverlappingPanels.closePanels()
            }

            /*
            resultMiniSync.setRecycledViewPool(ImageAdapter.sharedPool)
            resultMiniSync.adapter = ImageAdapter(
                nextFocusDown = R.id.result_sync_set_score,
                clickCallback = { action ->
                    if (action == IMAGE_CLICK || action == IMAGE_LONG_CLICK) {
                        if (resultOverlappingPanels.getSelectedPanel().ordinal == 1) {
                            resultOverlappingPanels.openStartPanel()
                        } else resultOverlappingPanels.closePanels()
                    }
                })
            */
            // V86: the subscribe listener is REMOVED with its button (the
            // bell square beside Download All) — Raj: "remove the subscribe
            // button from anime and series".
            mediaRouteButton.apply {
                val chromecastSupport = api?.hasChromecastSupport == true
                alpha = if (chromecastSupport) 1f else 0.3f
                if (!chromecastSupport) {
                    setOnClickListener {
                        showToast(
                            R.string.no_chromecast_support_toast,
                            Toast.LENGTH_LONG
                        )
                    }
                }
                activity?.let { act ->
                    if (act.isCastApiAvailable()) {
                        try {
                            CastButtonFactory.setUpMediaRouteButton(act, this)
                            CastContext.getSharedInstance(act.applicationContext) {
                                it.run()
                            }.addOnCompleteListener {
                                isGone = !it.isSuccessful
                            }
                            // this shit leaks for some reason
                            //castContext.addCastStateListener { state ->
                            //    media_route_button?.isGone = state == CastState.NO_DEVICES_AVAILABLE
                            //}
                        } catch (e: Exception) {
                            logError(e)
                        }
                    }
                }
            }
        }

        playerBinding?.apply {
            playerOpenSource.setOnClickListener {
                currentTrailers.getOrNull(currentTrailerIndex)?.let { (_, ogTrailerLink) ->
                    context?.openBrowser(ogTrailerLink)
                }
            }
        }

        recommendationBinding?.apply {
            resultRecommendationsList.apply {
                spanCount = 3
                setRecycledViewPool(SearchAdapter.sharedPool)
                adapter =
                    SearchAdapter(
                        this,
                    ) { callback ->
                        SearchHelper.handleSearchClickCallback(callback)
                    }
            }
        }

        observeNullable(viewModel.resumeWatching) { resume ->
            resultBinding?.apply {
                if (resume == null) {
                    resultResumeParent.isVisible = false
                    resultPlayParent.isVisible = true
                    resultResumeProgressHolder.isVisible = false
                    updateSeriesPlayRow()
                    return@observeNullable
                }
                resultResumeParent.isVisible = true
                resume.progress?.let { progress ->
                    // V35: no dedicated resume row any more; only the Play button relabels.
                    resultNextSeriesButton.isVisible = false
                    resultResumeSeriesTitle.apply {
                        isVisible = !resume.isMovie
                        text =
                            if (resume.isMovie) null else context?.getNameFull(
                                resume.result.name,
                                resume.result.episode,
                                resume.result.season
                            )
                    }
                    if (resume.isMovie) {
                        resultPlayParent.isVisible = true
                        // V35: no separate remaining-time strip; the Play button itself
                        // becomes the Resume button. (V53: it also tells HOW MUCH is
                        // left — "Resume · 1h 12m left".)
                        val left = secondsToReadable(
                            (progress.maxProgress - progress.progress).coerceAtLeast(0),
                            "0 mins"
                        )
                        resultPlayMovie.text = "${getString(R.string.resume)} · $left left"
                        resultResumeSeriesProgressText.isVisible = false
                    }
                    // V35: the remaining-time strip is removed for movies and series alike
                    resultResumeProgressHolder.isVisible = false
                } ?: run {
                    // V35: the remaining-time / next-episode strip is removed; the Play
                    // row (which becomes Resume) is the only resume affordance.
                    resultResumeProgressHolder.isVisible = false
                    resultNextSeriesButton.isVisible = false
                    resultResumeSeriesProgress.isVisible = false
                    resultResumeSeriesTitle.isVisible = false
                    resultResumeSeriesProgressText.isVisible = false
                }

                updateSeriesPlayRow()
                resultResumeSeriesButton.setOnClickListener {
                    resumeAction(storedData, resume)
                }
                resultNextSeriesButton.setOnClickListener {
                    resumeAction(storedData, resume)
                }
            }
        }

        // V86: the subscribeStatus observer is REMOVED with the button —
        // there is no subscribe bell to reflect the status on any more.

        observeNullable(viewModel.episodes) { episodes ->
            resultBinding?.apply {
                // no failure?
                resultEpisodeLoading.isVisible = episodes is Resource.Loading
                resultEpisodes.isVisible = episodes is Resource.Success
                resultBatchDownloadButton.isVisible =
                    episodes is Resource.Success && episodes.value.isNotEmpty() &&
                        viewModel.currentRepo?.api?.hasDownloadSupport == true

                if (episodes is Resource.Success) {
                    (resultEpisodes.adapter as? EpisodeAdapter)?.setHasDownloadSupport(
                        viewModel.currentRepo?.api?.hasDownloadSupport
                            ?: api?.hasDownloadSupport == true
                    )
                    // V33: series pages have no viewModel.movie entry, the Play row is driven from the episode list
                    updateSeriesPlayRow()
                    prefetchDownloadLinks(episodes.value)
                    (resultEpisodes.adapter as? EpisodeAdapter)?.submitList(episodes.value)

                    // Show quality dialog with all sources
                    resultBatchDownloadButton.setOnLongClickListener {
                        ioSafe {
                            val defaultSources = QualityProfileDialog.getAllDefaultSources()
                            val activity = activity ?: return@ioSafe
                            activity.runOnUiThread {
                                QualityProfileDialog(
                                    activity,
                                    R.style.DialogFullscreenPlayer,
                                    defaultSources,
                                ).show()
                            }
                        }

                        true
                    }

                    resultBatchDownloadButton.setOnClickListener { view ->
                        val episodeStart =
                            episodes.value.firstOrNull()?.episode ?: return@setOnClickListener
                        val episodeEnd =
                            episodes.value.lastOrNull()?.episode ?: return@setOnClickListener

                        val episodeRange = if (episodeStart == episodeEnd) {
                            episodeStart.toString()
                        } else {
                            txt(
                                R.string.episodes_range,
                                episodeStart,
                                episodeEnd
                            ).asString(view.context)
                        }

                        val rangeMessage = txt(
                            R.string.download_episode_range,
                            episodeRange
                        ).asString(view.context)

                        AlertDialog.Builder(view.context, R.style.AlertDialogCustom)
                            .setTitle(R.string.download_all)
                            .setMessage(rangeMessage)
                            .setPositiveButton(R.string.yes) { _, _ ->
                                handleDownloadAllEpisodes(episodes.value)
                            }
                            .setNegativeButton(R.string.cancel) { _, _ -> }.show()
                    }
                }
            }
        }

        observeNullable(viewModel.movie) { data ->
            resultBinding?.apply {
                resultPlayMovie.isVisible = data is Resource.Success
                downloadButton.isVisible =
                    data is Resource.Success && viewModel.currentRepo?.api?.hasDownloadSupport == true
                if (data !is Resource.Success) {
                    // V33: on series pages viewModel.movie is null, so the Play row is driven by the episode list
                    updateSeriesPlayRow()
                }

                (data as? Resource.Success)?.value?.let { (text, ep) ->
                    prefetchDownloadLinks(listOf(ep))
                    // V33: the reference design labels the button just "Play"
                    resultPlayMovie.setText(R.string.kino_play)
                    resultPlayMovie.setOnClickListener {
                        viewModel.handleAction(
                            EpisodeClickEvent(ACTION_CLICK_DEFAULT, ep)
                        )
                    }
                    resultPlayMovie.setOnLongClickListener {
                        viewModel.handleAction(
                            EpisodeClickEvent(ACTION_SHOW_OPTIONS, ep)
                        )
                        return@setOnLongClickListener true
                    }
                    resultResumeSeriesButton.setOnLongClickListener {
                        viewModel.handleAction(
                            EpisodeClickEvent(ACTION_SHOW_OPTIONS, ep)
                        )
                        return@setOnLongClickListener true
                    }

                    val status = VideoDownloadManager.downloadStatus[ep.id]
                    downloadButton.setStatus(status)
                    downloadButton.setDefaultClickListener(
                        DownloadObjects.DownloadEpisodeCached(
                            name = ep.name,
                            poster = ep.poster,
                            episode = 0,
                            season = null,
                            id = ep.id,
                            parentId = ep.id,
                            score = ep.score,
                            description = ep.description,
                            cacheTime = System.currentTimeMillis(),
                        ),
                        null
                    ) { click ->
                        when (click.action) {
                            DOWNLOAD_ACTION_DOWNLOAD -> {
                                showDownloadBottomSheet(ep)
                            }

                            DOWNLOAD_ACTION_LONG_CLICK -> {
                                requirePathForActions(listOf(ACTION_DOWNLOAD_MIRROR to ep))
                            }

                            else -> DownloadButtonSetup.handleDownloadClick(click)
                        }
                    }
                }
            }
        }

        observe(viewModel.page) { data ->
            if (data == null) return@observe
            resultBinding?.apply {
                PanelsChildGestureRegionObserver.Provider.get().apply {
                    register(resultCastItems)
                    // V61: More Like This registers HERE too — this is the
                    // registration that actually runs (onCreate's ran
                    // before the binding existed, so MLT never registered
                    // and the panels host stole its horizontal drags).
                    register(resultMltList)
                }
                (data as? Resource.Success)?.value?.let { d ->
                    resultVpn.setText(d.vpnText)
                    resultInfo.setText(d.metaText)
                    resultNoEpisodes.setText(d.noEpisodesFoundText)
                    resultTitle.setText(d.titleText)
                    resultMetaYear.setText(d.yearText)
                    resultMetaDuration.setText(d.durationText)
                    resultMetaRating.setText(d.ratingText)
                    resultMetaStatus.setText(d.onGoingText)
                    // V84: the age pill. V89: the badge reads the way the
                    // certificate itself does — U, U/A 7+, U/A 13+, U/A 16+
                    // or A (Raj: "just the U U/A A then age +") with no
                    // "HD" in front; a rating the table does not know keeps
                    // its own text. The pill is white now, like the rating.
                    val ageText = d.contentRatingText?.asStringNull(root.context)
                        ?.let { tmdbCertToAge(it) ?: it }
                        ?.removePrefix("HD ")
                        ?.trim()
                    resultMetaAge.text = ageText
                    resultMetaAge.isGone = ageText.isNullOrBlank()
                    // V33: empty meta pills must not leave gaps
                    resultMetaYear.isGone = d.yearText == null
                    resultMetaRating.isGone = d.ratingText == null
                    resultMetaStatus.isGone = d.onGoingText == null
                    resultMetaDuration.isGone = d.durationText == null
                    // V89: a "|" only between two pills that are both shown
                    // (Raj: "add a line (mean this "|") in between year,
                    // rating, runtime and legal age").
                    val metaPills = listOf(resultMetaYear, resultMetaRating, resultMetaStatus, resultMetaDuration, resultMetaAge)
                    val metaDividers = listOf(resultMetaDiv1, resultMetaDiv2, resultMetaDiv3, resultMetaDiv4)
                    metaDividers.forEachIndexed { index, divider ->
                        val shownBefore = metaPills.take(index + 1).any { !it.isGone }
                        val shownAfter = metaPills.drop(index + 1).any { !it.isGone }
                        divider.isGone = !(shownBefore && shownAfter)
                    }
                    // V84: the tagline quote card above the description.
                    val taglineText = d.taglineText?.asStringNull(root.context)
                    resultTaglineQuote.text = taglineText?.let { "“$it”" } ?: ""
                    resultTaglineQuote.isGone = taglineText.isNullOrBlank()
                    resultCastText.setText(d.actorsText)
                    resultNextAiring.setText(d.nextAiringEpisode)
                    resultNextAiringTime.setText(d.nextAiringDate)
                    val isMovie = viewModel.getCurrentResponse()?.isMovie() == true
                    resultPoster.loadImage(d.posterImage, headers = d.posterHeaders) {
                        error {
                            getImageFromDrawable(
                                context ?: return@error null,
                                R.drawable.default_cover
                            )
                        }
                    }
                    resultPoster.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    // V33: a portrait poster is shown whole instead of centre-cropped; the bottom fade is only
                    // drawn under a landscape backdrop
                    val heroIsBackdrop = !d.backgroundPosterUrl.isNullOrBlank()
                    // V35: portrait posters fill the taller hero at full height (FIT_START)
                    // instead of a small centered letterbox.
                    resultPosterBackground.scaleType =
                        if (heroIsBackdrop) android.widget.ImageView.ScaleType.CENTER_CROP
                        else android.widget.ImageView.ScaleType.FIT_CENTER
                    resultHeroFade.isVisible = heroIsBackdrop
                    resultPosterBackground.loadImage(
                        d.posterBackgroundImage,
                        headers = d.posterHeaders
                    ) {
                        error {
                            getImageFromDrawable(
                                context ?: return@error null,
                                R.drawable.default_cover
                            )
                        }
                    }

                    bindLogo(
                        url = d.logoUrl,
                        headers = d.posterHeaders,
                        titleView = resultTitle,
                        logoView = backgroundPosterWatermarkBadge
                    )

                    var isExpanded = false
                    resultDescription.apply {
                        // V86: the plot is PLAIN text — no color highlight
                        // (Raj: "in details screen don't highlight
                        // description with colour — just remove the
                        // highlight colour").
                        val plotString = d.plotText.asStringNull(context) ?: ""
                        text = plotString
                        // V43: "More"/"Less" label — visible whenever the
                        // 3-line cap clips the plot, so it is clear text is
                        // missing; tapping it (or the text) toggles.
                        fun refreshMoreAffordance() {
                            val textLayout = layout
                            val clipped = textLayout != null && lineCount >= 3 &&
                                textLayout.getEllipsisCount(lineCount - 1) > 0
                            resultDescriptionMore.text = if (isExpanded) "Less" else "More"
                            resultDescriptionMore.isVisible = isExpanded || clipped
                        }
                        setOnClickListener {
                            isExpanded = !isExpanded
                            maxLines = if (isExpanded) {
                                Integer.MAX_VALUE
                            } else 3
                            // lineCount only updates after the next layout pass
                            if (isExpanded) post { refreshMoreAffordance() } else refreshMoreAffordance()
                        }
                        post { refreshMoreAffordance() }
                    }

                    populateChips(resultTag, cleanDetailTags(d.tags), style = R.style.ChipOutlined)

                    resultComingSoon.isVisible = d.comingSoon
                    resultDataHolder.isGone = d.comingSoon

                    val prefs =
                        androidx.preference.PreferenceManager.getDefaultSharedPreferences(root.context)
                    val showCast = prefs.getBoolean(
                        root.context.getString(R.string.show_cast_in_details_key),
                        true
                    )

                    // V33: "Cast" is a section header below More Like This, also on movies
                    resultCastText.isGone = d.actors.isNullOrEmpty()
                    resultCastText.text = root.context.getString(R.string.kino_cast)
                    resultCastItems.isGone = !showCast || d.actors.isNullOrEmpty()
                    (resultCastItems.adapter as? ActorAdaptor)?.submitList(if (showCast) d.actors else emptyList())
                    resultTabs.isVisible = !isMovie
                    // V33: movies have no tabs, season pills or episode list
                    resultEpisodeContent.isVisible = !isMovie
                    // V86: the subscribe square is REMOVED entirely — no
                    // visibility writes for a view that no longer exists.
                    // V35: the season chips replace the legacy season pill
                    resultSeasonButton.isVisible = false
                    resultNextAiringHolder.isGone = d.nextAiringEpisode == null && d.nextAiringDate == null
                    // V79: More Like This is BACK (the V78 rating box is
                    // gone). Movies show the section directly; series get
                    // the Episodes / More Like This tabs back.
                    resultMltSection.isVisible = isMovie &&
                        !viewModel.recommendations.value.isNullOrEmpty()
                    if (!isMovie && resultTabs.tabCount == 0) {
                        resultTabs.addTab(resultTabs.newTab().setText("Episodes"))
                        resultTabs.addTab(resultTabs.newTab().setText("More Like This"))
                        resultTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                            override fun onTabSelected(tab: TabLayout.Tab) {
                                val showMlt = tab.position == 1
                                resultEpisodeContent.isVisible = !showMlt
                                // V33: the season pills belong to the Episodes tab
                                resultSeasonChipsScroll.isVisible =
                                    !showMlt && resultSeasonChips.childCount > 1
                                resultMltSection.isVisible = showMlt &&
                                    !viewModel.recommendations.value.isNullOrEmpty()
                            }
                            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
                            override fun onTabReselected(tab: TabLayout.Tab) = Unit
                        })
                    }

                    // V33: the age rating pill is not part of the new design, hide it when there is nothing to show
                    resultMetaContentRating.isGone = true

                    if (syncModel.addSyncs(d.syncData)) {
                        syncModel.updateMetaAndUser()
                        syncModel.updateSynced()
                    } else {
                        syncModel.addFromUrl(d.url)
                    }
                    setUrl(d.url)
                }

                (data as? Resource.Failure)?.let { data ->
                    @SuppressLint("SetTextI18n")
                    resultErrorText.text = storedData.url.plus("\n") + data.errorString
                }

                resultFinishLoading.isVisible = data is Resource.Success

                resultLoading.isVisible = data is Resource.Loading

                resultLoadingError.isVisible = data is Resource.Failure
                resultErrorText.isVisible = data is Resource.Failure
                resultReloadConnectionOpenInBrowser.isVisible = data is Resource.Failure

                resultTitle.setOnLongClickListener {
                    clipboardHelper(
                        com.lagradost.cloudstream3.utils.txt(R.string.title),
                        resultTitle.text
                    )
                    true
                }
            }
        }

        observeNullable(viewModel.episodesCountText) { count ->
            resultBinding?.resultEpisodesText.setText(count)
        }

        observeNullable(viewModel.selectPopup) { popup ->
            if (popup == null) {
                popupDialog?.dismissSafe(activity)
                popupDialog = null
                return@observeNullable
            }
            popupDialog?.dismissSafe(activity)

            popupDialog = activity?.let { act ->
                val options = popup.getOptions(act)
                val title = popup.getTitle(act)

                act.showBottomDialogInstant(
                    options, title, {
                        popupDialog = null
                        popup.callback(null)
                    }, {
                        popupDialog = null
                        popup.callback(it)
                    }
                )
            }
        }

        observe(viewModel.trailers) { trailers ->
            setTrailers(trailers.flatMap { it.mirros }) // I don't care about subtitles yet!
        }

        observe(syncModel.synced) { list ->
            syncBinding?.resultSyncNames?.text =
                list.filter { it.isSynced && it.hasAccount }.joinToString { it.name }

            val newList = list.filter { it.isSynced && it.hasAccount }

            binding.resultMiniSync.isVisible = newList.isNotEmpty()
        }


        var currentSyncProgress = 0
        fun setSyncMaxEpisodes(totalEpisodes: Int?) {
            syncBinding?.resultSyncEpisodes?.max = (totalEpisodes ?: 0) * 1000

            safe {
                val ctx = syncBinding?.resultSyncEpisodes?.context
                syncBinding?.resultSyncMaxEpisodes?.text =
                    totalEpisodes?.let { episodes ->
                        ctx?.getString(R.string.sync_total_episodes_some)?.format(episodes)
                    } ?: run {
                        ctx?.getString(R.string.sync_total_episodes_none)
                    }
            }
        }
        observe(syncModel.metadata) { meta ->
            when (meta) {
                is Resource.Success -> {
                    val d = meta.value
                    syncBinding?.resultSyncEpisodes?.progress = currentSyncProgress * 1000
                    setSyncMaxEpisodes(d.totalEpisodes)

                    viewModel.setMeta(d, syncModel.getSyncs())
                }

                is Resource.Loading -> {
                    syncBinding?.resultSyncMaxEpisodes?.text =
                        syncBinding?.resultSyncMaxEpisodes?.context?.getString(R.string.sync_total_episodes_none)
                }

                else -> {}
            }
        }


        observe(syncModel.userData) { status ->
            var closed = false
            syncBinding?.apply {
                when (status) {
                    is Resource.Failure -> {
                        resultSyncLoadingShimmer.stopShimmer()
                        resultSyncLoadingShimmer.isVisible = false
                        resultSyncHolder.isVisible = false
                        closed = true
                    }

                    is Resource.Loading -> {
                        resultSyncLoadingShimmer.startShimmer()
                        resultSyncLoadingShimmer.isVisible = true
                        resultSyncHolder.isVisible = false
                    }

                    is Resource.Success -> {
                        resultSyncLoadingShimmer.stopShimmer()
                        resultSyncLoadingShimmer.isVisible = false
                        resultSyncHolder.isVisible = true

                        val d = status.value
                        val desiredScore = d.score?.toFloat(1) ?: 0.0f
                        val totalSteps = (resultSyncRating.valueTo / resultSyncRating.stepSize)
                        val desiredStep = (totalSteps * desiredScore).roundToInt()
                        resultSyncRating.value = desiredStep * resultSyncRating.stepSize

                        resultSyncCheck.setItemChecked(d.status.internalId + 1, true)
                        val watchedEpisodes = d.watchedEpisodes ?: 0
                        currentSyncProgress = watchedEpisodes

                        d.maxEpisodes?.let {
                            // don't directly call it because we don't want to override metadata observe
                            setSyncMaxEpisodes(it)
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            resultSyncEpisodes.setProgress(watchedEpisodes * 1000, true)
                        } else {
                            resultSyncEpisodes.progress = watchedEpisodes * 1000
                        }
                        resultSyncCurrentEpisodes.text =
                            Editable.Factory.getInstance()?.newEditable(watchedEpisodes.toString())
                        safe { // format might fail
                            val text = d.score?.toFloat(10)?.roundToInt()?.let {
                                context?.getString(R.string.sync_score_format)?.format(it)
                            } ?: "?"
                            resultSyncScoreText.text = text
                        }
                    }

                    null -> {
                        closed = false
                    }
                }
            }
            binding.resultOverlappingPanels.setStartPanelLockState(if (closed) OverlappingPanelsLayout.LockState.CLOSE else OverlappingPanelsLayout.LockState.UNLOCKED)
        }
        observe(viewModel.recommendations) { recommendations ->
            setRecommendations(recommendations, null)
            resultBinding?.apply {
                val isMovie = viewModel.getCurrentResponse()?.isMovie() == true
                resultMltSection.isVisible = !recommendations.isNullOrEmpty() &&
                    (isMovie || resultTabs.selectedTabPosition == 1)
                if (resultMltList.adapter == null) {
                    resultMltList.layoutManager =
                        LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
                    resultMltList.adapter = MltAdapter { callback ->
                        // V81: resolve TMDB recommendation rows through the
                        // provider search before opening the real details page.
                        val card = callback.card
                        if (card.url.startsWith("tmdb:")) {
                            ioSafe {
                                val found = com.lagradost.cloudstream3.ui.home.KinoTapResolver.searchFor(card.name)
                                activity?.runOnUiThread {
                                    if (found != null) {
                                        SearchHelper.handleSearchClickCallback(
                                            SearchClickCallback(callback.action, callback.view, callback.position, found)
                                        )
                                    } else {
                                        MainActivity.nextSearchQuery = card.name
                                        activity?.findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(com.lagradost.cloudstream3.R.id.nav_view)
                                            ?.selectedItemId = com.lagradost.cloudstream3.R.id.navigation_search
                                    }
                                }
                            }
                        } else {
                            SearchHelper.handleSearchClickCallback(callback)
                        }
                    }
                }
                (resultMltList.adapter as? MltAdapter)?.submitList(recommendations ?: emptyList())
            }
        }

        context?.let { ctx ->
            val arrayAdapter = ArrayAdapter<String>(ctx, R.layout.sort_bottom_single_choice)
            val items = listOf(
                R.string.none,
                R.string.type_watching,
                R.string.type_completed,
                R.string.type_on_hold,
                R.string.type_dropped,
                R.string.type_plan_to_watch,
                R.string.type_re_watching
            ).map { ctx.getString(it) }
            arrayAdapter.addAll(items)
            syncBinding?.apply {
                resultSyncCheck.choiceMode = AbsListView.CHOICE_MODE_SINGLE
                resultSyncCheck.adapter = arrayAdapter
                setListViewHeightBasedOnItems(resultSyncCheck)

                resultSyncCheck.setOnItemClickListener { _, _, which, _ ->
                    syncModel.setStatus(which - 1)
                }

                resultSyncRating.addOnChangeListener { it, value, fromUser ->
                    if (fromUser) syncModel.setScore(Score.from(value, it.valueTo.roundToInt()))
                }

                resultSyncAddEpisode.setOnClickListener {
                    syncModel.setEpisodesDelta(1)
                }

                resultSyncSubEpisode.setOnClickListener {
                    syncModel.setEpisodesDelta(-1)
                }

                resultSyncCurrentEpisodes.doOnTextChanged { text, _, before, count ->
                    if (count == before) return@doOnTextChanged
                    text?.toString()?.toIntOrNull()?.let { ep ->
                        syncModel.setEpisodes(ep)
                    }
                }
            }
        }

        syncBinding?.resultSyncSetScore?.setOnClickListener {
            syncModel.publishUserData()
        }

        observeNullable(viewModel.loadedLinks) { load ->
            if (load == null) {
                loadingDialog?.dismissSafe(activity)
                loadingDialog = null
                return@observeNullable
            }
            if (loadingDialog?.isShowing != true) {
                loadingDialog?.dismissSafe(activity)
                loadingDialog = null
            }
            loadingDialog = loadingDialog ?: context?.let { ctx ->
                val builder = BottomSheetDialog(ctx)
                builder.setContentView(R.layout.bottom_loading)
                builder.setOnDismissListener {
                    loadingDialog = null
                    viewModel.cancelLinks()
                }
                builder.setCanceledOnTouchOutside(true)
                builder.show()
                builder
            }
            loadingDialog?.findViewById<MaterialButton>(R.id.overlay_loading_skip_button)?.apply {
                if (load.linksLoaded <= 0) {
                    isInvisible = true
                } else {
                    setOnClickListener {
                        viewModel.skipLoading()
                    }
                    isVisible = true
                    @SuppressLint("SetTextI18n")
                    text = "${context.getString(R.string.skip_loading)} (${load.linksLoaded})"
                }
            }
        }

        observeNullable(viewModel.selectedSeason) { text ->
            resultBinding?.apply {
                // V35: the legacy season pill duplicated the season chips and is never
                // shown. setText(UiText) would make the button visible again, so the
                // visibility is forced back to gone every time.
                resultSeasonButton.isVisible = false
                // V33: keep the season pills in sync
                updateSeasonChipSelection()
                selectSeason = text?.asStringNull(resultSeasonButton.context)
            }
        }

        observeNullable(viewModel.selectedDubStatus) { status ->
            resultBinding?.apply {
                resultDubSelect.setText(status)

                if (resultDubSelect.isVisible && !resultSeasonButton.isVisible && !resultEpisodeSelect.isVisible && resultResumeParent.isVisible) {
                    setFocusUpAndDown(resultResumeSeriesButton, resultDubSelect)
                }
            }
        }
        observeNullable(viewModel.selectedRange) { range ->
            resultBinding?.apply {
                resultEpisodeSelect.setText(range)

                selectEpisodeRange = range?.asStringNull(resultEpisodeSelect.context)
                // If Season button is invisible then the bookmark button next focus is episode select
                if (resultEpisodeSelect.isVisible && !resultSeasonButton.isVisible && resultResumeParent.isVisible) {
                    setFocusUpAndDown(resultResumeSeriesButton, resultEpisodeSelect)
                }
            }
        }

//        val preferDub = context?.getApiDubstatusSettings()?.all { it == DubStatus.Dubbed } == true

        observe(viewModel.dubSubSelections) { range ->
            // V33: selectors are only shown when there is something to choose
            resultBinding?.resultDubSelect?.isVisible = range.size > 1
            updatePillSpacer()
            resultBinding?.resultDubSelect?.setOnClickListener { view ->
                view?.context?.let { ctx ->
                    view.popupMenuNoIconsAndNoStringRes(
                        range
                            .mapNotNull { (text, status) ->
                                Pair(
                                    status.ordinal,
                                    text?.asStringNull(ctx) ?: return@mapNotNull null
                                )
                            }) {
                        viewModel.changeDubStatus(DubStatus.entries[itemId])
                    }
                }
            }
        }

        observe(viewModel.rangeSelections) { range ->
            resultBinding?.resultEpisodeSelect?.isVisible = range.size > 1
            updatePillSpacer()
            resultBinding?.resultEpisodeSelect?.setOnClickListener { view ->
                view?.context?.let { ctx ->
                    val names = range
                        .mapNotNull { (text, r) ->
                            r to (text?.asStringNull(ctx) ?: return@mapNotNull null)
                        }

                    activity?.showDialog(
                        names.map { it.second },
                        names.indexOfFirst { it.second == selectEpisodeRange },
                        ctx.getString(R.string.episodes),
                        false,
                        {}) { itemId ->
                        viewModel.changeRange(names[itemId].first)
                    }
                }
            }
        }

        resultBinding?.resultOverflow?.setOnClickListener { view ->
            val entries = buildList {
                if (resultBinding?.resultEpisodeSelect?.isVisible == true) add("Episodes" to { resultBinding?.resultEpisodeSelect?.performClick() })
                if (resultBinding?.resultDubSelect?.isVisible == true) add("Dub" to { resultBinding?.resultDubSelect?.performClick() })
                if (resultBinding?.resultSortButton?.isVisible == true) add("Sort" to { resultBinding?.resultSortButton?.performClick() })
                if (resultBinding?.resultBatchDownloadButton?.isVisible == true) add("Download all" to { resultBinding?.resultBatchDownloadButton?.performClick() })
            }
            view.popupMenuNoIconsAndNoStringRes(entries.mapIndexed { index, pair -> index to pair.first }) { entries.getOrNull(itemId)?.second?.invoke() }
        }

        observe(viewModel.seasonSelections) { seasonList ->
            // V33: season pills
            bindSeasonChips(seasonList)
            resultBinding?.resultSeasonButton?.setOnClickListener { view ->

                view?.context?.let { ctx ->
                    val names = seasonList
                        .mapNotNull { (text, r) ->
                            r to (text?.asStringNull(ctx) ?: return@mapNotNull null)
                        }

                    activity?.showDialog(
                        names.map { it.second },
                        names.indexOfFirst { it.second == selectSeason },
                        ctx.getString(R.string.season),
                        false,
                        {}) { itemId ->
                        viewModel.changeSeason(names[itemId].first)
                    }


                    //view.popupMenuNoIconsAndNoStringRes(names.mapIndexed { index, (_, name) ->
                    //    index to name
                    //}) {
                    //    viewModel.changeSeason(names[itemId].first)
                    //}
                }
            }
        }
    }

    /**
     * V33: Play row of series pages. viewModel.movie is only filled for movies, so on a series page
     * "Play" starts the last watched episode (if it is in the visible list) or the first episode.
     */
    private fun updateSeriesPlayRow() {
        val binding = resultBinding ?: return
        // movies and other single-video pages are handled by the viewModel.movie observer
        if (viewModel.getCurrentResponse()?.isMovie() == true) return
        if (viewModel.movie.value is Resource.Success) return

        val list =
            (viewModel.episodes.value as? Resource.Success<List<ResultEpisode>>)?.value.orEmpty()
        val resumeEpisode = viewModel.resumeWatching.value?.result
        val playEpisode =
            resumeEpisode?.takeIf { resume -> list.any { it.id == resume.id } } ?: list.firstOrNull()

        binding.resultPlayMovie.isVisible = playEpisode != null
        binding.downloadButton.isGone = true
        if (playEpisode == null) return

        // V35: after watching an episode the Play button becomes Resume for that episode.
        // (V53: it also tells HOW MUCH is left — "Resume · 42m left".)
        if (resumeEpisode != null && playEpisode.id == resumeEpisode.id) {
            val left = viewModel.resumeWatching.value?.progress?.let {
                secondsToReadable((it.maxProgress - it.progress).coerceAtLeast(0), "0 mins")
            }
            binding.resultPlayMovie.text = if (left != null) "${getString(R.string.resume)} · $left left" else getString(R.string.resume)
        } else {
            binding.resultPlayMovie.setText(R.string.kino_play)
        }
        binding.resultPlayMovie.setOnClickListener {
            viewModel.handleAction(EpisodeClickEvent(ACTION_CLICK_DEFAULT, playEpisode))
        }
        binding.resultPlayMovie.setOnLongClickListener {
            viewModel.handleAction(EpisodeClickEvent(ACTION_SHOW_OPTIONS, playEpisode))
            true
        }
    }

    /** V36: keeps a small gap between the episode count and the first visible pill. */
    private fun updatePillSpacer() {
        val binding = resultBinding ?: return
        val anyPill = binding.resultEpisodeSelect.isVisible ||
            binding.resultDubSelect.isVisible ||
            binding.resultSeasonButton.isVisible ||
            binding.resultSortButton.isVisible
        binding.resultPillSpacer.isVisible = anyPill
    }

    /** V33: season pills of the reference design, one chip per season. */
    private fun bindSeasonChips(seasonList: List<Pair<UiText?, Int>>) {
        val binding = resultBinding ?: return
        val group = binding.resultSeasonChips
        val selected = viewModel.selectedSeason.value?.asStringNull(binding.root.context)
        group.removeAllViews()
        for ((text, season) in seasonList) {
            val label = text?.asStringNull(binding.root.context) ?: continue
            val chip = layoutInflater.inflate(R.layout.season_chip, group, false)
                    as? com.google.android.material.chip.Chip ?: continue
            chip.text = label
            chip.isChecked = label == selected
            chip.setOnClickListener { viewModel.changeSeason(season) }
            group.addView(chip)
        }
        binding.resultSeasonChipsScroll.isVisible = seasonList.size > 1
    }

    private fun updateSeasonChipSelection() {
        val binding = resultBinding ?: return
        val selected = viewModel.selectedSeason.value?.asStringNull(binding.root.context) ?: return
        val group = binding.resultSeasonChips
        for (index in 0 until group.childCount) {
            val chip = group.getChildAt(index) as? com.google.android.material.chip.Chip ?: continue
            chip.isChecked = chip.text?.toString() == selected
        }
    }

    private fun resumeAction(
        storedData: ResultFragment.StoredData,
        resume: ResumeWatchingStatus
    ) {
        viewModel.handleAction(
            EpisodeClickEvent(
                storedData.playerAction, //?: ACTION_PLAY_EPISODE_IN_PLAYER,
                resume.result
            )
        )
    }

    override fun onPause() {
        playerHostView?.releaseKeyEventListener()
        super.onPause()
        PanelsChildGestureRegionObserver.Provider.get()
            .addGestureRegionsUpdateListener(gestureRegionsListener)
    }

    private fun setRecommendations(rec: List<SearchResponse>?, validApiName: String?) {
        val isInvalid = rec.isNullOrEmpty()
        val matchAgainst = validApiName ?: rec?.firstOrNull()?.apiName

        recommendationBinding?.apply {
            root.isGone = isInvalid
            root.post {
                rec?.let { list ->
                    (resultRecommendationsList.adapter as? SearchAdapter)?.submitList(list.filter { it.apiName == matchAgainst })
                }
            }
        }

        binding?.apply {
            resultOverlappingPanels.setEndPanelLockState(if (isInvalid) OverlappingPanelsLayout.LockState.CLOSE else OverlappingPanelsLayout.LockState.UNLOCKED)
        }

            rec?.map { it.apiName }?.distinct()?.let { apiNames ->
                // very dirty selection
                recommendationBinding?.resultRecommendationsFilterButton?.apply {
                    isVisible = apiNames.size > 1
                    text = matchAgainst
                    setOnClickListener { _ ->
                        activity?.showBottomDialog(
                            apiNames,
                            apiNames.indexOf(matchAgainst),
                            getString(R.string.home_change_provider_img_des), false, {}
                        ) {
                            setRecommendations(rec, apiNames[it])
                        }
                    }
                }
            } ?: run {
                recommendationBinding?.resultRecommendationsFilterButton?.isVisible = false
            }
    }


}
