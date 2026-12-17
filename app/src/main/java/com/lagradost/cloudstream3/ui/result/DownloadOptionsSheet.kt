package com.lagradost.cloudstream3.ui.result

import androidx.compose.foundation.background
import com.lagradost.cloudstream3.utils.SubtitleHelper
import com.lagradost.cloudstream3.ui.player.merge.SourceGroups
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ProbedQuality
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.QualityProbe
import com.lagradost.cloudstream3.utils.heightToQualitiesInt
import com.lagradost.cloudstream3.utils.formatFileSize
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.getActualLinkType
import com.lagradost.cloudstream3.utils.downloader.cleanDownloadUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL

private val deadServers = listOf("10gbps", "10 gbps")
private const val MIN_REAL_FILE_SIZE_BYTES = 1_000_000L

private suspend fun getActualFileSize(link: ExtractorLink): Long? = withContext(Dispatchers.IO) {
    runCatching {
        fun readLength(method: String, range: String? = null): Long? {
            val connection = (URL(link.url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 5_000
                readTimeout = 5_000
                instanceFollowRedirects = true
                link.getAllHeaders().forEach { (key, value) -> setRequestProperty(key, value) }
                if (range != null) setRequestProperty("Range", range)
            }
            return try {
                connection.connect()
                if (connection.contentType?.startsWith("text/html", ignoreCase = true) == true) {
                    android.util.Log.e(
                        "QUALITY_UI",
                        "size rejected url=${runCatching { URL(link.url).host }.getOrDefault("")} bytes=${connection.contentLengthLong}",
                    )
                    null
                } else {
                    val contentRangeTotal = connection.getHeaderField("Content-Range")
                        ?.substringAfterLast('/')?.trim()?.toLongOrNull()?.takeIf { it > 0L }
                    val contentLength = connection.contentLengthLong.takeIf { it > 0L }
                    val length = when {
                        contentRangeTotal != null -> contentRangeTotal
                        method == "GET" && connection.responseCode in 200..299 -> contentLength
                        method == "HEAD" -> contentLength
                        else -> null
                    }
                    if (length != null && length < MIN_REAL_FILE_SIZE_BYTES) {
                        android.util.Log.e(
                            "QUALITY_UI",
                            "size rejected url=${runCatching { URL(link.url).host }.getOrDefault("")} bytes=$length",
                        )
                        null
                    } else {
                        length
                    }
                }
            } finally {
                connection.disconnect()
            }
        }
        readLength("HEAD")
            ?: readLength("GET", "bytes=0-0")
            ?: readLength("GET")
    }.getOrNull()
}

fun parseQualityFromLegacyName(name: String): String? =
    Regex("""\.(\d{3,4}p)$""", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)

fun parseSizeFromLegacyName(name: String): String? =
    Regex("""(\d+\.?\d*\s*(?:GB|MB|KB))""", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)

fun parseLegacyLinkName(name: String): Pair<String?, String?> =
    (parseQualityFromLegacyName(name) ?: parseQualityFromLinkName(name)) to parseSizeFromLegacyName(name)

fun parseKdesaLanguage(name: String): String? =
    Regex("""Orion\s*[·•.]\s*([A-Za-z][\w-]*)""", RegexOption.IGNORE_CASE)
        .find(name)?.groupValues?.getOrNull(1)?.replaceFirstChar { it.uppercaseChar() }

fun parseKdesaQuality(name: String): String? =
    Regex("""\b(\d{3,4}p)\b""", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)

fun filterKdesaLinks(links: List<ExtractorLink>): List<ExtractorLink> {
    // V56: user-curated source list — ALL THREE preferred sources stay:
    // Vexon (multi-audio: its languages live in the stream's audio
    // tracks — the sheet reads them from the manifest and expands them
    // into per-language rows), BigBang, and Orion (its language IS in
    // the link NAME — "Orion · Hindi"). Plus pure-language rows. If a
    // title has NONE of them, fall back to every non-torrent link so
    // downloads still work.
    val nonTorrent = links.filter {
        it.type != com.lagradost.cloudstream3.utils.ExtractorLinkType.TORRENT &&
            it.type != com.lagradost.cloudstream3.utils.ExtractorLinkType.MAGNET
    }
    val allowed = nonTorrent.filter { isKinoAllowedSource(it.name) }
    return if (allowed.isNotEmpty()) allowed else nonTorrent
}

/**
 * V55: the user's chosen source shortlist — ALL THREE providers stay:
 *  - its name contains "Vexon" (the multi-audio source: its languages
 *    live in the stream's audio tracks — the download sheet reads them
 *    from the manifest and gives each one its own tab), or
 *  - its name contains "Orion" (the dub/language provider — its language
 *    IS in the link name, "Orion · Hindi" etc., so each row labels its
 *    own language), or
 *  - its name is "BigBang" (the kept mirror), or
 *  - its name is a pure language row ("Hindi", "Telugu", "English Dub", ...) —
 *    i.e. it starts with a real language name and carries nothing else.
 * Everything else (the Vela/Atlas/Evion/Selfhost/Titan/Lyra mirrors)
 * is dropped.
 */
/** V60: the studio provider names CNC Verse labels its sources with
 *  (verified against the plugin's dex: "Netflix", "Prime Video",
 *  "Hotstar", "Disney"). Their links carry no language in the name —
 *  the languages live in the stream's audio tracks, exactly like
 *  Vexon's did. */
val cncProviderNames = listOf("Netflix", "Prime Video", "Hotstar", "Disney")

fun isCncProviderName(name: String?): Boolean =
    cncProviderNames.any { name?.contains(it, ignoreCase = true) == true }

fun isKinoAllowedSource(name: String?): Boolean {
    if (name.isNullOrBlank()) return true // keep untitled rows (e.g. local files)
    val n = name.trim()
    // V60: CNC Verse's studio sources.
    if (isCncProviderName(n)) return true
    if (n.contains("Vexon", ignoreCase = true)) return true
    if (n.contains("Orion", ignoreCase = true)) return true
    if (n.equals("BigBang", ignoreCase = true)) return true
    if (n.contains("playdrive", ignoreCase = true)) return true
    if (n.contains("hdstream4u", ignoreCase = true)) return true
    val lower = n.lowercase()
    val mirrorTokens = listOf("vela", "atlas", "evion", "selfhost", "titan", "lyra")
    if (mirrorTokens.any { lower.contains(it) }) return false
    // Pure-language row: starts with a real language name and nothing else.
    val languageLabels = listOf(
        "hindi", "english", "telugu", "tamil", "malayalam", "kannada", "bengali",
        "marathi", "gujarati", "punjabi", "urdu", "arabic", "french", "german",
        "spanish", "japanese", "korean", "chinese", "russian", "italian",
        "portuguese", "turkish", "thai", "indonesian", "original", "anime",
    )
    return languageLabels.any { lower == it || lower.startsWith("$it ") || lower.startsWith("$it·") || lower.startsWith("$it ·") }
}

/**
 * V37: maps a raw KDesa link name to a real language label, using the provider's
 * actual stream naming (verified against the KDesa source and live API):
 *   "Anime"     -> Japanese audio (the subbed anime stream)
 *   "Anime Dub" -> English dub
 *   mirrors (BigBang/Vexon/Evion/Selfhost/Vela/Titan/Atlas/Lyra) -> "Original"
 * V54: Vexon is no longer "just a mirror" — it is the shortlisted multi-audio
 * source — but its link NAME still carries no language, so it still labels
 * "Original" here (which the TMDB original-language relabel then turns into
 * the title's real original language, e.g. "Hindi"). The per-language audio
 * tracks inside a Vexon stream appear in the player's track sheet.
 */
fun kdesaLanguageLabel(name: String): String? {
    val n = name.trim().lowercase()
    return when {
        n == "anime" || n == "anime sub" -> "Japanese"
        n == "anime dub" || n == "anime english" -> "English Dub"
        n == "orion · original" || n == "orion original" || n == "original" -> "Original"
        n in setOf("bigbang", "vexon", "evion", "selfhost", "vela", "titan", "atlas", "lyra") -> "Original"
        else -> null
    }
}

/** V59: the playback/source order — Vexon first (its stream is the one
 *  carrying the many language tracks, so playback should START on it),
 *  then Orion, then the original-language providers (BigBang), then
 *  everything else. */
fun kdesaSourceTier(name: String?): Int = when {
    name?.contains("Vexon", ignoreCase = true) == true -> 0
    name?.contains("Orion", ignoreCase = true) == true -> 1
    kdesaLanguageLabel(name ?: "") != null -> 2
    else -> 3
}

fun displayLinkName(name: String): String {
    // V37: provider stream names map to real language labels first
    kdesaLanguageLabel(name)?.let { return it }
    parseKdesaLanguage(name)?.let { return normalizeLanguageName(it) }
    if (name.contains("Orion", ignoreCase = true)) {
        return normalizeLanguageName(
            name
                .replace(Regex("""Orion\s*[·•.]\s*""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s*\d{3,4}p\s*""", RegexOption.IGNORE_CASE), "")
                .trim(),
            fallback = "Original"
        )
    }
    val (quality, size) = parseLegacyLinkName(name)
    return when {
        quality != null && size != null -> "$quality · $size"
        quality != null -> quality
        size != null -> size
        else -> name
    }
}

fun parseQualityFromLinkName(name: String): String? {
    val match = Regex("\\b(144|240|360|480|720|1080|1440|2160)p\\b|\\b4[kK]\\b", RegexOption.IGNORE_CASE)
        .find(name)?.value ?: return null
    return if (match.equals("4k", true)) "4K" else match.lowercase()
}

fun parseQualityHeight(name: String): Int? {
    parseQualityFromLinkName(name)?.let { quality ->
        return if (quality.equals("4K", true)) 2160 else quality.removeSuffix("p").toIntOrNull()
    }
    return Regex("\\b\\d{3,5}x(\\d{3,5})\\b", RegexOption.IGNORE_CASE)
        .find(name)?.groupValues?.getOrNull(1)?.toIntOrNull()
}

fun parseLanguageFromLinkName(name: String): String? {
    parseKdesaLanguage(name)?.let { return it }
    val afterDot = Regex("""[•·]\s*(?:MB\s+)?([A-Za-z][\w\s-]{1,20})""", RegexOption.IGNORE_CASE)
        .find(name)?.groupValues?.getOrNull(1)?.trim()
    if (!afterDot.isNullOrBlank() && !afterDot.matches(Regex("""\d{3,4}p|4k""", RegexOption.IGNORE_CASE))) {
        return afterDot.split(Regex("\\s+")).firstOrNull()?.replaceFirstChar { it.uppercase() }
    }
    Regex("\\((\\w+)\\s+Audio\\)", RegexOption.IGNORE_CASE).find(name)?.groupValues?.getOrNull(1)?.let {
        return it.replaceFirstChar { char -> char.uppercase() }
    }
    listOf("Hindi", "English", "Tamil", "Telugu", "Malayalam", "Kannada", "Bengali", "Marathi", "Gujarati", "Punjabi", "Urdu", "Dual", "Multi")
        .firstOrNull { name.contains(it, ignoreCase = true) }?.let { return it }
    return null
}

fun ExtractorLink.effectiveQuality(): Int {
    if (quality != Qualities.Unknown.value && quality != 0) return quality
    return (parseKdesaQuality(name) ?: parseQualityFromLinkName(name))?.let(::getQualityFromName)
        ?: Qualities.Unknown.value
}

/**
 * V35: normalizes a raw language string (ISO tag, HLS LANGUAGE/NAME attribute or a link
 * name fragment) into a real language name. Provider artifacts like "Vela", "atlas",
 * "Multi-audio" or the provider name itself are turned into something readable, falling
 * back to "Audio"/"Unknown" rather than leaking provider internals.
 */
fun normalizeLanguageName(raw: String?, fallback: String = "Audio"): String {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return fallback

    // 1) ISO tag or known tag in the string -> real name (en -> English, hi -> Hindi ...)
    SubtitleHelper.fromTagToEnglishLanguageName(text)?.let { return it }
    Regex("\\b([a-z]{2,3}(?:-[A-Za-z]{2,4})?)\\b").findAll(text).mapNotNull { match ->
        SubtitleHelper.fromTagToEnglishLanguageName(match.groupValues[1])
    }.firstOrNull()?.let { return it }

    // 2) Known language names written out anywhere in the string
    val known = listOf(
        "English", "Hindi", "Tamil", "Telugu", "Malayalam", "Kannada", "Bengali",
        "Marathi", "Gujarati", "Punjabi", "Urdu", "Arabic", "French", "German",
        "Spanish", "Japanese", "Korean", "Chinese", "Russian", "Italian", "Portuguese",
        "Turkish", "Thai", "Indonesian", "Dual Audio", "Multi Audio", "Dubbed", "Subbed",
    )
    known.firstOrNull { text.contains(it, ignoreCase = true) }?.let { return it }

    // 3) V36 strict mode: nothing above matched, so the string is a provider artifact
    // ("Vela", "BigBang", "Vexon", the provider name, ...). It is NEVER shown as a
    // language name — return the caller's fallback instead.
    return fallback
}

fun ExtractorLink.languageKey(originalLanguage: String? = null): String {
    // V37: provider stream names map to real language labels first ("Anime" is
    // Japanese, mirrors are the original audio), then the V35 normalization runs.
    // V53: when the title's TMDB original language is known, an "Original" row
    // IS that language — a Hindi movie's mirror rows are Hindi audio, so they
    // are labeled "Hindi" (merging with any separately named Hindi row) instead
    // of a mystery "Original" next to a possibly broken provider "Hindi".
    val fallback = originalLanguage?.takeIf { it.isNotBlank() } ?: "Original"
    kdesaLanguageLabel(name)?.let { return if (it == "Original") fallback else it }
    parseKdesaLanguage(name)?.let { return normalizeLanguageName(it) }
    parseLanguageFromLinkName(name)?.let { return normalizeLanguageName(it) }
    val qStr = Qualities.getStringByInt(effectiveQuality()).ifBlank { parseQualityFromLinkName(name) ?: "" }
    val residual = name.replace(source, "", ignoreCase = true).replace(qStr, "", ignoreCase = true)
        .replace(Regex("""\b\d{3,4}\s*p\b|\b4[kK]\b""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""[•·\-–—_|\[\](){ } :]"""), " ")
        .replace(Regex("\\s+"), " ").trim()
    return normalizeLanguageName(residual.ifBlank { name }, fallback = fallback)
}

data class QualityOption(
    val id: String,
    val label: String,
    val width: Int,
    val height: Int,
    val link: ExtractorLink,
    val variantUrl: String,
    val estimatedSizeBytes: Long? = null,
)

private data class DownloadLanguageSection(
    val key: String,
    val label: String,
    val links: List<ExtractorLink>,
)

private data class DownloadVersionSection(
    val server: String,
    val label: String,
    val tier: Int,
    val languages: List<DownloadLanguageSection>,
)

fun parseAllLanguagesFromLinkName(name: String, originalLanguage: String? = null): List<String> {
    val vocabulary = listOf(
        "hindi", "english", "tamil", "telugu", "malayalam", "kannada", "bengali", "marathi",
        "gujarati", "punjabi", "urdu", "arabic", "french", "german", "spanish", "japanese",
        "korean", "chinese", "russian", "italian", "portuguese", "turkish", "thai", "indonesian",
    )
    val result = mutableListOf<String>()
    val lower = name.lowercase()
    vocabulary.forEach { token ->
        Regex("(?<![a-z])${Regex.escape(token)}(?![a-z])", RegexOption.IGNORE_CASE).findAll(lower).forEach {
            result += normalizeLanguageName(token)
        }
    }
    if (Regex("(?<![a-z])(?:org|original)(?![a-z])", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
        originalLanguage?.takeIf { it.isNotBlank() }?.let { result += normalizeLanguageName(it) }
    }
    return result.distinct()
}

@Composable
fun DownloadOptionsSheet(
    links: List<ExtractorLink>, title: String = "", apiName: String = "", isMovie: Boolean = false,
    originalLanguage: String? = null, downloadedHeights: Set<Int> = emptySet(),
    onDownload: (ExtractorLink, Int, Long) -> Unit, onDismiss: () -> Unit,
) {
    var sheetStep by remember { mutableStateOf(1) }
    var chosenLanguage by remember { mutableStateOf<String?>(null) }
    val stableLinkKeys = links.map { it.url }.toSet()
    val normalized = remember(stableLinkKeys, originalLanguage) {
        filterKdesaLinks(links.distinctBy { it.url }).filterNot { link ->
            val server = SourceGroups.serverToken(link.name, link.url).lowercase()
            deadServers.any { server.contains(it) }
        }.map { link ->
            if (link.effectiveQuality() != link.quality) ExtractorLink(link.source, link.name, link.url, link.referer, link.effectiveQuality(), link.headers, link.extractorData, link.type, link.audioTracks) else link
        }
    }
    var multiAudioLanguages by remember { mutableStateOf<Map<ExtractorLink, List<String>>>(emptyMap()) }
    val normalizedState = rememberUpdatedState(normalized)
    LaunchedEffect(Unit) {
        val launched = mutableSetOf<String>()
        snapshotFlow { normalizedState.value }.collect { current ->
            current.filter { launched.add(it.url) }.forEach { link -> launch {
                val langs = QualityProbe.probeAudioLanguages(link)
                if (langs.isNotEmpty()) multiAudioLanguages = multiAudioLanguages + (link to langs)
            } }
        }
    }
    fun ExtractorLink.languageSet(originalLanguage: String?): List<String> {
        val tracks = multiAudioLanguages[this].orEmpty()
        if (tracks.isNotEmpty()) {
            val labels = tracks.map { raw ->
                val language = if (raw.equals("Original", true)) originalLanguage?.takeIf { it.isNotBlank() } ?: "Original" else normalizeLanguageName(raw, originalLanguage ?: "Original")
                if (tracks.size > 1) "$language + Multiple" else language
            }
            return labels.distinct()
        }
        return parseAllLanguagesFromLinkName(name, originalLanguage).ifEmpty { listOf(languageKey(originalLanguage)) }
    }
    val rawLanguages = remember(normalized, originalLanguage, multiAudioLanguages) {
        val counts = linkedMapOf<String, MutableList<ExtractorLink>>()
        normalized.forEach { link -> link.languageSet(originalLanguage).forEach { label -> counts.getOrPut(label) { mutableListOf() }.add(link) } }
        val dropped = mutableSetOf<String>()
        counts.entries.associate { (label, ls) ->
            val key = label.lowercase()
            if (!dropped.add(key)) android.util.Log.e("QUALITY_UI", "lang dedup dropped=$label")
            label to ls.distinctBy { it.url }
        }.entries.toList().distinctBy { it.key.lowercase() }
    }
    var probedQualities by remember { mutableStateOf<Map<ExtractorLink, List<ProbedQuality>>>(emptyMap()) }
    LaunchedEffect(Unit) {
        val launched = mutableSetOf<String>()
        snapshotFlow { normalizedState.value }.collect { current -> current.filter { launched.add(it.url) }.forEach { link -> launch { probedQualities = probedQualities + (link to QualityProbe.probeVideoQualities(link)) } } }
    }
    fun qualityBucket(height: Int, width: Int = 0): Int = maxOf(height.takeIf { it > 0 }?.let(::heightToQualitiesInt) ?: 0, when { width >= 3840 -> 2160; width >= 1920 -> 1080; width >= 1280 -> 720; width >= 854 -> 480; else -> 0 })
    fun qualityLabel(bucket: Int) = when (bucket) { 2160 -> "2160p"; 1080 -> "1080p"; 720 -> "720p"; 480 -> "480p"; else -> "${bucket}p" }
    fun chooseBest(options: List<QualityOption>) = options.withIndex().sortedWith(compareByDescending<IndexedValue<QualityOption>> { it.value.estimatedSizeBytes ?: 0L }.thenBy { SourceGroups.serverTier(SourceGroups.serverToken(it.value.link.name, it.value.link.url)) }.thenBy { it.index }).first().value
    fun buildQualityOptions(sectionLinks: List<ExtractorLink>): List<QualityOption> {
        val direct = sectionLinks.filter { getActualLinkType(it) != "HLS" }.map { link ->
            val height = (parseQualityHeight(link.name) ?: link.effectiveQuality()).takeIf { it > 0 && it != Qualities.Unknown.value } ?: 0; val bucket = qualityBucket(height)
            QualityOption("${link.url}|direct:$bucket", if (bucket > 0) qualityLabel(bucket) else "Original Quality", 0, height, link, link.url, null)
        }.groupBy { if (it.height > 0) heightToQualitiesInt(it.height) else 0 }.values.map(::chooseBest)
        val hls = sectionLinks.filter { getActualLinkType(it) == "HLS" }
        val resolved = hls.flatMap { link -> probedQualities[link].orEmpty().mapNotNull { p -> val h = p.height.takeIf { it > 0 } ?: p.measuredLabel?.let(::parseQualityHeight); h?.let { q -> val b=qualityBucket(q,p.width); QualityOption("${link.url}|${p.selectionKey}", if (p.width > 0 && b != heightToQualitiesInt(q)) "${p.width}×$q (${qualityLabel(b)})" else qualityLabel(b), 0, b, link, p.variantUrl, p.estimatedSizeBytes) } } }
        val byTier = resolved.groupBy { heightToQualitiesInt(it.height) }.values.map(::chooseBest).toMutableList()
        if (hls.isNotEmpty() && byTier.isNotEmpty()) byTier += QualityOption("${hls.first().url}|auto", "Auto (best: ${qualityLabel(byTier.maxOf { it.height })})", 0, 0, hls.first(), hls.first().url, byTier.maxOfOrNull { it.estimatedSizeBytes ?: 0L })
        return (direct + byTier).sortedByDescending { it.height }.distinctBy { if (it.height > 0) "tier:${heightToQualitiesInt(it.height)}" else it.label }.ifEmpty { sectionLinks.map { QualityOption("${it.url}|direct", "Original Quality", 0, 0, it, it.url, null) } }
    }
    val languages = remember(rawLanguages, probedQualities) {
        val passing = rawLanguages.filter { (_, sectionLinks) ->
            val heights = buildQualityOptions(sectionLinks).map { it.height }
            heights.any { it >= 720 } && heights.any { it >= 1080 }
        }
        // A failed or incomplete probe must never make the sheet unusable.
        (passing.ifEmpty { rawLanguages }).also { selected ->
            android.util.Log.e("QUALITY_UI", "languages=[${selected.joinToString(", ") { (label, ls) -> "$label×${ls.distinctBy { link -> SourceGroups.serverToken(link.name, link.url) }.size}" }}]")
        }
    }
    val candidateLinks = normalized.filter { link -> chosenLanguage?.let { selected -> link.languageSet(originalLanguage).any { it.equals(selected, true) } } == true }
    val qualityOptions = remember(candidateLinks, probedQualities) { buildQualityOptions(candidateLinks).map { it.copy(id = "${it.link.url}|${it.label}") } }
    val selectedOption = qualityOptions.firstOrNull { it.height !in downloadedHeights } ?: qualityOptions.firstOrNull()
    val measuredSizes = remember { mutableStateMapOf<String, Long>() }
    val sampledIds = remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(sheetStep, chosenLanguage, qualityOptions.map { it.id }) {
        if (sheetStep != 2) return@LaunchedEffect
        coroutineScope { qualityOptions.filter { it.id !in sampledIds.value }.map { option -> launch { val size = withTimeoutOrNull(20_000L) { if (getActualLinkType(option.link) == "HLS") QualityProbe.sampleVariantSize(option.link, option.variantUrl) else getActualFileSize(option.link) }; if (size != null && size > MIN_REAL_FILE_SIZE_BYTES) measuredSizes[option.id] = size; sampledIds.value += option.id; android.util.Log.e("QUALITY_UI", "size settled id=${option.id} sampled=${size != null}") } }.joinAll() }
    }
    fun download(option: QualityOption) { val isHls = getActualLinkType(option.link) == "HLS"; val realUrl = if (isHls) cleanDownloadUrl(option.link.url) else cleanDownloadUrl(option.variantUrl); val variant = if (isHls && option.height > 0 && option.variantUrl != option.link.url) option.variantUrl else option.link.extractorData; val link = if (realUrl != option.link.url || variant != option.link.extractorData || option.height > 0 && !isHls) ExtractorLink(option.link.source, option.link.name, realUrl, option.link.referer, heightToQualitiesInt(option.height), option.link.headers, variant, option.link.type, option.link.audioTracks) else option.link; onDownload(link, option.height, measuredSizes[option.id] ?: option.estimatedSizeBytes ?: 0L) }
    BackHandler(sheetStep == 2) { sheetStep = 1; chosenLanguage = null }
    Column(Modifier.fillMaxWidth().background(Color(0xFF121212)).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))) {
        Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) { if (sheetStep == 2) IconButton(onClick = { sheetStep = 1; chosenLanguage = null }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", tint = Color.White) }; Text("Download Options${chosenLanguage?.let { " · $it" }.orEmpty()}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
        }
        if (sheetStep == 1) {
            if (languages.isEmpty()) CircularProgressIndicator(Modifier.padding(16.dp), color = Color(0xFFE50914)) else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(languages, key = { it.key.lowercase() }) { (label, ls) ->
                    val versions = ls.map { SourceGroups.displayName(SourceGroups.serverToken(it.name, it.url)) }.distinct().sortedBy { SourceGroups.serverTier(SourceGroups.serverToken(it, it)) }
                    Row(Modifier.fillMaxWidth().clickable { chosenLanguage = label; sheetStep = 2 }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold); Text("${buildQualityOptions(ls).distinctBy { it.label }.size} qualities · ${versions.take(3).joinToString(", ")}${if (versions.size > 3) " +${versions.size - 3} more" else ""}", color = Color.Gray, fontSize = 13.sp) }; Icon(Icons.Default.KeyboardArrowRight, "Choose", tint = Color.White) }
                }
            }
        } else {
            if (qualityOptions.isEmpty()) Text("Detecting available qualities…", color = Color.Gray, modifier = Modifier.padding(16.dp)) else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(qualityOptions, key = { it.id }) { option ->
                    val downloaded = option.height in downloadedHeights; val measured = measuredSizes[option.id]?.takeIf { it > 0L }; val quality = if (option.width > 0 && option.height > 0) "${option.width}×${option.height} (${option.label})" else option.label; val size = measured?.let(::formatFileSize) ?: if (option.id in sampledIds.value) "size unavailable" else "measuring …"; val text = "$quality · via ${SourceGroups.displayName(SourceGroups.serverToken(option.link.name, option.link.url))} · $size"
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF1A1A1A)).clickable(enabled = !downloaded) { download(option) }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold); if (downloaded) Text("Downloaded", color = Color(0xFFE50914), fontSize = 11.sp) } }
                }
            }
        }
    }
}
