package com.lagradost.cloudstream3.utils

import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import android.util.Xml
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream3.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A quality discovered from the media stream rather than from an extractor link name. */
/** V63: height token in a variant URL — ".../480p/index.m3u8", "..._720p.m3u8". */
fun variantUrlHeight(url: String): Int? =
    Regex("(?:^|[^0-9p])(2160|1440|1080|720|480|360|240|144)p(?:[^0-9]|$)", RegexOption.IGNORE_CASE)
        .find(url)?.groupValues?.get(1)?.toIntOrNull()

data class ProbedQuality(
    val width: Int,
    val height: Int,
    val bandwidth: Int?,
    val variantUrl: String,
    val label: String,
    val estimatedSizeBytes: Long? = null,
    val selectionKey: String,
    // V88: the tier measured from the stream's OWN video frames (for a
    // stream whose playlist declares no resolution) — e.g. "1080p".
    val measuredLabel: String? = null,
)

fun heightToQualityLabel(height: Int): String = qualityLabel(0, height)

/** V38: scope (2.39:1) movies carry anamorphic rungs — a 1080p encode is 1920x800,
 *  a 480p encode 854x360. Height-only bucketing called the 1080p rung "720p HD".
 *  Label by width when it is known; width is the encode's real tier. */
fun qualityLabel(width: Int, height: Int): String {
    val tier = when {
        width >= 3840 || height >= 2160 -> 2160
        width >= 2560 || height >= 1440 -> 1440
        width >= 1920 || height >= 1080 -> 1080
        width >= 1280 || height >= 720 -> 720
        width >= 854 || height >= 480 -> 480
        width >= 640 || height >= 360 -> 360
        width > 0 || height > 0 -> 240
        else -> return "Unknown"
    }
    return when (tier) {
        2160 -> "2160p 4K"
        1440 -> "1440p QHD"
        1080 -> "1080p Full HD"
        720 -> "720p HD"
        480 -> "480p SD"
        360 -> "360p"
        else -> "240p"
    }
}

fun heightToQualitiesInt(height: Int): Int = when {
    height >= 2160 -> Qualities.P2160.value
    height >= 1440 -> Qualities.P1440.value
    height >= 1080 -> Qualities.P1080.value
    height >= 720 -> Qualities.P720.value
    height >= 480 -> Qualities.P480.value
    else -> Qualities.Unknown.value
}

fun calculateEstimatedSize(
    videoBandwidth: Long?,
    audioBandwidth: Long = 0,
    durationSeconds: Double?,
    hasSeparateAudio: Boolean = false,
    videoBandwidthIsAverage: Boolean = false,
): Long? {
    if (videoBandwidth == null || durationSeconds == null || durationSeconds <= 0.0) return null

    val effectiveAudioBandwidth = if (hasSeparateAudio) audioBandwidth.coerceAtLeast(0) else 0L
    val effectiveVideoBandwidth = if (videoBandwidthIsAverage) videoBandwidth else videoBandwidth / 2L
    val totalBandwidth = effectiveVideoBandwidth + effectiveAudioBandwidth
    val estimatedBytes = (totalBandwidth.toDouble() * durationSeconds / 8.0).toLong()
    Log.e("SIZE_FINAL", "calculateEstimatedSize: videoBandwidth=$videoBandwidth isAverage=$videoBandwidthIsAverage audioBandwidth=$effectiveAudioBandwidth durationSeconds=$durationSeconds estimatedBytes=$estimatedBytes formatted=${formatFileSize(estimatedBytes)}")
    return estimatedBytes
}

/** Returns (AVERAGE-BANDWIDTH, BANDWIDTH) from an HLS stream declaration. */
fun parseHlsBandwidth(line: String): Pair<Long?, Long?> {
    val averageBandwidth = Regex("""AVERAGE-BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
        .find(line)?.groupValues?.get(1)?.toLongOrNull()
    val peakBandwidth = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
        .find(line)?.groupValues?.get(1)?.toLongOrNull()
    return averageBandwidth to peakBandwidth
}

/** Returns the highest declared audio rendition bandwidth in an HLS master playlist. */
fun parseHlsAudioBandwidth(playlist: String): Long? {
    // Stop at the end of the #EXT-X-MEDIA line; the previous character class
    // could cross a newline and capture a video variant's BANDWIDTH.
    val audioMediaRegex = Regex(
        """#EXT-X-MEDIA:TYPE=AUDIO[^>\r\n]*?BANDWIDTH=(\d+)""",
        RegexOption.IGNORE_CASE,
    )
    return audioMediaRegex.findAll(playlist)
        .mapNotNull { it.groupValues[1].toLongOrNull() }
        .maxOrNull()
}

fun parseHlsDuration(mediaPlaylist: String): Double = mediaPlaylist.lineSequence()
    .filter { it.startsWith("#EXTINF:", ignoreCase = true) }
    .sumOf { it.substringAfter(":").substringBefore(",").toDoubleOrNull() ?: 0.0 }

/** Classifies the transport represented by a link, using URL evidence before extractor metadata. */
fun getActualLinkType(link: ExtractorLink): String {
    val url = link.url.lowercase(Locale.US)
    return when {
        // URL extensions are the strongest evidence and must win over host heuristics.
        url.contains(".m3u8") -> "HLS"
        url.contains(".mpd") -> "DASH"
        url.contains(".mkv") -> "DIRECT_MKV"
        url.contains(".mp4") -> "DIRECT_MP4"
        url.contains(".webm") -> "DIRECT_WEBM"
        url.contains("cloudflarestorage.com") ||
            url.contains("x-amz-signature") ||
            url.contains("x-amz-credential") -> "DIRECT_FILE"
        link.type == ExtractorLinkType.M3U8 -> "HLS"
        link.type == ExtractorLinkType.DASH -> "DASH"
        else -> "DIRECT_FILE"
    }
}

fun isDirectFileLink(link: ExtractorLink): Boolean = getActualLinkType(link).startsWith("DIRECT_")

fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
    bytes >= 1_000 -> String.format(Locale.US, "%.1f KB", bytes / 1_000.0)
    else -> "$bytes B"
}
private fun resolve(base: String, child: String): String = runCatching { URI(base).resolve(child).toString() }.getOrDefault(child)

/** Exact byte total for byte-range addressed HLS media, including an init MAP range. */
fun parseByteRangeTotal(playlist: String): Long? {
    val segmentLengths = Regex("""#EXT-X-BYTERANGE:(\d+)""", RegexOption.IGNORE_CASE)
        .findAll(playlist).mapNotNull { it.groupValues[1].toLongOrNull() }
    val mapLengths = Regex("""#EXT-X-MAP:[^\r\n]*?BYTERANGE="(\d+)@"""", RegexOption.IGNORE_CASE)
        .findAll(playlist).mapNotNull { it.groupValues[1].toLongOrNull() }
    return (segmentLengths + mapLengths).toList().takeIf { it.isNotEmpty() }?.sum()?.takeIf { it > 0L }
}

private fun parseHlsAudioRenditionUris(master: String, baseUrl: String): List<String> =
    Regex("""#EXT-X-MEDIA:TYPE=AUDIO[^\r\n]*""", RegexOption.IGNORE_CASE).findAll(master)
        .mapNotNull { line ->
            val bandwidth = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE).find(line.value)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val uri = Regex("""URI="([^"]+)""", RegexOption.IGNORE_CASE).find(line.value)?.groupValues?.get(1) ?: return@mapNotNull null
            bandwidth to resolve(baseUrl, uri)
        }.sortedByDescending { it.first }.map { it.second }.toList()

object QualityProbe {
    private const val TAG = "QualityProbe"
    // KDesa movie manifests can be slow, especially for dubbed links.
    private const val PROBE_TIMEOUT_MS = 20_000L
    private data class CachedProbe(val at: Long, val qualities: List<ProbedQuality>)
    private const val PROBE_CACHE_TTL_MS = 10 * 60_000L
// V88: the real-size sniff reads at most this many bytes of the init
// segment and of the first media segment, and probes at most this many
// packets before giving up.
private const val SNIFF_INIT_CAP_BYTES = 512 * 1024
private const val SNIFF_SEGMENT_CAP_BYTES = 768 * 1024
private const val SNIFF_PACKET_PROBES = 30
// V89: variants the manifest describes only by BANDWIDTH are measured
// from their own video frames — at most this many, in parallel, inside
// the time the probe has left minus a safety margin (never less than the
// minimum, so a slow playlist fetch still leaves the frames a chance).
private const val UNMEASURED_VARIANT_CAP = 6
private const val UNMEASURED_MARGIN_MS = 2_000L
private const val UNMEASURED_MIN_BUDGET_MS = 2_000L
    // V92: a bandwidth-only variant whose real size could not be
    // frame-measured gets its height ESTIMATED from its declared
    // bandwidth, so the sheet still lists every tier the stream has
    // (Raj: "some languages still show only 1080p, but this never
    // happens with anime"). Anime manifests declare RESOLUTION= on
    // every variant, so this path never runs for them; the
    // bandwidth-only manifests that some live-action languages serve
    // now resolve to real tiers instead of collapsing to one row.
    // The ladder is the standard HLS encoding bandwidth-to-height
    // mapping (peak bandwidth, bits per second).
    private fun estimateHeightFromBandwidth(bandwidth: Int): Int = when {
        bandwidth >= 15_000_000 -> 2160
        bandwidth >= 8_000_000 -> 1440
        bandwidth >= 4_000_000 -> 1080
        bandwidth >= 2_000_000 -> 720
        bandwidth >= 800_000 -> 480
        bandwidth > 0 -> 360
        else -> 0
    }
    private val sessionCache = ConcurrentHashMap<String, List<ProbedQuality>>()
    private val probeResultCache = ConcurrentHashMap<String, CachedProbe>()
    private val sizeCache = ConcurrentHashMap<String, Long>()

    // V38: instant bandwidth estimates live separately so the sampler always
    // re-measures instead of returning a rough estimate as final.
    private val estimateCache = ConcurrentHashMap<String, Long>()
    private val playlistTextCache = ConcurrentHashMap<String, String>()
    private val hlsHeadSemaphore = Semaphore(32)

    suspend fun probeVideoQualities(link: ExtractorLink): List<ProbedQuality> = withContext(Dispatchers.IO) {
        sessionCache[link.url]?.let {
            val usable = it.any { quality -> quality.height > 0 || !quality.measuredLabel.isNullOrBlank() }
            if (usable) {
                Log.d(TAG, "Using cached qualities for ${link.url.take(120)}")
                return@withContext it
            }
            Log.d(TAG, "probe cached-miss-empty url=${runCatching { URI(link.url).host }.getOrDefault("")}")
        }
        logLink(link)
        val qualities = try {
            withTimeout(PROBE_TIMEOUT_MS) {
                when {
                    getActualLinkType(link) == "HLS" -> probeHlsQualities(link)
                    getActualLinkType(link) == "DASH" -> probeDashQualities(link)
                    getActualLinkType(link).startsWith("DIRECT_") -> probeProgressiveSafe(link)
                    link.url.contains("manifest", true) || link.url.contains("playlist", true) -> {
                        runCatching { probeHlsQualities(link) }
                            .getOrElse { runCatching { probeDashQualities(link) }.getOrElse { probeProgressiveSafe(link) } }
                    }
                    else -> {
                        runCatching { probeHlsQualities(link) }
                            .getOrElse {
                                runCatching { probeDashQualities(link) }
                                    .getOrElse { probeProgressiveSafe(link) }
                            }
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Probe timed out after ${PROBE_TIMEOUT_MS}ms; using immediate fallback for ${link.url.take(120)}")
            fallback(link)
        } catch (e: Exception) {
            Log.e(TAG, "Probe failed for ${link.url.take(120)}; using fallback", e)
            fallback(link)
        }
        // V90: only a REAL result is remembered (Raj: "we tried multiple
        // times but it's still same"). A probe that timed out or failed
        // returns the "Auto (best available)" fallback row, and that
        // fallback used to be cached for the whole app session — one slow
        // moment fixed every later open of this title's sheet to
        // "Auto (best available) · size unavailable", however often it was
        // reopened. A fallback result is no longer stored: the next open
        // probes again.
        if (qualities.none { it.selectionKey.startsWith("fallback-") }) {
            sessionCache[link.url] = qualities
        }
        qualities
    }

    // V56: the ISO tags the manifests carry -> the names users read.
    private val isoTagNames = mapOf(
        "hin" to "Hindi", "tam" to "Tamil", "tel" to "Telugu", "mal" to "Malayalam",
        "kan" to "Kannada", "ben" to "Bengali", "mar" to "Marathi", "guj" to "Gujarati",
        "pan" to "Punjabi", "urd" to "Urdu", "eng" to "English", "ara" to "Arabic",
        "fre" to "French", "fra" to "French", "ger" to "German", "deu" to "German",
        "spa" to "Spanish", "jpn" to "Japanese", "kor" to "Korean", "chi" to "Chinese",
        "zho" to "Chinese", "rus" to "Russian", "ita" to "Italian", "por" to "Portuguese",
        "tur" to "Turkish", "tha" to "Thai", "ind" to "Indonesian",
    )
    private val audioLanguageCache = ConcurrentHashMap<String, List<String>>()

    // V57: the language words the manifests really use. A track NAME is
    // "Hindi Stereo MP4A-LATM" — the tab must read "Hindi", not carry the
    // channels and codec along.
    private val manifestLanguageWords = listOf(
        "original", "hindi", "english", "telugu", "tamil", "malayalam", "kannada",
        "bengali", "marathi", "gujarati", "punjabi", "urdu", "arabic", "french",
        "german", "spanish", "japanese", "korean", "chinese", "russian", "italian",
        "portuguese", "turkish", "thai", "indonesian",
    )

    /**
     * V57: a manifest audio-track NAME ("Hindi Stereo MP4A-LATM",
     * "Tamil. Stereo MPAA-I ATM") -> just the language ("Hindi",
     * "Tamil"). The first word is the language on these manifests; any
     * other word still sheds the channel/codec junk that follows it.
     */
    private fun cleanAudioTrackLanguage(name: String): String? {
        val cleaned = name.trim()
        val firstWord = cleaned.split(Regex("""[\s.,·:;()\[\]/-]+""")).firstOrNull { it.isNotBlank() }
        val firstLower = firstWord?.lowercase()
        if (firstLower == null || firstLower == "auto" || firstLower == "und") return null
        if (firstLower in setOf("stereo", "mono", "surround", "aac", "mp4a", "mpaa", "track", "audio")) return null
        if (firstLower in manifestLanguageWords) {
            return firstLower.replaceFirstChar { it.uppercaseChar() }
        }
        // the language word can sit deeper in the track name
        manifestLanguageWords.firstOrNull { word ->
            Regex("""\b$word\b""", RegexOption.IGNORE_CASE).containsMatchIn(cleaned)
        }?.let { return it.replaceFirstChar { it.uppercaseChar() } }
        // unknown language: cut before the channel/codec junk that follows
        val junk = Regex(
            """\s+(?:stereo|mono|surround|5\.1|7\.1|2\.0|aac|mp4a|mpaa|latm|atm|ac-?3|e-?ac-?3|audio|track)\b""",
            RegexOption.IGNORE_CASE
        )
        junk.find(cleaned)?.let { return cleaned.take(it.range.first).trim(' ', '.', ',', '·', '-', ':', ';') }
        return cleaned.takeIf { it.isNotBlank() }
    }

    /**
     * V56: the languages a multi-audio stream (KDesa's Vexon link)
     * really carries, read from its HLS master playlist's audio tracks
     * (#EXT-X-MEDIA:TYPE=AUDIO LANGUAGE="hin" NAME="Hindi"). The master
     * text is usually already in playlistTextCache from the quality
     * probe; otherwise it is fetched once with the link's own headers.
     * Returns empty for non-HLS links, fetch failures and single-audio
     * streams — callers then keep their old labelling.
     */
    suspend fun probeAudioLanguages(link: ExtractorLink): List<String> = withContext(Dispatchers.IO) {
        audioLanguageCache[link.url]?.let { return@withContext it }
        val languages = try {
            withTimeout(PROBE_TIMEOUT_MS) {
                if (getActualLinkType(link) != "HLS") return@withTimeout emptyList<String>()
                val headers = requestHeaders(link)
                val content = playlistTextCache[link.url]
                    ?: runCatching { app.get(link.url, headers = headers, allowRedirects = true).text }.getOrNull()
                    ?: return@withTimeout emptyList<String>()
                Regex("""#EXT-X-MEDIA:TYPE=AUDIO[^\r\n]*""", RegexOption.IGNORE_CASE)
                    .findAll(content)
                    .mapNotNull { line ->
                        val tag = Regex("""LANGUAGE="([^"]+)"""", RegexOption.IGNORE_CASE)
                            .find(line.value)?.groupValues?.get(1)?.trim()?.lowercase()
                        val name = Regex("""NAME="([^"]+)"""", RegexOption.IGNORE_CASE)
                            .find(line.value)?.groupValues?.get(1)?.trim()
                        val byTag = tag?.let {
                            isoTagNames[it] ?: SubtitleHelper.fromTagToEnglishLanguageName(it)
                        }
                        // V57: "Hindi Stereo MP4A-LATM" must read "Hindi".
                        val byName = name?.let { cleanAudioTrackLanguage(it) }
                        byTag ?: byName
                    }
                    .distinct()
                    .toList()
            }
        } catch (e: Exception) {
            Log.e(TAG, "probeAudioLanguages failed for ${link.url.take(120)}: ${e.message}")
            emptyList()
        }
        // V90: an empty answer (the playlist could not be read, or the probe
        // timed out) is NOT remembered — only a real language list is. An
        // empty list used to be cached for the whole session, so one failed
        // read left the sheet with its lone "Original" chip however often
        // it was reopened (Raj: "in some movie it doesn't even show all
        // available languages").
        if (languages.isNotEmpty()) {
            audioLanguageCache[link.url] = languages
        }
        languages
    }

    private fun logLink(link: ExtractorLink) {
        val url = link.url.lowercase(Locale.US)
        Log.e(TAG, "═════════════════════════════")
        Log.e(TAG, "LINK_DEBUG name=${link.name}")
        Log.e(TAG, "LINK_DEBUG type=${link.type}, actualType=${getActualLinkType(link)}, source=${link.source}")
        Log.e(TAG, "URL: ${link.url}")
        Log.e(TAG, "LINK_DEBUG contains .mpd=${url.contains(".mpd")}, .m3u8=${url.contains(".m3u8")}, .mkv=${url.contains(".mkv")}, cloudflarestorage=${url.contains("cloudflarestorage.com")}, x-amz-signature=${url.contains("x-amz-signature")}")
        Log.e(TAG, "Headers: ${link.headers}")
        Log.e(TAG, "Referer: ${link.referer}")
        Log.e(TAG, "═════════════════════════════")
    }

    private suspend fun probeHlsQualities(link: ExtractorLink): List<ProbedQuality> {
        // V89: the clock the variant measurement at the end budgets from
        val probeStartedAt = System.currentTimeMillis()
        val headers = requestHeaders(link)
        val response = app.get(link.url, headers = headers, allowRedirects = true)
        val contentType = response.headers["Content-Type"].orEmpty()
        Log.e(TAG, "Probe response: code=${response.code}, contentType=$contentType, finalUrl=${response.url}")
        if (!contentType.contains("mpegurl", true) && !contentType.contains("xml", true) && !contentType.contains("text", true)) {
            Log.w(TAG, "Response is not a playlist content type: $contentType")
            return probeProgressiveSafe(link)
        }
        val content = response.text
        playlistTextCache[link.url] = content
        playlistTextCache[response.url] = content
        Log.e(TAG, "content first200=${content.take(200)}")

        if (content.contains("<MPD", true) || content.contains("<?xml", true) && content.contains("MPD", true)) {
            Log.w(TAG, "Response is DASH despite HLS/unknown link metadata; switching parser")
            return parseDashQualities(link, content)
        }
        if (!content.contains("#EXTM3U", true)) {
            throw IllegalArgumentException("Response is not an HLS playlist")
        }

        val lines = content.lines()
        val audioBandwidth = parseHlsAudioBandwidth(content)
            ?: if (content.contains("#EXT-X-MEDIA:TYPE=AUDIO", ignoreCase = true)) {
                128_000L
            } else {
                0L
            }
        val hasSeparateAudio = content.contains("#EXT-X-MEDIA:TYPE=AUDIO", ignoreCase = true)
        val results = coroutineScope {
            val audioPlaylistDeferred = if (hasSeparateAudio) async {
                parseHlsAudioRenditionUris(content, response.url).firstOrNull()?.let { audioUrl ->
                    playlistTextCache[audioUrl] ?: runCatching {
                        app.get(audioUrl, headers = headers, allowRedirects = true).also { audioResponse ->
                            playlistTextCache[audioUrl] = audioResponse.text
                            playlistTextCache[audioResponse.url] = audioResponse.text
                        }.text
                    }.getOrNull()
                }
            } else null
            lines.mapIndexedNotNull { index, line ->
                if (!line.startsWith("#EXT-X-STREAM-INF:", true)) return@mapIndexedNotNull null
                val resolution = Regex("RESOLUTION=(\\d+)x(\\d+)", RegexOption.IGNORE_CASE).find(line)
                val (averageBandwidth, peakBandwidth) = parseHlsBandwidth(line)
                val effectiveVideoBandwidth = averageBandwidth ?: peakBandwidth
                val next = lines.drop(index + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                if (next == null) return@mapIndexedNotNull null
                // V63: bandwidth-only variants (no RESOLUTION) were dropped
                // here, so the sheet fell back to preset rows the stream can
                // not deliver (picked 480p, downloaded the best variant).
                // Recover the height from the variant URL (".../480p/...",
                // "..._720p.m3u8") so the rows are real; still drop the
                // variant when nothing identifies its height.
                // V89: a variant the manifest describes only by BANDWIDTH
                // is KEPT (Raj: "few movies don't show all quality just
                // 1080p or auto"). It used to be dropped here unless its
                // URL carried a height, and a master whose variants were
                // all bandwidth-only collapsed to a single row. Its height
                // stays 0 for now; resolveUnmeasuredVariants() below reads
                // the real size from the variant's own video frames.
                val urlHeight = variantUrlHeight(next)
                val width = resolution?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val height = resolution?.groupValues?.get(2)?.toIntOrNull() ?: urlHeight ?: 0
                val variantUrl = resolve(response.url, next)
                async {
                    val variantText = playlistTextCache[variantUrl] ?: runCatching {
                        app.get(variantUrl, headers = headers, allowRedirects = true).also { variantResponse ->
                            playlistTextCache[variantUrl] = variantResponse.text
                            playlistTextCache[variantResponse.url] = variantResponse.text
                        }.text
                    }.getOrNull().orEmpty()
                    val audioText = audioPlaylistDeferred?.await()
                    val byteRangeEstimate = parseByteRangeTotal(variantText)?.let { video ->
                        video + if (hasSeparateAudio) parseByteRangeTotal(audioText.orEmpty()) ?: 0L else 0L
                    }?.takeIf { it > 0L }
                    val duration = parseHlsDuration(variantText)
                    val bandwidthEstimate = if (averageBandwidth != null && duration > 0.0) {
                        calculateEstimatedSize(averageBandwidth, audioBandwidth, duration, hasSeparateAudio, videoBandwidthIsAverage = true)
                    } else null
                    // Phase 1 is playlist-text only. HEAD sampling runs in the background
                    // from sampleVariantSize after these rows have rendered. The estimate
                    // goes to a SEPARATE cache: sampleVariantSize must re-measure and
                    // overwrite it, not return it (V38: cached estimates made two variants
                    // show the same size and stalled rows at "measuring size…").
                    val instantEstimate = byteRangeEstimate ?: bandwidthEstimate
                    instantEstimate?.let { estimateCache[variantUrl] = it }
                    ProbedQuality(
                        width, height, effectiveVideoBandwidth?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt(),
                        variantUrl, qualityLabel(width, height), instantEstimate,
                        "hls-${height}-${variantUrl.hashCode()}",
                    )
                }
            }.awaitAll()
        }
        val parsed = results.distinctBy { it.selectionKey }.sortedByDescending { it.height }
        Log.e(TAG, "found variants=${parsed.size} heights=${parsed.map { it.height }}")
        // V89: every variant the manifest describes only by BANDWIDTH gets
        // its real size measured here, from its own first video frames, so
        // the sheet lists the tiers the stream really has (Raj: "few movies
        // don't show all quality just 1080p or auto"). A variant that cannot
        // be measured is dropped again, exactly as before.
        val resolved = resolveUnmeasuredVariants(link, parsed, probeStartedAt)
        Log.e(TAG, "V89 resolved variants=${resolved.size} heights=${resolved.map { it.height }}")
        // V88: a playlist that declares NO resolution (one plain media
        // playlist, or a single variant without RESOLUTION) gets its real
        // size measured from the first video bytes. The download sheet
        // used to label such a row "Auto (up to 1080p)" from other rows'
        // numbers — this row now carries the tier it really delivers.
        val measured = if (resolved.any { it.height > 0 }) {
            null
        } else {
            measureRealVideoSize(link, resolved.singleOrNull()?.variantUrl)
        }
        val measuredRows = measured?.let { (width, height) ->
            val word = qualityLabel(width, height).substringBefore(' ')
            listOf(
                ProbedQuality(
                    width = 0,
                    height = 0,
                    bandwidth = null,
                    variantUrl = link.url,
                    label = word,
                    estimatedSizeBytes = null,
                    selectionKey = "measured-${width}x${height}-${link.url.hashCode()}",
                    measuredLabel = word
                )
            )
        }
        return (measuredRows ?: resolved).ifEmpty { fallback(link) }.also { qualities ->
            val cacheable = qualities.any { it.height > 0 || !it.measuredLabel.isNullOrBlank() }
            if (cacheable) {
                probeResultCache[link.url] = CachedProbe(System.currentTimeMillis(), qualities)
            } else {
                Log.w(TAG, "probe cached-miss url=${runCatching { URI(link.url).host }.getOrDefault("")}")
            }
        }
    }

    /** Parse the MPD with an XML pull parser, including attributes inherited from AdaptationSet. */
    private suspend fun probeDashQualities(link: ExtractorLink): List<ProbedQuality> {
        probeResultCache[link.url]?.takeIf { System.currentTimeMillis() - it.at < PROBE_CACHE_TTL_MS }?.let {
            Log.d(TAG, "Using cached DASH probe for ${link.url.take(120)}")
            return it.qualities
        }
        val response = app.get(link.url, headers = requestHeaders(link), allowRedirects = true)
        Log.e(TAG, "DASH response: code=${response.code}, contentType=${response.headers["Content-Type"]}, finalUrl=${response.url}")
        return parseDashQualities(link, response.text)
    }

    private fun parseDashQualities(link: ExtractorLink, mpd: String): List<ProbedQuality> {
        Log.d(TAG, "MPD content length=${mpd.length}")
        val parser = Xml.newPullParser().apply { setInput(StringReader(mpd)) }
        val results = mutableListOf<ProbedQuality>()
        var manifestDuration: Double? = null
        var adaptationWidth = 0
        var adaptationHeight = 0
        var adaptationBandwidth: Long? = null
        val audioBandwidth = parseAudioBandwidthFromManifest(mpd)
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "MPD" -> manifestDuration = parseIsoDurationSeconds(parser.getAttributeValue(null, "mediaPresentationDuration"))
                "AdaptationSet" -> {
                    adaptationWidth = parser.getAttributeValue(null, "width")?.toIntOrNull() ?: 0
                    adaptationHeight = parser.getAttributeValue(null, "height")?.toIntOrNull() ?: 0
                    adaptationBandwidth = parser.getAttributeValue(null, "bandwidth")?.toLongOrNull()
                }
                "Representation" -> {
                    val width = parser.getAttributeValue(null, "width")?.toIntOrNull() ?: adaptationWidth
                    val height = parser.getAttributeValue(null, "height")?.toIntOrNull() ?: adaptationHeight
                    val bandwidth = parser.getAttributeValue(null, "bandwidth")?.toLongOrNull() ?: adaptationBandwidth
                    if (height > 0) {
                        val selectionKey = "dash-${height}-${bandwidth ?: 0}-${results.size}"
                        val effectiveVideoBandwidth = bandwidth
                        results += ProbedQuality(
                            width, height, effectiveVideoBandwidth?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt(),
                            "${link.url}#track=$height", qualityLabel(width, height),
                            calculateEstimatedSize(effectiveVideoBandwidth, audioBandwidth, durationSeconds = manifestDuration, videoBandwidthIsAverage = true),
                            selectionKey,
                        )
                    }
                }
            }
        }
        return results.distinctBy { it.selectionKey }.sortedByDescending { it.height }.ifEmpty { fallback(link) }
    }

    private fun parseAudioBandwidthFromManifest(mpd: String): Long {
        val audioAdaptationRegex = Regex(
            """<AdaptationSet[^>]*?(?:contentType|mimeType)=[" ]audio[^>]*>(.*?)</AdaptationSet>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val representationRegex = Regex(
            """<Representation[^>]*bandwidth=[" ](\d+)[" ][^>]*>""",
            RegexOption.IGNORE_CASE,
        )
        val maxFromAdaptation = audioAdaptationRegex.findAll(mpd)
            .flatMap { match -> representationRegex.findAll(match.groupValues[1]) }
            .mapNotNull { it.groupValues[1].toLongOrNull() }
            .maxOrNull() ?: 0L
        if (maxFromAdaptation > 0) return maxFromAdaptation
        val fallbackRegex = Regex(
            """<Representation[^>]*(?:mimeType|codecs)=[" ][^" ]*audio[^" ]*[" ][^>]*bandwidth=[" ](\d+)[" ][^>]*>""",
            RegexOption.IGNORE_CASE,
        )
        return fallbackRegex.findAll(mpd).mapNotNull { it.groupValues[1].toLongOrNull() }.maxOrNull() ?: 96_000L
    }

    private class HlsVariantInfo(
        val durationSeconds: Double?,
        val segmentUrls: List<String>,
        val firstSegmentDurationSeconds: Double?,
    )

    fun getCachedSize(variantUrl: String): Long? = sizeCache[variantUrl]

    /** Near-exact size via a small, median-based sample of segment HEAD requests. */
    suspend fun sampleVariantSize(link: ExtractorLink, variantUrl: String): Long? = withContext(Dispatchers.IO) {
        sizeCache[variantUrl]?.let { return@withContext it }
        val headers = requestHeaders(link)
        val result = runCatching {
            // V43: 4s was never enough on KDesa's slow CDN (the quality probe
            // itself gets 20s) — the playlist fetches plus the segment HEADs
            // blew the budget and every row showed "size unavailable".
            withTimeout(15_000L) {
                val variantResponse = if (playlistTextCache[variantUrl] == null) {
                    app.get(variantUrl, headers = headers, allowRedirects = true).also { response ->
                        playlistTextCache[variantUrl] = response.text
                        playlistTextCache[response.url] = response.text
                    }
                } else null
                val videoText = playlistTextCache[variantUrl] ?: variantResponse?.text.orEmpty()
                val masterText = playlistTextCache[link.url] ?: run {
                    app.get(link.url, headers = headers, allowRedirects = true).also { response ->
                        playlistTextCache[link.url] = response.text
                        playlistTextCache[response.url] = response.text
                    }.text
                }
                val audioUrls = parseHlsAudioRenditionUris(masterText, link.url)
                val audioUrl = audioUrls.firstOrNull()
                val audioText = audioUrl?.let { url -> playlistTextCache[url] ?: runCatching {
                    app.get(url, headers = headers, allowRedirects = true).also { response ->
                        playlistTextCache[url] = response.text
                        playlistTextCache[response.url] = response.text
                    }.text
                }.getOrNull() }
                // V42: preset rows pass the MASTER url as variantUrl. A master
                // playlist has #EXT-X-STREAM-INF but no #EXTINF, so
                // sampleFromText found no segments and every preset row showed
                // "size unavailable". Estimate from the first variant's media
                // playlist instead (duration × top BANDWIDTH / 8).
                if (videoText.contains("#EXT-X-STREAM-INF", true) && !videoText.contains("#EXTINF:", true)) {
                    estimateMasterPlaylistSize(link, videoText, headers)
                } else {
                    sampleFromText(link, variantUrl, videoText, audioText, headers)
                }
            }
        }.getOrNull()
        result
    }

    /**
     * V42: size estimate when the caller passed a MASTER playlist (the preset
     * rows do). Duration = sum of #EXTINF from the first variant's media
     * playlist; size = top BANDWIDTH / 8 × duration. The top bandwidth
     * slightly over-estimates the lower presets, but a real number beats
     * "size unavailable".
     */
    private suspend fun estimateMasterPlaylistSize(
        link: ExtractorLink,
        masterText: String,
        headers: Map<String, String>,
    ): Long? {
        val topBandwidth = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
            .findAll(masterText).mapNotNull { it.groupValues[1].toLongOrNull() }.maxOrNull()
            ?: return null
        // V63: the TOP-BANDWIDTH variant, not the first — the Auto row
        // downloads the best variant, so the estimate must measure that one.
        val firstVariantUri = Regex("""#EXT-X-STREAM-INF[^\n]*BANDWIDTH=(\d+)[^\n]*\n([^\n#]+)""", RegexOption.IGNORE_CASE)
            .findAll(masterText).maxByOrNull { it.groupValues[1].toLongOrNull() ?: 0L }
            ?.groupValues?.getOrNull(2)?.trim() ?: return null
        val mediaUrl = resolve(link.url, firstVariantUri)
        val mediaText = playlistTextCache[mediaUrl] ?: runCatching {
            app.get(mediaUrl, headers = headers, allowRedirects = true).also { response ->
                playlistTextCache[mediaUrl] = response.text
                playlistTextCache[response.url] = response.text
            }.text
        }.getOrNull() ?: return null
        // V43: single-file BYTERANGE playlists carry an exact total.
        parseByteRangeTotal(mediaText)?.let { total ->
            if (total > 0L) return total.also { sizeCache[link.url] = it }
        }
        val entries = videoSegmentEntries(mediaText, mediaUrl)
        val duration = entries.sumOf { it.first }
        if (duration <= 0.0) return null
        // V63: MEASURE the top variant's real segment bytes instead of
        // trusting the declared BANDWIDTH — on a real download the bandwidth
        // math was 35% low (87MB shown, 133.8MB downloaded). Mean bytes over
        // up to twelve evenly-spread segments scaled by the segment count
        // (the same shape as the V62 variant extrapolation), plus the audio
        // rendition's bandwidth estimate; the bandwidth math stays as the
        // fallback when no HEAD answers.
        if (entries.size >= 3) {
            val spread = (0 until 12).map { it * entries.size / 12 }.distinct()
            val sampled = coroutineScope {
                spread.map { index -> async { headOrRange(entries[index].second, headers) } }.awaitAll()
            }.filter { it > 0L }
            if (sampled.isNotEmpty()) {
                val videoBytes = (sampled.sum().toDouble() / sampled.size * entries.size).toLong()
                val audioBytes = if (parseHlsAudioRenditionUris(masterText, link.url).isNotEmpty()) {
                    ((parseHlsAudioBandwidth(masterText) ?: 128_000L) * duration / 8.0).toLong()
                } else 0L
                return (videoBytes + audioBytes).takeIf { it > 0L }?.also {
                    sizeCache[link.url] = it
                }
            }
        }
        return (topBandwidth * duration / 8.0).toLong().takeIf { it > 0L }?.also {
            sizeCache[link.url] = it
        }
    }

    private suspend fun sampleFromText(
        link: ExtractorLink,
        variantUrl: String,
        variantText: String,
        audioText: String?,
        headers: Map<String, String>,
    ): Long? {
        sizeCache[variantUrl]?.let { return it }
        val videoSegments = videoSegmentEntries(variantText, variantUrl)
        if (videoSegments.size < 3) {
            // V43: single-file BYTERANGE playlists carry an exact total.
            parseByteRangeTotal(variantText)?.let { total ->
                if (total > 0L) return total.also { sizeCache[variantUrl] = it }
            }
            return null
        }
        suspend fun sample(entries: List<Pair<Double, String>>, count: Int): Long? {
            if (entries.size < 3) return null
            val indices = if (count == 3) {
                listOf(0, entries.size / 2, entries.lastIndex)
            } else {
                listOf(0, entries.size / 4, entries.size / 2, entries.size * 3 / 4, entries.lastIndex).distinct().take(6)
            }
            val sampled = coroutineScope {
                indices.map { index -> async { index to headOrRange(entries[index].second, headers) } }.awaitAll()
            }.filter { it.second > 0L }
            // V43: require at least ONE sample instead of 3 — a slow CDN that
            // answers only 1-2 of the 5 HEADs in budget still produces a
            // median-based estimate instead of "size unavailable".
            if (sampled.isEmpty()) return null
            return if (durationsVary(entries.map { it.first })) {
                (sampled.map { (index, bytes) -> bytes.toDouble() / entries[index].first }.sorted().let { it[it.size / 2] } * entries.sumOf { it.first }).toLong()
            } else median(sampled.map { it.second }) * entries.size
        }
        // V43: when segment sampling fails (slow CDN, blocked HEADs), the
        // exact BYTERANGE total is the last resort before giving up.
        val videoTotal = sample(videoSegments, 5)
            ?: parseByteRangeTotal(variantText)
            ?: return null
        val masterText = playlistTextCache[link.url].orEmpty()
        val audioUrls = parseHlsAudioRenditionUris(masterText, link.url)
        val hasSeparateAudio = audioUrls.isNotEmpty() || masterText.contains("#EXT-X-MEDIA:TYPE=AUDIO", true)
        val audioBaseUrl = audioUrls.firstOrNull() ?: link.url
        val audioEntries = audioText?.let { videoSegmentEntries(it, audioBaseUrl) }.orEmpty()
        val sampledAudio = if (hasSeparateAudio) sample(audioEntries, 3) else 0L
        val duration = videoSegments.sumOf { it.first }
        val audioTotal = if (!hasSeparateAudio) {
            0L
        } else {
            sampledAudio ?: ((parseHlsAudioBandwidth(masterText) ?: 128_000L) * duration / 8.0).toLong()
        }
        return (videoTotal + audioTotal).takeIf { it > 0L }?.also { sizeCache[variantUrl] = it }
    }

    private fun videoSegmentEntries(text: String, baseUrl: String): List<Pair<Double, String>> {
        var pending = 0.0
        return text.lineSequence().map(String::trim).filter { it.isNotEmpty() }.mapNotNull { line ->
            if (line.startsWith("#EXTINF:", true)) { pending = line.substringAfter(":").substringBefore(",").toDoubleOrNull() ?: 0.0; null }
            else if (line.startsWith("#")) null else resolve(baseUrl, line).let { pending.takeIf { it > 0.0 }?.let { duration -> duration to it } }
        }.toList()
    }
    private fun durationsVary(values: List<Double>): Boolean = values.isNotEmpty() && (values.maxOrNull()!! - values.minOrNull()!!) / values.average() > 0.20
    private fun median(values: List<Long>): Long = values.sorted()[values.size / 2]
    private suspend fun headOrRange(url: String, headers: Map<String, String>): Long {
        // V43: HEAD used to count as a failed sample when it threw (2s
        // budget), answered with no Content-Length, or hit a 403 — three such
        // failures meant "size unavailable". Try HEAD, then ALWAYS fall back
        // to a Range-GET, which works even when HEAD is blocked or chunked.
        runCatching {
            app.head(url, headers = headers, timeout = 5)
                .headers["Content-Length"]?.toLongOrNull()?.takeIf { it > 0L }
        }.getOrNull()?.let { return it }
        return runCatching {
            val ranged = app.get(url, headers = headers + ("Range" to "bytes=0-0"), allowRedirects = true)
            Regex("bytes\\s+\\d+-\\d+/(\\d+)", RegexOption.IGNORE_CASE)
                .find(ranged.headers["Content-Range"].orEmpty())?.groupValues?.get(1)?.toLongOrNull()
        }.getOrNull() ?: 0L
    }

    /** Measures one already-parsed HLS variant without delaying the quality list. */
    suspend fun measureExactSizeForVariant(link: ExtractorLink, variantUrl: String): Long? = withContext(Dispatchers.IO) {
        sizeCache[variantUrl]?.let { return@withContext it }
        val headers = requestHeaders(link)
        val measured = runCatching {
            withTimeout(15_000L) {
                val info = fetchHlsVariantInfo(variantUrl, headers) ?: return@withTimeout null
                val masterText = app.get(link.url, headers = headers, allowRedirects = true).text
                val audioUrls = Regex("""#EXT-X-MEDIA:TYPE=AUDIO[^>\r\n]*?URI=\"([^\"]+)\"""", RegexOption.IGNORE_CASE)
                    .find(masterText)?.groupValues?.get(1)?.let { uri ->
                        runCatching {
                            val audioPlaylistUrl = resolve(link.url, uri)
                            val audioPlaylistResponse = app.get(audioPlaylistUrl, headers = headers, allowRedirects = true)
                            audioPlaylistResponse.text.lineSequence().map(String::trim)
                                .filter { it.isNotEmpty() && !it.startsWith("#") }
                                .map { resolve(audioPlaylistResponse.url, it) }.toList()
                        }.getOrDefault(emptyList())
                    } ?: emptyList()
                measureExactSize(info.segmentUrls, headers, audioUrls, headers)
            }
        }.getOrNull()
        measured?.let { sizeCache[variantUrl] = it }
        measured
    }
    private suspend fun fetchHlsVariantInfo(url: String, headers: Map<String, String>): HlsVariantInfo? = runCatching {
        val text = app.get(url, headers = headers, allowRedirects = true).text
        if (!text.contains("#EXTM3U", true)) return@runCatching null
        val duration = parseHlsDuration(text).takeIf { it > 0.0 }
        val segmentUrls = text.lineSequence().map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { resolve(url, it) }
            .toList()
        val firstExtinf = Regex("#EXTINF:([\\d.]+)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toDoubleOrNull()
        HlsVariantInfo(duration, segmentUrls, firstExtinf?.takeIf { it > 0.0 })
    }.getOrNull()

    private suspend fun measureExactSize(
        videoSegmentUrls: List<String>,
        videoHeaders: Map<String, String>,
        audioSegmentUrls: List<String>,
        audioHeaders: Map<String, String>,
    ): Long? {
        if (videoSegmentUrls.isEmpty()) return null
        val videoTotal = sumContentLengths(videoSegmentUrls, videoHeaders) ?: return null
        val audioTotal = if (audioSegmentUrls.isNotEmpty())
            sumContentLengths(audioSegmentUrls, audioHeaders) ?: 0L else 0L
        val total = videoTotal + audioTotal
        Log.e("SIZE_FINAL", "measureExactSize videoSegs=${videoSegmentUrls.size} audioSegs=${audioSegmentUrls.size} videoTotal=$videoTotal audioTotal=$audioTotal total=$total formatted=${total.let(::formatFileSize)}")
        return total.takeIf { it > 0L }
    }

    private suspend fun sumContentLengths(urls: List<String>, headers: Map<String, String>): Long? {
        // V62: a full sweep HEADs EVERY segment — a 2-hour movie carries a
        // thousand-plus, the 10s budget dies mid-sweep, the call returns
        // null and the row ends at "size unavailable" (and every other row
        // waits behind it). Sample a bounded, evenly-spread set instead and
        // scale by the segment count: fast, and within a few percent of the
        // real total.
        val sampleUrls = if (urls.size <= 48) urls else {
            (0 until 48).map { i -> urls[i * urls.size / 48] }.distinct()
        }
        val results = withTimeoutOrNull(10_000L) {
            coroutineScope {
                sampleUrls.map { url ->
                    async(Dispatchers.IO) {
                        runCatching {
                            hlsHeadSemaphore.withPermit {
                                app.head(url, headers = headers, timeout = 8)
                                    .headers["Content-Length"]?.toLongOrNull()?.takeIf { it > 0L }
                            }
                        }.getOrNull()
                    }
                }.awaitAll()
            }
        } ?: emptyList()
        val sampled = results.filterNotNull()
        if (sampled.isEmpty()) return null
        if (urls.size <= 48) return sampled.sum().takeIf { it > 0L }
        // per-segment average over the ANSWERED HEADs, scaled by the total
        // segment count — unanswered HEADs do not drag the estimate down.
        val perSegment = sampled.sum().toDouble() / sampled.size
        return (perSegment * urls.size).toLong().takeIf { it > 0L }
    }

    private suspend fun probeProgressiveSafe(link: ExtractorLink): List<ProbedQuality> {
        // V90: the size of a direct file is read with a 1 KB RANGED GET — the
        // same "Range: bytes=0-1023" request the provider itself makes to
        // verify a direct file before it lists it (Raj: "it still shows
        // 1080p or auto … or size unavailable" — a sheet with three
        // identical "Auto (best available) · size unavailable" rows). The
        // old code refused to touch a signed R2/S3 link at all and asked
        // every other link with a HEAD, which many file servers answer
        // without a length; both paths ended in the fallback row with no
        // size. A range answer carries the whole file's length in
        // "Content-Range: bytes 0-1023/<total>", and a server that ignores
        // the range answers 200 with the plain "Content-Length".
        return try {
            val headerBuilder = Headers.Builder()
            requestHeaders(link).forEach { (name, value) -> headerBuilder.add(name, value) }
            // 1 KB is enough: the answer's headers carry the whole file's length
            val rangeBytes = 1024L
            headerBuilder.set("Range", "bytes=0-${rangeBytes - 1}")
            // a private client with short timeouts: the size must never hold a row hostage
            val client = OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .build()
            val request = Request.Builder()
                .url(link.url)
                .headers(headerBuilder.build())
                .build()
            val response = client.newCall(request).execute()
            response.use { probe ->
                val rangedTotal = probe.header("Content-Range")
                    ?.substringAfterLast('/')?.trim()?.toLongOrNull()?.takeIf { total -> total > 0L }
                // a 200 answer is the whole file only when its length is more than the
                // requested range — a 1 KB answer is a page or a refused link, not a video
                val plainTotal = probe.header("Content-Length")
                    ?.trim()?.toLongOrNull()?.takeIf { total -> total > rangeBytes }
                val contentLength = rangedTotal ?: plainTotal?.takeIf { probe.code == 200 }
                if (probe.isSuccessful && contentLength != null) {
                    listOf(ProbedQuality(0, 0, null, link.url, parseQualityFromLinkName(link.name) ?: "Original Quality", contentLength, "prog-${link.url.hashCode()}"))
                } else {
                    Log.w(TAG, "Progressive size probe got code ${probe.code} and no usable length; using fallback")
                    fallback(link)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Progressive size probe failed; using fallback", e)
            fallback(link)
        }
    }

    private fun requestHeaders(link: ExtractorLink): Map<String, String> = buildMap {
        putAll(link.headers)
        put("User-Agent", link.headers["User-Agent"] ?: USER_AGENT)
        if (link.referer.isNotBlank()) put("Referer", link.referer)
    }

    /**
     * V88: measures the REAL video size of an HLS stream that declares no
     * resolution. The probe already holds the playlist text, so this only
     * fetches the leading bytes of the init segment (fMP4) and of the
     * first media segment and hands them to Android's MediaExtractor,
     * which reads the width and height straight from the video track.
     * Encrypted or exotic segments simply return null — the caller then
     * keeps whatever the playlist declared.
     */
    private suspend fun measureRealVideoSize(link: ExtractorLink, variantUrl: String?): Pair<Int, Int>? {
        val ownPlaylist = playlistTextCache[link.url] ?: return null
        val baseUrl: String
        val mediaPlaylist: String
        if (ownPlaylist.contains("#EXT-X-STREAM-INF")) {
            // a one-variant master: its media playlist was fetched by the probe
            val variant = variantUrl ?: return null
            baseUrl = variant
            mediaPlaylist = playlistTextCache[variant] ?: return null
        } else {
            baseUrl = link.url
            mediaPlaylist = ownPlaylist
        }
        return withContext(Dispatchers.IO) {
            runCatching { sniffVideoSize(link, baseUrl, mediaPlaylist) }.getOrNull()
        }
    }

    /** V88: the first video bytes of a media playlist through Android's MediaExtractor. */
    private fun sniffVideoSize(link: ExtractorLink, baseUrl: String, playlist: String): Pair<Int, Int>? {
        val headers = requestHeaders(link)
        // fMP4 streams name their init segment (the moov box) in #EXT-X-MAP
        val initUri = Regex("""#EXT-X-MAP:[^\r\n]*?URI="([^"]+)"""")
            .find(playlist)?.groupValues?.get(1)?.let { resolve(baseUrl, it.trim()) }
        // the first media segment is the first non-tag line after an #EXTINF
        val segmentUri = playlist.lineSequence()
            .map { it.trim() }
            .dropWhile { !it.startsWith("#EXTINF") }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
            ?.let { resolve(baseUrl, it) }
            ?: return null
        val bytes = ByteArrayOutputStream()
        listOfNotNull(
            initUri?.let { it to SNIFF_INIT_CAP_BYTES },
            segmentUri to SNIFF_SEGMENT_CAP_BYTES
        ).forEach { (url, cap) ->
            val chunk = fetchLeadingBytes(url, headers, cap) ?: return null
            bytes.write(chunk, 0, chunk.size)
        }
        val data = bytes.toByteArray()
        if (data.isEmpty()) return null
        val source = object : MediaDataSource() {
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (position >= data.size) return -1
                val available = minOf(size, data.size - position.toInt())
                if (available <= 0) return -1
                System.arraycopy(data, position.toInt(), buffer, offset, available)
                return available
            }

            override fun getSize(): Long = data.size.toLong()

            override fun close() = Unit
        }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(source)
            var size: Pair<Int, Int>? = null
            // TS streams only reveal their tracks after a few packets
            repeat(SNIFF_PACKET_PROBES) {
                size = readVideoSize(extractor, size)
                if (size != null) return size
                if (!extractor.advance()) return null
            }
            return size
        } finally {
            runCatching { extractor.release() }
        }
    }

    /** The largest video track size (rotation applied) the extractor knows so far. */
    private fun readVideoSize(extractor: MediaExtractor, current: Pair<Int, Int>?): Pair<Int, Int>? {
        var best = current
        for (index in 0 until extractor.trackCount) {
            val format = runCatching { extractor.getTrackFormat(index) }.getOrNull() ?: continue
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!mime.startsWith("video/")) continue
            val width = runCatching { format.getInteger(MediaFormat.KEY_WIDTH) }.getOrDefault(0)
            val height = runCatching { format.getInteger(MediaFormat.KEY_HEIGHT) }.getOrDefault(0)
            if (width <= 0 || height <= 0) continue
            val rotated = runCatching { format.getInteger(MediaFormat.KEY_ROTATION) }.getOrDefault(0) % 180 != 0
            val size = if (rotated) height to width else width to height
            if (best == null || size.first * size.second > best.first * best.second) best = size
        }
        return best
    }

    /** V88: a ranged GET that reads at most [cap] bytes of [url]. */
    private fun fetchLeadingBytes(url: String, headers: Map<String, String>, cap: Int): ByteArray? = runCatching {
        val headerBuilder = Headers.Builder()
        headers.forEach { (name, value) -> headerBuilder.add(name, value) }
        headerBuilder.set("Range", "bytes=0-${cap - 1}")
        // a private client with short timeouts: the sniff must never hold a row hostage
        val client = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(url)
            .headers(headerBuilder.build())
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val input = response.body?.byteStream() ?: return null
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (total < cap) {
                val read = input.read(buffer, 0, minOf(buffer.size, cap - total))
                if (read <= 0) break
                output.write(buffer, 0, read)
                total += read
            }
            output.toByteArray()
        }
    }.getOrNull()

    /**
     * V89: measures the real size of every variant the manifest describes
     * only by bandwidth (height 0) and returns the list with those rows
     * filled in. Up to [UNMEASURED_VARIANT_CAP] variants are measured in
     * parallel, the highest bandwidth first, inside the time the probe has
     * left. A variant that cannot be measured is dropped; when none can be,
     * only the rows the manifest itself sized are returned, so the caller
     * keeps the fallback it had before.
     */
    private suspend fun resolveUnmeasuredVariants(link: ExtractorLink, parsed: List<ProbedQuality>, probeStartedAt: Long): List<ProbedQuality> {
        if (parsed.none { it.height <= 0 }) return parsed
        val pending = parsed.filter { it.height <= 0 }
            .sortedByDescending { it.bandwidth ?: 0 }
            .take(UNMEASURED_VARIANT_CAP)
        val remaining = PROBE_TIMEOUT_MS - (System.currentTimeMillis() - probeStartedAt)
        val budget = (remaining - UNMEASURED_MARGIN_MS).coerceAtLeast(UNMEASURED_MIN_BUDGET_MS)
        val sizes = coroutineScope {
            val jobs = pending.associate { row -> row.variantUrl to async { measureRealVideoSize(link, row.variantUrl) } }
            withTimeoutOrNull(budget) { jobs.values.awaitAll() }
            jobs.values.forEach { job -> if (!job.isCompleted) job.cancel() }
            jobs.mapValues { (_, job) -> runCatching { job.await() }.getOrNull() }
        }
        // V92: a bandwidth-only variant whose real size could not be
        // frame-measured is no longer DROPPED. If the manifest declared its
        // bandwidth, estimate its height from that bandwidth (the standard
        // HLS ladder) and keep the row — so a manifest with bandwidth-only
        // 480p/720p/1080p variants lists all three tiers instead of
        // collapsing to the single variant that carried RESOLUTION= (Raj:
        // "some languages still show only 1080p, but this never happens
        // with anime"). Only a variant with neither a measurement NOR a
        // bandwidth is dropped; a row whose estimated height duplicates a
        // height already claimed (by a measured row or an earlier
        // estimated one) is dropped too, so the sheet never lists the same
        // tier twice. seenHeights carries the heights claimed so far
        // (parsed is sorted by height descending, so the measured rows
        // are processed first).
        val seenHeights = mutableSetOf<Int>()
        val resolved = parsed.mapNotNull { row ->
            val size = sizes[row.variantUrl]
            when {
                row.height > 0 -> {
                    seenHeights.add(row.height)
                    row
                }
                size == null -> {
                    val bw = row.bandwidth
                    val estimated = if (bw != null && bw > 0) estimateHeightFromBandwidth(bw) else 0
                    if (estimated > 0 && seenHeights.add(estimated)) {
                        row.copy(
                            width = 0,
                            height = estimated,
                            label = qualityLabel(0, estimated),
                            selectionKey = "hls-bw-${estimated}-${row.variantUrl.hashCode()}",
                        )
                    } else null
                }
                else -> {
                    seenHeights.add(size.second)
                    row.copy(
                        width = size.first,
                        height = size.second,
                        label = qualityLabel(size.first, size.second),
                        selectionKey = "hls-measured-${size.second}-${row.variantUrl.hashCode()}",
                    )
                }
            }
        }
        return resolved.ifEmpty { parsed.filter { it.height > 0 } }
    }

    private fun fallback(link: ExtractorLink): List<ProbedQuality> = listOf(
        ProbedQuality(0, 0, null, link.url, "Auto (best available)", selectionKey = "fallback-${link.url.hashCode()}"),
    )

    private fun parseIsoDurationSeconds(value: String?): Double? {
        if (value.isNullOrBlank()) return null
        val match = Regex("PT(?:(\\d+(?:\\.\\d+)?)H)?(?:(\\d+(?:\\.\\d+)?)M)?(?:(\\d+(?:\\.\\d+)?)S)?").matchEntire(value) ?: return null
        val hours = match.groupValues[1].toDoubleOrNull() ?: 0.0
        val minutes = match.groupValues[2].toDoubleOrNull() ?: 0.0
        val seconds = match.groupValues[3].toDoubleOrNull() ?: 0.0
        return (hours * 3600 + minutes * 60 + seconds).takeIf { it > 0.0 }
    }

    private fun parseQualityFromLinkName(name: String): String? {
        val match = Regex("\\b(144|240|360|480|720|1080|1440|2160)p\\b|\\b4[kK]\\b", RegexOption.IGNORE_CASE).find(name)?.value ?: return null
        return if (match.equals("4k", true)) "4K" else match.lowercase()
    }
}

fun parseQualityFromLinkName(name: String): String? = QualityProbe.run {
    Regex("\\b(144|240|360|480|720|1080|1440|2160)p\\b|\\b4[kK]\\b", RegexOption.IGNORE_CASE).find(name)?.value
        ?.let { if (it.equals("4k", true)) "4K" else it.lowercase() }
}
