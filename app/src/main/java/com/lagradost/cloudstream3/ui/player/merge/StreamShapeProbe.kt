package com.lagradost.cloudstream3.ui.player.merge

import android.util.Log
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * V68: what a link's HLS master playlist actually contains — the shape
 * the labels and the ranking use. Cached per URL for the session.
 * V70: probeTop() was never called anywhere — the cache stayed empty,
 * every label read "unknown-language fallback". The sheet now probes the top
 * links on open (see SmartMergeManager.warmShapes) and the late
 * refresh pass corrects the labels.
 */
data class StreamShape(
    val variants: Int,
    val maxHeight: Int,
    val minHeight: Int,
    val audioLanguages: List<String>,
    val kind: Kind,
) {
    enum class Kind { ADAPTIVE, FIXED, DIRECT, BROKEN }
}

object StreamShapeProbe {
    private const val TAG = "KinoMerge"
    private const val PROBE_TIMEOUT_MS = 5_000L
    private const val MAX_CACHE = 60
    private val cache = ConcurrentHashMap<String, StreamShape>()

    /** ISO tag / NAME -> display name for the common Indian + world languages. */
    private val isoNames = mapOf(
        "hi" to "Hindi", "hin" to "Hindi", "hindi" to "Hindi",
        "ta" to "Tamil", "tam" to "Tamil", "tamil" to "Tamil",
        "te" to "Telugu", "tel" to "Telugu", "telugu" to "Telugu",
        "ml" to "Malayalam", "mal" to "Malayalam", "malayalam" to "Malayalam",
        "kn" to "Kannada", "kan" to "Kannada", "kannada" to "Kannada",
        "bn" to "Bengali", "ben" to "Bengali", "bengali" to "Bengali",
        "mr" to "Marathi", "marathi" to "Marathi",
        "pa" to "Punjabi", "pan" to "Punjabi", "punjabi" to "Punjabi",
        "en" to "English", "eng" to "English", "english" to "English",
        "ja" to "Japanese", "jpn" to "Japanese", "japanese" to "Japanese",
        "ko" to "Korean", "kor" to "Korean", "korean" to "Korean",
        "ur" to "Urdu", "urd" to "Urdu", "urdu" to "Urdu",
        "multi" to "Multi audio",
    )

    fun displayNameForLanguage(raw: String): String? {
        val tag = raw.trim().lowercase()
        return isoNames[tag] ?: isoNames[tag.substringBefore('-')]
    }

    /** The shape of a link, or null while unknown (probe pending/failed). */
    fun shapeOf(url: String?): StreamShape? =
        url?.let { cache[it] }

    suspend fun probe(link: ExtractorLink): StreamShape? = withContext(Dispatchers.IO) {
        if (link.type != ExtractorLinkType.M3U8) {
            val direct = StreamShape(0, 0, 0, emptyList(), StreamShape.Kind.DIRECT)
            cache[link.url] = direct
            return@withContext direct
        }
        cache[link.url]?.let { return@withContext it }
        try {
            withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                // QualityProbe.requestHeaders is private — build the headers
                // here the same way (link.headers + UA + referer).
                val headers = buildMap {
                    putAll(link.headers)
                    put("User-Agent", link.headers["User-Agent"] ?: com.lagradost.cloudstream3.USER_AGENT)
                    if (link.referer.isNotBlank()) put("Referer", link.referer)
                }
                val text = com.lagradost.cloudstream3.app.get(link.url, headers = headers, allowRedirects = true).text
                if (!text.startsWith("#EXTM3U")) {
                    StreamShape(0, 0, 0, emptyList(), StreamShape.Kind.BROKEN)
                } else {
                    val variantLines = Regex("""#EXT-X-STREAM-INF[^\r\n]*""").findAll(text).count()
                    val heights = Regex("""RESOLUTION=(\d+)x(\d+)""", RegexOption.IGNORE_CASE)
                        .findAll(text).map { it.groupValues[2].toIntOrNull() ?: 0 }.filter { it > 0 }.toList()
                    val languages = Regex("""#EXT-X-MEDIA:TYPE=AUDIO[^\r\n]*""", RegexOption.IGNORE_CASE)
                        .findAll(text)
                        .mapNotNull { line ->
                            val tag = Regex("""LANGUAGE="([^"]+)"""", RegexOption.IGNORE_CASE)
                                .find(line.value)?.groupValues?.get(1)?.trim()
                            val name = Regex("""NAME="([^"]+)"""", RegexOption.IGNORE_CASE)
                                .find(line.value)?.groupValues?.get(1)?.trim()
                            (tag?.let { displayNameForLanguage(it) })
                                ?: (name?.let { displayNameForLanguage(it) })
                        }.distinct().toList()
                    val kind = if (variantLines >= 2) StreamShape.Kind.ADAPTIVE
                    else if (variantLines == 1) StreamShape.Kind.FIXED
                    else StreamShape.Kind.DIRECT
                    StreamShape(variantLines, heights.maxOrNull() ?: 0, heights.minOrNull() ?: 0, languages, kind)
                }
            }?.also { cache[link.url] = it; trim() } ?: run {
                Log.d(TAG, "probe timeout: ${link.url.take(80)}")
                null
            }
        } catch (e: Exception) {
            Log.d(TAG, "probe failed: ${e.message}")
            null
        }
    }

    /**
     * V68: the top N links' shapes, probed in parallel. Callers re-sort
     * as results arrive and NEVER wait for every probe before showing.
     */
    suspend fun probeTop(links: List<ExtractorLink>, n: Int = 10): Map<String, StreamShape> = kotlinx.coroutines.coroutineScope {
        val top = links.take(n)
        val deferreds = top.map { link ->
            async { link.url to probe(link) }
        }
        val results = deferreds.map { it.await() }.toMap().filterValuesNotNull()
        Log.i(TAG, "probeTop: ${results.size}/${top.size} shapes known")
        results
    }

    private fun <T> Map<T, StreamShape?>.filterValuesNotNull(): Map<T, StreamShape> =
        filterValues { it != null }.mapValues { it.value!! }

    private fun trim() {
        while (cache.size > MAX_CACHE) {
            cache.remove(cache.keys.first())
        }
    }
}
