package com.lagradost.cloudstream3.ui.player

import android.util.Log
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.APIHolder.unixTime
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.utils.AppContextUtils.html
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

data class Cache(
    val linkCache: MutableSet<ExtractorLink>,
    val subtitleCache: MutableSet<SubtitleData>,
    /** When it was last updated */
    var lastCachedTimestamp: Long = unixTime,
    /** If it has fully loaded */
    var saturated: Boolean,
    /** V64: the companion fan-out (other providers' links for this
     *  same title) has already started for this episode */
    var companionStarted: Boolean = false,
)

class RepoLinkGenerator(
    episodes: List<ResultEpisode>,
    val page: LoadResponse? = null,
) : VideoGenerator<ResultEpisode>(episodes) {
    companion object {
        const val TAG = "RepoLink"
        val cache: HashMap<Pair<String, Int>, Cache> = hashMapOf()

        private val requestScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val inflightRequests = ConcurrentHashMap<Pair<String, Int>, Deferred<Unit>>()
        private val linkListeners = ConcurrentHashMap<Pair<String, Int>, CopyOnWriteArrayList<(ExtractorLink) -> Unit>>()
        private val subtitleListeners = ConcurrentHashMap<Pair<String, Int>, CopyOnWriteArrayList<(SubtitleData) -> Unit>>()

        /** Shares links resolved by the result/download screen with playback. */
        fun seedPlaybackCache(apiName: String, episodeId: Int?, links: List<ExtractorLink>) {
            if (episodeId == null || links.isEmpty()) return
            val entry = synchronized(cache) {
                cache[apiName to episodeId] ?: Cache(mutableSetOf(), mutableSetOf(), unixTime, false)
                    .also { cache[apiName to episodeId] = it }
            }
            synchronized(entry) {
                entry.linkCache.addAll(links)
                entry.saturated = entry.linkCache.isNotEmpty()
                entry.lastCachedTimestamp = unixTime
            }
        }

        /** Returns a snapshot for the download cache after a shared request completes. */
        fun getCachedLinks(apiName: String, episodeId: Int): List<ExtractorLink> =
            synchronized(cache) { cache[apiName to episodeId]?.let { synchronized(it) { it.linkCache.toList() } } }
                ?: emptyList()

        /** Start one provider request, or attach to the request already resolving this episode. */
        fun beginOrAttachLinkRequest(
            apiName: String,
            episodeId: Int,
            data: String,
            api: MainAPI,
        ): Deferred<Unit> {
            val key = apiName to episodeId
            inflightRequests[key]?.let { return it }

            val candidate = requestScope.async(start = CoroutineStart.LAZY) {
                val entry = synchronized(cache) {
                    cache[key] ?: Cache(mutableSetOf(), mutableSetOf(), unixTime, false)
                        .also { cache[key] = it }
                }
                try {
                    Log.d(TAG, "Starting shared link request for $key")
                    APIRepository(api).loadLinks(
                        data = data,
                        isCasting = false,
                        subtitleCallback = { subtitleFile: SubtitleFile ->
                            val subtitle = PlayerSubtitleHelper.getSubtitleData(subtitleFile)
                            synchronized(entry) {
                                if (entry.subtitleCache.add(subtitle)) {
                                    entry.lastCachedTimestamp = unixTime
                                    subtitleListeners[key]?.forEach { it(subtitle) }
                                }
                            }
                        },
                        callback = { link ->
                            if (link.url.isBlank()) return@loadLinks
                            synchronized(entry) {
                                if (entry.linkCache.add(link)) {
                                    entry.lastCachedTimestamp = unixTime
                                    linkListeners[key]?.forEach { it(link) }
                                }
                            }
                        },
                    )
                    synchronized(entry) {
                        entry.saturated = entry.linkCache.isNotEmpty()
                        entry.lastCachedTimestamp = unixTime
                    }
                    Log.d(TAG, "Shared link request completed for $key with ${entry.linkCache.size} links")
                } catch (error: Exception) {
                    Log.d(TAG, "Shared link request failed for $key", error)
                } finally {
                    inflightRequests.remove(key)
                }
                Unit
            }
            val existing = inflightRequests.putIfAbsent(key, candidate)
            if (existing != null) {
                candidate.cancel()
                return existing
            }
            candidate.start()
            return candidate
        }

        fun hasInflightRequest(apiName: String, episodeId: Int): Boolean =
            inflightRequests.containsKey(apiName to episodeId)

        private fun addLinkListener(key: Pair<String, Int>, listener: (ExtractorLink) -> Unit) {
            linkListeners.getOrPut(key) { CopyOnWriteArrayList() }.add(listener)
        }

        private fun removeLinkListener(key: Pair<String, Int>, listener: (ExtractorLink) -> Unit) {
            linkListeners[key]?.let { listeners ->
                listeners.remove(listener)
                if (listeners.isEmpty()) linkListeners.remove(key, listeners)
            }
        }

        private fun addSubtitleListener(key: Pair<String, Int>, listener: (SubtitleData) -> Unit) {
            subtitleListeners.getOrPut(key) { CopyOnWriteArrayList() }.add(listener)
        }

        private fun removeSubtitleListener(key: Pair<String, Int>, listener: (SubtitleData) -> Unit) {
            subtitleListeners[key]?.let { listeners ->
                listeners.remove(listener)
                if (listeners.isEmpty()) subtitleListeners.remove(key, listeners)
            }
        }

        /**
         * V64: listeners that stay subscribed AFTER generateLinks
         * returns, so late companion links keep flowing into the player
         * while the user is already watching (the track sheet's source
         * list grows live).
         */
        private val persistentLinkListeners = ConcurrentHashMap<Pair<String, Int>, CopyOnWriteArrayList<(ExtractorLink) -> Unit>>()

        fun subscribeLinks(key: Pair<String, Int>, listener: (ExtractorLink) -> Unit) {
            persistentLinkListeners.getOrPut(key) { CopyOnWriteArrayList() }.add(listener)
        }

        fun unsubscribeLinks(key: Pair<String, Int>, listener: (ExtractorLink) -> Unit) {
            persistentLinkListeners[key]?.let { listeners ->
                listeners.remove(listener)
                if (listeners.isEmpty()) persistentLinkListeners.remove(key, listeners)
            }
        }

        /** V64.1: per-episode report of what the companion merge found,
         *  shown in the track sheet under the source rows. */
        private val companionReports = ConcurrentHashMap<Pair<String, Int>, CopyOnWriteArrayList<String>>()

        fun companionReport(key: Pair<String, Int>): List<String> =
            companionReports[key]?.toList() ?: emptyList()

        /** V64: when the main provider comes back EMPTY, hold the loading
         *  screen open this long while the companion providers answer. */
        private const val COMPANION_WAIT_WHEN_EMPTY_MS = 12_000L

        private val inflightCompanionRequests = ConcurrentHashMap<Pair<String, Int>, Deferred<Unit>>()

        /**
         * V64: search every other enabled provider for this same title
         * (CompanionLinkLoader) and publish their links as extra sources —
         * at most once per episode key. Fire-and-forget: generateLinks
         * only AWAITS the result when the main provider returned nothing.
         */
        private fun beginCompanionRequestIfNeeded(
            key: Pair<String, Int>,
            page: LoadResponse?,
            episode: ResultEpisode,
        ): Deferred<Unit>? {
            if (page == null) return null
            val entry = synchronized(cache) {
                cache[key] ?: Cache(mutableSetOf(), mutableSetOf(), unixTime, false)
                    .also { cache[key] = it }
            }
            synchronized(entry) {
                if (entry.companionStarted) return inflightCompanionRequests[key]
                entry.companionStarted = true
            }
            companionReports[key] = CopyOnWriteArrayList()
            val candidate = requestScope.async(start = CoroutineStart.LAZY) {
                try {
                    Log.d(TAG, "Starting companion providers for $key")
                    CompanionLinkLoader.load(
                        mainApiName = episode.apiName,
                        page = page,
                        episode = episode,
                        onReport = { line ->
                            companionReports.getOrPut(key) { CopyOnWriteArrayList() }.add(line)
                            Log.d(TAG, line)
                        },
                    ) { link ->
                        val target = synchronized(cache) { cache[key] } ?: return@load
                        synchronized(target) {
                            if (target.linkCache.any { it.url == link.url }) return@load
                            if (target.linkCache.add(link)) {
                                target.lastCachedTimestamp = unixTime
                                linkListeners[key]?.forEach { it(link) }
                                persistentLinkListeners[key]?.forEach { it(link) }
                            }
                        }
                    }
                    Log.d(TAG, "Companion providers finished for $key")
                } catch (error: Exception) {
                    Log.d(TAG, "Companion providers failed for $key", error)
                } finally {
                    inflightCompanionRequests.remove(key)
                }
                Unit
            }
            val existing = inflightCompanionRequests.putIfAbsent(key, candidate)
            if (existing != null) {
                candidate.cancel()
                return existing
            }
            candidate.start()
            return candidate
        }
    }

    override val hasCache = true
    override val canSkipLoading = true
    override fun getId(index: Int): Int? = videos.getOrNull(index)?.id

    @Throws
    override suspend fun generateLinks(
        clearCache: Boolean,
        sourceTypes: Set<ExtractorLinkType>,
        callback: (Pair<ExtractorLink?, ExtractorUri?>) -> Unit,
        subtitleCallback: (SubtitleData) -> Unit,
        offset: Int,
        isCasting: Boolean,
    ): Boolean {
        val current = videos.getOrNull(offset) ?: return false
        val currentApi = getApiFromNameNull(current.apiName) ?: return false
        val key = current.apiName to current.id
        val currentCache = synchronized(cache) {
            cache[key] ?: Cache(mutableSetOf(), mutableSetOf(), unixTime, false).also { cache[key] = it }
        }
        val deliveredLinkUrls = ConcurrentHashMap.newKeySet<String>()
        val deliveredSubtitleUrls = ConcurrentHashMap.newKeySet<String>()
        fun deliverLink(link: ExtractorLink) {
            if (sourceTypes.contains(link.type) && deliveredLinkUrls.add(link.url)) callback(link to null)
        }
        fun deliverSubtitle(subtitle: SubtitleData) {
            if (deliveredSubtitleUrls.add(subtitle.url)) subtitleCallback(subtitle)
        }

        synchronized(currentCache) {
            val outdated = unixTime - currentCache.lastCachedTimestamp > 60 * 20
            if (outdated || clearCache) {
                currentCache.linkCache.clear()
                currentCache.subtitleCache.clear()
                currentCache.saturated = false
                // V64: a forced clear re-enables the companion fan-out.
                currentCache.companionStarted = false
            }
            currentCache.linkCache.forEach { link ->
                deliverLink(link)
            }
            currentCache.subtitleCache.forEach { deliverSubtitle(it) }
            if (currentCache.saturated && !clearCache) {
                // V64: this cache was seeded by the details screen, so
                // the main provider will not be re-requested — kick the
                // companion providers anyway so their links still reach
                // the player through the persistent subscription.
                beginCompanionRequestIfNeeded(key, page, current)
                return true
            }
        }

        val linkListener: (ExtractorLink) -> Unit = ::deliverLink
        val subtitleListener: (SubtitleData) -> Unit = ::deliverSubtitle
        addLinkListener(key, linkListener)
        addSubtitleListener(key, subtitleListener)
        try {
            // Replay anything delivered between the initial snapshot and listener registration.
            synchronized(currentCache) {
                currentCache.linkCache.forEach { link ->
                    deliverLink(link)
                }
                currentCache.subtitleCache.forEach { deliverSubtitle(it) }
            }
            val mainRequest = beginOrAttachLinkRequest(current.apiName, current.id, current.data, currentApi)
            // V64: search the other enabled providers beside the main one.
            val companionRequest = beginCompanionRequestIfNeeded(key, page, current)
            mainRequest.await()
            val mainLinkCount = synchronized(currentCache) { currentCache.linkCache.size }
            if (mainLinkCount == 0) {
                // V64: the main provider found nothing — wait for the
                // other providers before the player declares "no links
                // found". Their links stream in as they arrive.
                companionRequest?.let { request ->
                    withTimeoutOrNull(COMPANION_WAIT_WHEN_EMPTY_MS) { request.await() }
                }
                Log.d(TAG, "Main provider empty for $key; after companions: ${synchronized(currentCache) { currentCache.linkCache.size }} links")
            }
            synchronized(currentCache) {
                // V64: companions may have delivered when the main was
                // empty — saturated means "this episode HAS links".
                currentCache.saturated = currentCache.linkCache.isNotEmpty()
                currentCache.lastCachedTimestamp = unixTime
                currentCache.linkCache.forEach(::deliverLink)
                return currentCache.saturated
            }
        } finally {
            removeLinkListener(key, linkListener)
            removeSubtitleListener(key, subtitleListener)
        }
    }
}
