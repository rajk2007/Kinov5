package com.lagradost.cloudstream3.ui.result

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ProbedQuality
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.QualityProbe
import com.lagradost.cloudstream3.utils.SubtitleHelper
import com.lagradost.cloudstream3.utils.downloader.cleanDownloadUrl
import com.lagradost.cloudstream3.utils.formatFileSize
import com.lagradost.cloudstream3.utils.getActualLinkType
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.ui.player.merge.SourceGroups
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL

private val deadServers = listOf("10gbps", "10 gbps")
private const val MIN_REAL_FILE_SIZE_BYTES = 1_000_000L
private val languageVocabulary = listOf("hindi", "english", "tamil", "telugu", "malayalam", "kannada", "bengali", "marathi", "gujarati", "punjabi", "urdu", "arabic", "french", "german", "spanish", "japanese", "korean", "chinese", "russian", "italian", "portuguese", "turkish", "thai", "indonesian")
private enum class SizeProbeState { PROBING, UNAVAILABLE }

private suspend fun getActualFileSize(link: ExtractorLink): Long? = withContext(Dispatchers.IO) {
    runCatching {
        fun read(method: String, range: String? = null): Long? {
            val c = (URL(link.url).openConnection() as HttpURLConnection).apply {
                requestMethod = method; connectTimeout = 5_000; readTimeout = 5_000; instanceFollowRedirects = true
                link.getAllHeaders().forEach { (key, value) -> setRequestProperty(key, value) }
                if (range != null) setRequestProperty("Range", range)
            }
            return try {
                c.connect()
                if (c.contentType?.startsWith("text/html", true) == true) return null
                val total = c.getHeaderField("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull()
                val length = total ?: c.contentLengthLong.takeIf { it > 0 }
                if (length != null && length >= MIN_REAL_FILE_SIZE_BYTES) length else null
            } finally { c.disconnect() }
        }
        read("HEAD") ?: read("GET", "bytes=0-0") ?: read("GET")
    }.getOrNull()
}

fun parseQualityFromLegacyName(name: String): String? = Regex("""\.(\d{3,4}p)$""", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)
fun parseSizeFromLegacyName(name: String): String? = Regex("""(\d+\.?\d*\s*(?:GB|MB|KB))""", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)
private fun parseLabelSizeBytes(name: String): Long? = parseSizeFromLegacyName(name)?.let { raw ->
    val match = Regex("""(\d+(?:\.\d+)?)\s*(GB|MB|KB)""", RegexOption.IGNORE_CASE).find(raw) ?: return@let null
    val amount = match.groupValues[1].toDoubleOrNull() ?: return@let null
    val multiplier = when (match.groupValues[2].uppercase()) {
        "GB" -> 1024.0 * 1024.0 * 1024.0
        "MB" -> 1024.0 * 1024.0
        else -> 1024.0
    }
    (amount * multiplier).toLong().takeIf { it > 0L }
}
fun parseLegacyLinkName(name: String): Pair<String?, String?> = (parseQualityFromLegacyName(name) ?: parseQualityFromLinkName(name)) to parseSizeFromLegacyName(name)
fun parseKdesaLanguage(name: String): String? = Regex("""Orion\s*[·•.]\s*([A-Za-z][\w-]*)""", RegexOption.IGNORE_CASE).find(name)?.groupValues?.getOrNull(1)?.replaceFirstChar { it.uppercaseChar() }
fun parseKdesaQuality(name: String): String? = Regex("""\b(\d{3,4}p)\b""", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)

fun isCncProviderName(name: String?): Boolean = listOf("Netflix", "Prime Video", "Hotstar", "Disney").any { name?.contains(it, true) == true }
fun isKinoAllowedSource(name: String?): Boolean {
    if (name.isNullOrBlank()) return true
    val n = name.trim(); val lower = n.lowercase()
    if (isCncProviderName(n) || listOf("Vexon", "Orion", "playdrive", "hdstream4u").any { n.contains(it, true) }) return true
    if (listOf("vela", "atlas", "evion", "selfhost", "titan", "lyra").any { lower.contains(it) }) return false
    return languageVocabulary.any { lower == it || lower.startsWith("$it ") || lower.startsWith("$it·") } || lower in setOf("original", "anime", "bigbang")
}
fun filterKdesaLinks(links: List<ExtractorLink>): List<ExtractorLink> {
    val nonTorrent = links.filter { it.type != com.lagradost.cloudstream3.utils.ExtractorLinkType.TORRENT && it.type != com.lagradost.cloudstream3.utils.ExtractorLinkType.MAGNET }
    val allowed = nonTorrent.filter { isKinoAllowedSource(it.name) }
    return if (allowed.isNotEmpty()) allowed else nonTorrent
}
fun kdesaLanguageLabel(name: String): String? = when {
    name.trim().equals("Anime", true) || name.trim().equals("Anime Sub", true) -> "Japanese"
    name.trim().equals("Anime Dub", true) || name.trim().equals("Anime English", true) -> "English Dub"
    name.trim().equals("Original", true) || setOf("bigbang", "vexon", "evion", "selfhost", "vela", "titan", "atlas", "lyra").contains(name.trim().lowercase()) -> "Original"
    else -> null
}
fun kdesaSourceTier(name: String?): Int = when { name?.contains("Vexon", true) == true -> 0; name?.contains("Orion", true) == true -> 1; kdesaLanguageLabel(name.orEmpty()) != null -> 2; else -> 3 }
fun displayLinkName(name: String): String = kdesaLanguageLabel(name) ?: parseKdesaLanguage(name) ?: parseLegacyLinkName(name).let { (q, s) -> listOfNotNull(q, s).joinToString(" · ").ifBlank { name } }
fun parseQualityFromLinkName(name: String): String? = Regex("\\b(144|240|360|480|576|720|1080|1440|2160)p\\b|\\b4[kK]\\b", RegexOption.IGNORE_CASE).find(name)?.value?.let { if (it.equals("4k", true)) "4K" else it.lowercase() }
fun parseQualityHeight(name: String): Int? = parseQualityFromLinkName(name)?.let { if (it.equals("4K", true)) 2160 else it.removeSuffix("p").toIntOrNull() } ?: Regex("\\b\\d{3,5}[x×](\\d{3,5})\\b", RegexOption.IGNORE_CASE).find(name)?.groupValues?.getOrNull(1)?.toIntOrNull()
fun parseLanguageFromLinkName(name: String): String? = parseKdesaLanguage(name) ?: listOf("Hindi", "English", "Tamil", "Telugu", "Malayalam", "Kannada", "Bengali", "Marathi", "Gujarati", "Punjabi", "Urdu").firstOrNull { name.contains(it, true) }
fun normalizeLanguageName(raw: String?, fallback: String = "Audio"): String {
    val text = raw?.trim().orEmpty(); if (text.isEmpty()) return fallback
    SubtitleHelper.fromTagToEnglishLanguageName(text)?.let { return it }
    val known = languageVocabulary.map { it.replaceFirstChar(Char::uppercaseChar) } + listOf("Dual Audio", "Multi Audio", "Dubbed", "Subbed")
    return known.firstOrNull { text.contains(it, true) } ?: fallback
}
fun ExtractorLink.effectiveQuality(): Int = if (quality != Qualities.Unknown.value && quality != 0) quality else (parseKdesaQuality(name) ?: parseQualityFromLinkName(name))?.let(::getQualityFromName) ?: Qualities.Unknown.value
fun ExtractorLink.languageKey(originalLanguage: String? = null): String = kdesaLanguageLabel(name)?.let { if (it == "Original") originalLanguage ?: "Original" else it } ?: parseLanguageFromLinkName(name)?.let { normalizeLanguageName(it) } ?: originalLanguage?.takeIf { it.isNotBlank() } ?: "Original"

/** Compact, single-line language value used by the three-column details row. */
fun formatLanguageSummary(languages: List<String>): String {
    val ordered = languages.map(String::trim).filter(String::isNotEmpty)
    return when (ordered.size) {
        0 -> "—"
        1 -> ordered[0]
        2 -> "${ordered[0]}, ${ordered[1]}"
        else -> "${ordered[0]}, ${ordered[1]} +${ordered.size - 2}"
    }
}

/** Canonical rendition bucket. Width-aware labels are deliberately collapsed into one tier. */
fun canonicalQualityTier(name: String): String {
    val lower = name.lowercase()
    if (Regex("\\bauto\\b").containsMatchIn(lower)) return "Auto"
    val height = Regex("(\\d{3,5})[x×](\\d{3,5})").find(lower)?.groupValues?.getOrNull(2)?.toIntOrNull()
        ?: Regex("\\b(\\d{3,4})p\\b").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val width = Regex("(\\d{3,5})[x×](\\d{3,5})").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
    return when { lower.contains("4k") || lower.contains("uhd") || height != null && height >= 2160 || width != null && width >= 3840 -> "2160p"; height != null && height >= 1440 || width != null && width >= 2560 -> "1440p"; height != null && height >= 1080 || width != null && width >= 1920 -> "1080p"; height != null && height >= 720 || width != null && width >= 1280 -> "720p"; height != null && height >= 576 -> "576p"; height != null && height >= 480 -> "480p"; height != null && height > 0 -> "SD"; else -> "Auto" }
}

fun parseAllLanguagesFromLinkName(name: String, originalLanguage: String? = null): List<String> = parseAllLanguagesFromText(name, originalLanguage)

private fun parseAllLanguagesFromText(text: String, originalLanguage: String? = null): List<String> {
    val result = parseLanguageTokens(text).toMutableList()
    if (Regex("(?<![a-z])(?:org|original)(?![a-z])").containsMatchIn(text.lowercase())) {
        originalLanguage?.takeIf { it.isNotBlank() }?.let { result += parseLanguageTokens(it) }
    }
    return result.distinct()
}

data class QualityOption(val id: String, val label: String, val height: Int, val link: ExtractorLink, val variantUrl: String, val estimatedSizeBytes: Long? = null)

data class DownloadSheetSource(val provider: String, val option: QualityOption, val sizeText: String)

@Composable
fun DownloadOptionsSheet(
    links: List<ExtractorLink>, title: String = "", apiName: String = "", isMovie: Boolean = false,
    pageUrl: String? = null,
    originalLanguage: String? = null, downloadedHeights: Set<Int> = emptySet(),
    posterUrl: String? = null, metaYear: String? = null, metaGenres: List<String> = emptyList(), metaRating: String? = null,
    metaAgeCert: String? = null, metaRuntimeText: String? = null, metaSynopsis: String? = null, subtitleLanguages: List<String> = emptyList(),
    selectedCount: Int = 1, onDownload: (ExtractorLink, Int, Long) -> Unit, onDismiss: () -> Unit,
) {
    val red = Color(0xFFE50914); val bg = Color(0xFF0A0A0C); val dark = Color(0xFF1B1B1F)
    val normalized = remember(links, originalLanguage) { filterKdesaLinks(links.distinctBy { it.url }).filterNot { deadServers.any { server -> SourceGroups.serverToken(it.name, it.url).contains(server, true) } }.map { link -> if (link.effectiveQuality() != link.quality) ExtractorLink(link.source, link.name, link.url, link.referer, link.effectiveQuality(), link.headers, link.extractorData, link.type, link.audioTracks) else link } }
    var providerPageAudit by remember(pageUrl) { mutableStateOf(ProviderPageLanguageResult("not-recorded", emptyList())) }
    LaunchedEffect(pageUrl) {
        ProviderLanguageAudit.beginPageFetch()
        val pageAudit = if (pageUrl.isNullOrBlank()) {
            ProviderPageLanguageResult("page-url-missing", emptyList())
        } else withContext(Dispatchers.IO) {
            ProviderPageLanguageAudit.fetch(pageUrl)
        }
        providerPageAudit = pageAudit
        ProviderLanguageAudit.recordPageAudit(pageAudit)
    }
    var multiAudioLanguages by remember { mutableStateOf<Map<ExtractorLink, List<String>>>(emptyMap()) }
    var probedQualities by remember { mutableStateOf<Map<ExtractorLink, List<ProbedQuality>>>(emptyMap()) }
    val normalizedState = rememberUpdatedState(normalized)
    LaunchedEffect(Unit) { val seen = mutableSetOf<String>(); snapshotFlow { normalizedState.value }.collect { current -> current.filter { seen.add(it.url) }.forEach { link -> launch { QualityProbe.probeAudioLanguages(link).takeIf { it.isNotEmpty() }?.let { multiAudioLanguages = multiAudioLanguages + (link to it) }; probedQualities = probedQualities + (link to QualityProbe.probeVideoQualities(link)) } } } }
    val rawLanguageCandidates = normalized.map { link ->
        LinkCandidate(
            providerName = link.source,
            linkLabel = link.name,
            probeLabel = multiAudioLanguages[link]?.takeIf { it.isNotEmpty() }?.joinToString(" | "),
            resultTitle = title,
            url = link.url,
        )
    }
    val languageCandidates = remember(rawLanguageCandidates, providerPageAudit) {
        ProviderPageLanguageAudit.enrichCandidates(rawLanguageCandidates, providerPageAudit)
    }
    val candidateLanguages = languageCandidates.map(::languagesForCandidate)
    val languageUnion = buildLanguageUnion(languageCandidates)
    val detectedSubtitleLanguages = (subtitleLanguages + subtitleLanguagesForCandidates(languageCandidates)).distinct()
    LanguageUnionTrace.record(languageCandidates, candidateLanguages, languageUnion, detectedSubtitleLanguages)
    ProviderLanguageAudit.recordLoadedCandidates(languageCandidates)
    val languageMap = remember(normalized, multiAudioLanguages, title, originalLanguage) {
        val union = linkedMapOf<String, MutableList<ExtractorLink>>()
        normalized.forEachIndexed { index, link ->
            val langs = candidateLanguages.getOrElse(index) { listOf("Original") }
            val height = parseQualityHeight(link.name) ?: link.effectiveQuality().takeIf { it > 0 && it != Qualities.Unknown.value } ?: 0
            val size = parseSizeFromLegacyName(link.name) ?: "unknown"
            android.util.Log.d("QUALITY_UI", "${link.source}|${link.name}|${link.url}|langs=[${langs.joinToString(",")}]|height=$height|bucket=${canonicalQualityTier(link.name)}|size=$size")
            langs.forEach { union.getOrPut(it) { mutableListOf() } += link }
        }
        val ordered = linkedMapOf<String, MutableList<ExtractorLink>>()
        union.entries.sortedWith(compareBy { it.key.equals("Original", true) }).forEach { (key, value) -> ordered[key] = value.distinctBy { link -> link.url }.toMutableList() }
        ordered
    }
    val languages = languageUnion
    var selectedLanguage by remember(languages, originalLanguage) { mutableStateOf(languages.firstOrNull { it.equals("English", true) } ?: languages.firstOrNull { it.equals(originalLanguage, true) } ?: languages.firstOrNull()) }
    LaunchedEffect(languages, originalLanguage) { if (selectedLanguage !in languages) selectedLanguage = languages.firstOrNull { it.equals("English", true) } ?: languages.firstOrNull { it.equals(originalLanguage, true) } ?: languages.firstOrNull() }
    fun bucketHeight(label: String) = label.removeSuffix("p").toIntOrNull() ?: 0
    fun qualityOptionsFor(language: String?): List<QualityOption> {
        val candidates = languageMap[language].orEmpty(); val grouped = candidates.flatMap { link -> val direct = getActualLinkType(link) != "HLS"; if (direct) listOf(QualityOption("${link.url}|${canonicalQualityTier(link.name)}", canonicalQualityTier(link.name), bucketHeight(canonicalQualityTier(link.name)), link, link.url)) else probedQualities[link].orEmpty().mapNotNull { p -> val h = p.height.takeIf { it > 0 } ?: p.measuredLabel?.let(::parseQualityHeight) ?: return@mapNotNull null; QualityOption("${link.url}|${p.selectionKey}", canonicalQualityTier("${p.width}x$h"), bucketHeight(canonicalQualityTier("${p.width}x$h")), link, p.variantUrl, p.estimatedSizeBytes) } }.groupBy { it.label }.values.map { options -> options.sortedWith(compareByDescending<QualityOption> { it.estimatedSizeBytes ?: 0L }.thenBy { SourceGroups.serverTier(SourceGroups.serverToken(it.link.name, it.link.url)) }).first() }.sortedByDescending { if (it.label == "Auto") -1 else it.height }
        return grouped.ifEmpty { candidates.map { QualityOption("${it.url}|Auto", "Auto", 0, it, it.url) }.distinctBy { it.link.url } }
    }
    var options by remember { mutableStateOf(emptyList<QualityOption>()) }; LaunchedEffect(selectedLanguage, probedQualities, languageMap) { options = qualityOptionsFor(selectedLanguage) }
    var selectedLabel by remember { mutableStateOf("1080p") }; LaunchedEffect(options) { selectedLabel = if (options.any { it.label == selectedLabel }) selectedLabel else options.firstOrNull { it.label == "1080p" }?.label ?: options.filter { it.height < 1080 }.maxByOrNull { it.height }?.label ?: options.firstOrNull()?.label.orEmpty() }
    val selectedOption = options.firstOrNull { it.label == selectedLabel } ?: options.firstOrNull()
    val measuredSizes = remember { mutableStateMapOf<String, Long>() }
    val sampledIds = remember { mutableStateOf(emptySet<String>()) }
    val sizeProbeStates = remember { mutableStateMapOf<String, SizeProbeState>() }
    LaunchedEffect(selectedLanguage, options) {
        coroutineScope {
            options.filter {
                it.id !in sampledIds.value && parseSizeFromLegacyName(it.link.name) == null
            }.map { option ->
                launch {
                    sizeProbeStates[option.id] = SizeProbeState.PROBING
                    var size: Long? = null
                    var attempts = 0
                    repeat(2) {
                        if (size == null) {
                            attempts += 1
                            size = withTimeoutOrNull(5_000L) {
                                if (getActualLinkType(option.link) == "HLS") {
                                    // A master-playlist bandwidth estimate is not a measured file size.
                                    if (option.variantUrl != option.link.url) {
                                        QualityProbe.sampleVariantSize(option.link, option.variantUrl)
                                    } else null
                                } else getActualFileSize(option.link)
                            }?.takeIf { it > MIN_REAL_FILE_SIZE_BYTES }
                        }
                    }
                    if (size != null) {
                        measuredSizes[option.id] = size!!
                        sizeProbeStates.remove(option.id)
                    } else {
                        sizeProbeStates[option.id] = SizeProbeState.UNAVAILABLE
                    }
                    sampledIds.value += option.id
                    android.util.Log.d("QUALITY_UI", "size settled id=${option.id} attempts=$attempts available=${size != null}")
                }
            }.joinAll()
        }
    }
    fun download(option: QualityOption) {
        val hls = getActualLinkType(option.link) == "HLS"
        val url = if (hls) cleanDownloadUrl(option.link.url) else cleanDownloadUrl(option.variantUrl)
        val link = if (url != option.link.url || !hls) ExtractorLink(
            option.link.source, option.link.name, url, option.link.referer, option.height,
            option.link.headers, option.variantUrl, option.link.type, option.link.audioTracks,
        ) else option.link
        val sizeBytes = parseLabelSizeBytes(option.link.name)
            ?: measuredSizes[option.id]
            ?: 0L
        onDownload(link, option.height, sizeBytes)
    }
    var sourceDialog by remember { mutableStateOf<QualityOption?>(null) }
    var languageDialog by remember { mutableStateOf(false) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val bottomBarInset = with(LocalDensity.current) { bottomBarHeightPx.toDp() } + 16.dp
    fun probeSizeText(option: QualityOption): String? = measuredSizes[option.id]?.let(::formatFileSize)
    fun sizeText(option: QualityOption): String = parseSizeFromLegacyName(option.link.name)
        ?.replace(Regex("\\s+"), " ")
        ?: probeSizeText(option)
        ?: if (sizeProbeStates[option.id] == SizeProbeState.PROBING || option.id !in sampledIds.value) "Checking size…" else "Size unavailable"
    fun summarySizeText(option: QualityOption?): String = option?.let {
        parseSizeFromLegacyName(it.link.name)?.replace(Regex("\\s+"), " ")
            ?: probeSizeText(it)
    } ?: "Size N/A"
    val compactRed = Color(0xFFE5232E); val cardBg = Color(0xFF101013); val secondary = Color(0xFF9A9AA0); val body = Color(0xFFC5C5CA)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxSheetHeight = maxHeight * .9f
        val maxSheetHeightPx = with(LocalDensity.current) { maxSheetHeight.roundToPx() }
        var topBarHeightPx by remember { mutableIntStateOf(0) }
        var contentNaturalHeightPx by remember { mutableIntStateOf(0) }
        val contentViewportBudgetPx = (maxSheetHeightPx - topBarHeightPx - bottomBarHeightPx).coerceAtLeast(0)
        val contentNeedsScroll = contentNaturalHeightPx > contentViewportBudgetPx && contentViewportBudgetPx > 0
        Column(
            Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Color(0xFF0D0D10)),
        ) {
            Box(
                Modifier.fillMaxWidth().padding(top = 16.dp).onSizeChanged { topBarHeightPx = it.height },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(56.dp, 5.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = .6f))) }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            ) {
                Column(
                    Modifier.fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = if (contentNeedsScroll) bottomBarInset else 0.dp)
                        .onSizeChanged { contentNaturalHeightPx = it.height },
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
            if (posterUrl != null) Row(
                Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = posterUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(107.dp, 136.dp).clip(RoundedCornerShape(12.dp))
                        .border(1.dp, compactRed.copy(alpha = .2f), RoundedCornerShape(12.dp)),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    listOfNotNull(metaYear, metaGenres.takeIf { it.isNotEmpty() }?.joinToString(", "))
                        .takeIf { it.isNotEmpty() }
                        ?.let { Text(it.joinToString(" • "), color = Color(0xFFB0B0B5), fontSize = 12.sp, maxLines = 1) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        metaRating?.let { Text("★ $it", color = Color(0xFFF5B93E), fontSize = 14.sp, maxLines = 1) }
                        metaAgeCert?.let { Text(it, color = body, fontSize = 11.sp, modifier = Modifier.background(Color(0xFF1E1E22), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 4.dp), maxLines = 1) }
                        metaRuntimeText?.let { Text("◷ $it", color = Color.White, fontSize = 14.sp, maxLines = 1) }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle(Icons.Default.Headphones, "Audio Languages", null)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        languages.forEach { lang ->
                            val chosen = lang == selectedLanguage
                            Row(
                                Modifier.height(36.dp).clip(RoundedCornerShape(18.dp))
                                    .background(if (chosen) compactRed.copy(alpha = .08f) else Color.Transparent)
                                    .border(if (chosen) 1.5.dp else 1.dp, if (chosen) compactRed else Color(0xFF2A2A2E), RoundedCornerShape(18.dp))
                                    .combinedClickable(onClick = { selectedLanguage = lang })
                                    .padding(start = 14.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(lang, color = Color.White, fontSize = 13.sp, fontWeight = if (chosen) FontWeight.Medium else FontWeight.Normal)
                                if (chosen) {
                                    Spacer(Modifier.width(8.dp))
                                    Box(Modifier.size(18.dp).clip(CircleShape).background(compactRed), contentAlignment = Alignment.Center) {
                                        Text("✓", color = Color.White, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                    if (languages.size > 3) {
                        Box(Modifier.size(36.dp).clip(CircleShape).border(1.dp, Color(0xFF2A2A2E), CircleShape).combinedClickable(onClick = { languageDialog = true }), contentAlignment = Alignment.Center) {
                            Text("›", color = secondary, fontSize = 22.sp)
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle(Icons.Default.Star, "Video Quality", null)
                if (options.isEmpty()) CircularProgressIndicator(color = compactRed) else options.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { option ->
                            val chosen = option.label == selectedLabel
                            val displayedSize = sizeText(option)
                            QualityCard(
                                option, chosen, displayedSize, compactRed, Modifier.weight(1f),
                                { selectedLabel = option.label }, { sourceDialog = option },
                                unavailable = displayedSize == "Size unavailable",
                            )
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.Top) {
                Detail(Icons.Default.AccessTime, "Duration", metaRuntimeText ?: "—", Modifier.weight(1f))
                Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0xFF232328)))
                Detail(Icons.Default.Language, "Languages", formatLanguageSummary(languages), Modifier.weight(1f))
                Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0xFF232328)))
                Detail(Icons.Default.Subtitles, "Subtitles", detectedSubtitleLanguages.joinToString(", ").ifBlank { "None" }, Modifier.weight(1f))
            }
                }
            }
            Column(
            Modifier.fillMaxWidth().onSizeChanged { bottomBarHeightPx = it.height }
                .background(Color(0xFF0D0D10)).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(summarySizeText(selectedOption), color = compactRed, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(" · ${if (isMovie) "1 movie selected" else "$selectedCount episodes selected"}", color = Color(0xFF8A8A90), fontSize = 12.sp, maxLines = 1)
            }
            Button(onClick = { selectedOption?.let(::download) }, modifier = Modifier.fillMaxWidth().height(52.dp).background(Brush.horizontalGradient(listOf(compactRed, Color(0xFFB3125E))), RoundedCornerShape(26.dp)), shape = RoundedCornerShape(26.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent)) {
                Icon(Icons.Default.Download, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp)); Text(if (isMovie) "Download Movie" else "Download $selectedCount Episodes", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        }
    }
        val dialogOption = sourceDialog
    if (dialogOption != null) {
        AlertDialog(
            onDismissRequest = { sourceDialog = null },
            title = { Text("${dialogOption.label} sources") },
            text = { Text("${SourceGroups.displayName(SourceGroups.serverToken(dialogOption.link.name, dialogOption.link.url))}\n${sizeText(dialogOption)}") },
            confirmButton = { TextButton(onClick = { sourceDialog = null; download(dialogOption) }) { Text("Download") } },
        )
    }
    if (languageDialog) {
        AlertDialog(
            onDismissRequest = { languageDialog = false },
            title = { Text("Audio language") },
            text = {
                Column {
                    languages.forEach { lang ->
                        TextButton(onClick = { selectedLanguage = lang; languageDialog = false }, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (lang == selectedLanguage) "●" else "○", color = if (lang == selectedLanguage) compactRed else secondary, fontSize = 20.sp)
                                Spacer(Modifier.width(12.dp)); Text(lang, color = Color.White, fontSize = 15.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
        )
    }
}

@Composable
private fun SectionTitle(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(title, color = Color(0xFFC8C8CC), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp)
    }
}

@Composable
private fun Detail(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Icon(icon, null, tint = Color(0xFF8E8EA8), modifier = Modifier.size(16.dp))
        Text(label.uppercase(), color = Color(0xFF9A9AA0), fontSize = 10.sp, maxLines = 1, softWrap = false)
        Text(
            value, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QualityCard(
    option: QualityOption,
    selected: Boolean,
    size: String,
    red: Color,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    unavailable: Boolean = false,
) {
    Column(
        modifier.height(84.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0xFF1A1214) else Color(0xFF101013))
            .border(if (selected) 1.5.dp else 1.dp, if (selected) red else Color(0xFF26262B), RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Text(option.label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            if (selected) Box(Modifier.size(18.dp).clip(CircleShape).background(red), contentAlignment = Alignment.Center) { Text("✓", color = Color.White, fontSize = 11.sp) }
            else Box(Modifier.size(14.dp).clip(CircleShape).border(1.5.dp, Color(0xFF3A3A40), CircleShape))
        }
        Text(
            size,
            color = if (unavailable) Color(0xFF6E6E76) else Color(0xFFC8C8CC),
            fontSize = 11.sp,
            fontStyle = if (unavailable) FontStyle.Italic else FontStyle.Normal,
            maxLines = if (unavailable) 2 else 1,
            softWrap = unavailable,
        )
    }
}
