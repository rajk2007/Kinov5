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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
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

/** Canonical rendition bucket. Width-aware labels are deliberately collapsed into one tier. */
fun canonicalQualityTier(name: String): String {
    val lower = name.lowercase()
    val height = Regex("(\\d{3,5})[x×](\\d{3,5})").find(lower)?.groupValues?.getOrNull(2)?.toIntOrNull()
        ?: Regex("\\b(\\d{3,4})p\\b").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val width = Regex("(\\d{3,5})[x×](\\d{3,5})").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
    return when { lower.contains("4k") || lower.contains("uhd") || height != null && height >= 2160 || width != null && width >= 3840 -> "2160p"; height != null && height >= 1440 || width != null && width >= 2560 -> "1440p"; height != null && height >= 1080 || width != null && width >= 1920 -> "1080p"; height != null && height >= 720 || width != null && width >= 1280 -> "720p"; height != null && height >= 576 -> "576p"; height != null && height >= 480 -> "480p"; height != null && height > 0 -> "SD"; else -> "Auto" }
}

fun parseAllLanguagesFromLinkName(name: String, originalLanguage: String? = null): List<String> = parseAllLanguagesFromText(name, originalLanguage)

private fun parseAllLanguagesFromText(text: String, originalLanguage: String? = null): List<String> {
    val lower = text.lowercase(); val result = mutableListOf<String>()
    languageVocabulary.forEach { token ->
        if (Regex("(?<![a-z])${Regex.escape(token)}(?![a-z])").containsMatchIn(lower)) result += normalizeLanguageName(token)
    }
    if (Regex("(?<![a-z])(?:mandarin|cantonese)(?![a-z])").containsMatchIn(lower)) result += "Chinese"
    if (Regex("(?<![a-z])(?:org|original)(?![a-z])").containsMatchIn(lower)) originalLanguage?.takeIf { it.isNotBlank() }?.let { result += normalizeLanguageName(it) }
    return result.distinct()
}

data class QualityOption(val id: String, val label: String, val height: Int, val link: ExtractorLink, val variantUrl: String, val estimatedSizeBytes: Long? = null)

data class DownloadSheetSource(val provider: String, val option: QualityOption, val sizeText: String)

@Composable
fun DownloadOptionsSheet(
    links: List<ExtractorLink>, title: String = "", apiName: String = "", isMovie: Boolean = false,
    originalLanguage: String? = null, downloadedHeights: Set<Int> = emptySet(),
    posterUrl: String? = null, metaYear: String? = null, metaGenres: List<String> = emptyList(), metaRating: String? = null,
    metaAgeCert: String? = null, metaRuntimeText: String? = null, metaSynopsis: String? = null, subtitleLanguages: List<String> = emptyList(),
    selectedCount: Int = 1, onDownload: (ExtractorLink, Int, Long) -> Unit, onDismiss: () -> Unit,
) {
    val red = Color(0xFFE50914); val bg = Color(0xFF0A0A0C); val dark = Color(0xFF1B1B1F)
    val normalized = remember(links, originalLanguage) { filterKdesaLinks(links.distinctBy { it.url }).filterNot { deadServers.any { server -> SourceGroups.serverToken(it.name, it.url).contains(server, true) } }.map { link -> if (link.effectiveQuality() != link.quality) ExtractorLink(link.source, link.name, link.url, link.referer, link.effectiveQuality(), link.headers, link.extractorData, link.type, link.audioTracks) else link } }
    var multiAudioLanguages by remember { mutableStateOf<Map<ExtractorLink, List<String>>>(emptyMap()) }
    var probedQualities by remember { mutableStateOf<Map<ExtractorLink, List<ProbedQuality>>>(emptyMap()) }
    val normalizedState = rememberUpdatedState(normalized)
    LaunchedEffect(Unit) { val seen = mutableSetOf<String>(); snapshotFlow { normalizedState.value }.collect { current -> current.filter { seen.add(it.url) }.forEach { link -> launch { QualityProbe.probeAudioLanguages(link).takeIf { it.isNotEmpty() }?.let { multiAudioLanguages = multiAudioLanguages + (link to it) }; probedQualities = probedQualities + (link to QualityProbe.probeVideoQualities(link)) } } } }
    fun ExtractorLink.languageSet(): List<String> {
        val audioLabels = multiAudioLanguages[this].orEmpty()
        val fromAudio = audioLabels.flatMap { parseAllLanguagesFromText(it, originalLanguage) }.distinct()
        if (fromAudio.isNotEmpty()) return fromAudio
        val fromLabel = parseAllLanguagesFromLinkName(name, originalLanguage)
        if (fromLabel.isNotEmpty()) return fromLabel
        val fromTitle = parseAllLanguagesFromText(title, originalLanguage)
        return if (fromTitle.size == 1) fromTitle else listOf("Original")
    }
    val languageMap = remember(normalized, multiAudioLanguages, title, originalLanguage) {
        val union = linkedMapOf<String, MutableList<ExtractorLink>>()
        normalized.forEach { link ->
            val langs = link.languageSet()
            val height = parseQualityHeight(link.name) ?: link.effectiveQuality().takeIf { it > 0 && it != Qualities.Unknown.value } ?: 0
            val size = parseSizeFromLegacyName(link.name) ?: "unknown"
            android.util.Log.d("QUALITY_UI", "${link.source}|${link.name}|${link.url}|langs=[${langs.joinToString(",")}]|height=$height|bucket=${canonicalQualityTier(link.name)}|size=$size")
            langs.forEach { union.getOrPut(it) { mutableListOf() } += link }
        }
        val ordered = linkedMapOf<String, MutableList<ExtractorLink>>()
        union.entries.sortedWith(compareBy { it.key.equals("Original", true) }).forEach { (key, value) -> ordered[key] = value.distinctBy { link -> link.url }.toMutableList() }
        ordered
    }
    val languages = languageMap.keys.toList()
    var selectedLanguage by remember(languages, originalLanguage) { mutableStateOf(languages.firstOrNull { it.equals("English", true) } ?: languages.firstOrNull { it.equals(originalLanguage, true) } ?: languages.firstOrNull()) }
    LaunchedEffect(languages, originalLanguage) { if (selectedLanguage !in languages) selectedLanguage = languages.firstOrNull { it.equals("English", true) } ?: languages.firstOrNull { it.equals(originalLanguage, true) } ?: languages.firstOrNull() }
    fun bucketHeight(label: String) = label.removeSuffix("p").toIntOrNull() ?: 0
    fun qualityOptionsFor(language: String?): List<QualityOption> {
        val candidates = languageMap[language].orEmpty(); val grouped = candidates.flatMap { link -> val direct = getActualLinkType(link) != "HLS"; if (direct) listOf(QualityOption("${link.url}|${canonicalQualityTier(link.name)}", canonicalQualityTier(link.name), bucketHeight(canonicalQualityTier(link.name)), link, link.url)) else probedQualities[link].orEmpty().mapNotNull { p -> val h = p.height.takeIf { it > 0 } ?: p.measuredLabel?.let(::parseQualityHeight) ?: return@mapNotNull null; QualityOption("${link.url}|${p.selectionKey}", canonicalQualityTier("${p.width}x$h"), bucketHeight(canonicalQualityTier("${p.width}x$h")), link, p.variantUrl, p.estimatedSizeBytes) } }.groupBy { it.label }.values.map { options -> options.sortedWith(compareByDescending<QualityOption> { it.estimatedSizeBytes ?: 0L }.thenBy { SourceGroups.serverTier(SourceGroups.serverToken(it.link.name, it.link.url)) }).first() }.sortedByDescending { if (it.label == "Auto") -1 else it.height }
        return grouped.ifEmpty { candidates.map { QualityOption("${it.url}|Auto", "Auto", 0, it, it.url) }.distinctBy { it.link.url } }
    }
    var options by remember { mutableStateOf(emptyList<QualityOption>()) }; LaunchedEffect(selectedLanguage, probedQualities, languageMap) { options = qualityOptionsFor(selectedLanguage) }
    var selectedLabel by remember { mutableStateOf("1080p") }; LaunchedEffect(options) { selectedLabel = if (options.any { it.label == selectedLabel }) selectedLabel else options.firstOrNull { it.label == "1080p" }?.label ?: options.filter { it.height < 1080 }.maxByOrNull { it.height }?.label ?: options.firstOrNull()?.label.orEmpty() }
    val selectedOption = options.firstOrNull { it.label == selectedLabel } ?: options.firstOrNull(); val measuredSizes = remember { mutableStateMapOf<String, Long>() }; val sampledIds = remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(selectedLanguage, options) { coroutineScope { options.filter { it.id !in sampledIds.value }.map { option -> launch { val size = withTimeoutOrNull(20_000) { if (getActualLinkType(option.link) == "HLS") QualityProbe.sampleVariantSize(option.link, option.variantUrl) else getActualFileSize(option.link) }; if (size != null && size > MIN_REAL_FILE_SIZE_BYTES) measuredSizes[option.id] = size; sampledIds.value += option.id; android.util.Log.d("QUALITY_UI", "size sampled/settled id=${option.id} sampled=${size != null}") } }.joinAll() } }
    fun download(option: QualityOption) { val hls = getActualLinkType(option.link) == "HLS"; val url = if (hls) cleanDownloadUrl(option.link.url) else cleanDownloadUrl(option.variantUrl); val link = if (url != option.link.url || !hls) ExtractorLink(option.link.source, option.link.name, url, option.link.referer, option.height, option.link.headers, option.variantUrl, option.link.type, option.link.audioTracks) else option.link; onDownload(link, option.height, measuredSizes[option.id] ?: option.estimatedSizeBytes ?: 0L) }
    var aboutExpanded by remember { mutableStateOf(false) }; var sourceDialog by remember { mutableStateOf<QualityOption?>(null) }
    val scroll = rememberScrollState(); Column(Modifier.fillMaxWidth().background(bg).verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Box(Modifier.size(64.dp, 5.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFB0B0B0))) }
        if (posterUrl != null) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { AsyncImage(model = posterUrl, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.size(128.dp, 200.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, red, RoundedCornerShape(16.dp))); Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold); listOfNotNull(metaYear, metaGenres.takeIf { it.isNotEmpty() }?.joinToString(", ")).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" • "), color = Color(0xFFB8B8B8)) }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { metaRating?.let { Text("★ $it/10", color = Color.White) }; metaAgeCert?.let { Text(it, color = Color.White, modifier = Modifier.background(Color(0xFF2A2A2E), RoundedCornerShape(6.dp)).padding(7.dp, 3.dp)) }; metaRuntimeText?.let { Text(it, color = Color.White) } } } }
        SectionTitle(Icons.Default.Headphones, "Audio Languages", "Choose audio language")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) { languages.forEach { lang -> val chosen = lang == selectedLanguage; Box(Modifier.height(44.dp).clip(RoundedCornerShape(24.dp)).background(if (chosen) red.copy(alpha = .18f) else Color(0xFF1E1E22)).border(1.dp, if (chosen) red else Color(0xFF3A3A3E), RoundedCornerShape(24.dp)).combinedClickable(onClick = { selectedLanguage = lang }).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) { Text(lang, color = Color.White, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal) } } }
        SectionTitle(Icons.Default.Star, "Video Quality", "Choose quality")
        if (options.isEmpty()) CircularProgressIndicator(color = red) else options.chunked(3).forEach { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { option -> val chosen = option.label == selectedLabel; val size = measuredSizes[option.id]?.let(::formatFileSize) ?: if (option.id in sampledIds.value) "size unknown" else "measuring…"; QualityCard(option, chosen, size, red, Modifier.weight(1f), { selectedLabel = option.label }, { sourceDialog = option }) }; repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } } }
        SectionTitle(Icons.Default.Movie, "Movie Details", null)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Detail(Icons.Default.AccessTime, "Duration", metaRuntimeText); Detail(Icons.Default.Language, "Languages", languages.joinToString(", ")); if (subtitleLanguages.isNotEmpty()) Detail(Icons.Default.Subtitles, "Subtitles", subtitleLanguages.joinToString(", ")) }
        if (metaSynopsis != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1A1A1E)).border(1.dp, Color(0xFF333338), RoundedCornerShape(16.dp)).padding(16.dp), verticalAlignment = Alignment.Top) { Icon(Icons.Default.Star, null, tint = Color(0xFFFFA000)); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text("About This Movie", color = Color.White, fontWeight = FontWeight.Bold); Text(metaSynopsis, color = Color(0xFFB8B8B8), maxLines = if (aboutExpanded) Int.MAX_VALUE else 2) }; Text(if (aboutExpanded) "⌃" else "›", color = Color.White, fontSize = 24.sp, modifier = Modifier.combinedClickable(onClick = { aboutExpanded = !aboutExpanded })) }
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Info, null, tint = Color(0xFFB8B8B8)); Spacer(Modifier.width(8.dp)); Column { Text("Estimated size: ${selectedOption?.let { measuredSizes[it.id]?.let(::formatFileSize) ?: if (it.id in sampledIds.value) "size unknown" else "measuring…" } ?: "size unknown"}", color = Color(0xFFE50914), fontWeight = FontWeight.Bold); Text(if (isMovie) "1 movie selected" else "$selectedCount episodes selected", color = Color(0xFFB8B8B8)) } }
        Button(onClick = { selectedOption?.let(::download) }, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(28.dp), colors = ButtonDefaults.buttonColors(containerColor = red)) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(10.dp)); Text(if (isMovie) "Download Movie" else "Download $selectedCount Episodes", fontWeight = FontWeight.Bold) }
        IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
    }
    sourceDialog?.let { option -> AlertDialog(onDismissRequest = { sourceDialog = null }, title = { Text("${option.label} sources") }, text = { Text("${SourceGroups.displayName(SourceGroups.serverToken(option.link.name, option.link.url))}\n${measuredSizes[option.id]?.let(::formatFileSize) ?: "size unknown"}") }, confirmButton = { TextButton(onClick = { sourceDialog = null; download(option) }) { Text("Download") } }) }
}

@Composable private fun SectionTitle(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(28.dp)); Spacer(Modifier.width(10.dp)); Column { Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold); subtitle?.let { Text(it, color = Color.Gray, fontSize = 14.sp) } } } }
@Composable private fun Detail(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String?) { if (value != null) Column(Modifier.widthIn(min = 80.dp).padding(end = 8.dp)) { Icon(icon, null, tint = Color(0xFFB8B8B8)); Text(label, color = Color.Gray, fontSize = 12.sp); Text(value, color = Color.White, maxLines = 2) } }
@Composable private fun QualityCard(option: QualityOption, selected: Boolean, size: String, red: Color, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit) { Column(modifier.widthIn(min = 92.dp).height(120.dp).clip(RoundedCornerShape(14.dp)).background(if (selected) red.copy(alpha = .14f) else Color(0xFF1B1B1F)).border(if (selected) 2.dp else 1.dp, if (selected) red else Color(0xFF36363A), RoundedCornerShape(14.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) { Text(option.label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold); Text(when (option.label) { "2160p" -> "4K Ultra HD"; "1440p" -> "QHD"; "1080p" -> "Full HD"; "720p" -> "HD"; "576p", "480p", "SD" -> "SD"; else -> "Best Available" }, color = Color.Gray, fontSize = 11.sp, modifier = Modifier.background(Color(0xFF2E2E33), RoundedCornerShape(5.dp)).padding(5.dp, 2.dp)); Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Download, null, tint = red, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)); Text(if (option.label == "Auto") "" else size, color = Color.LightGray, fontSize = 10.sp) } } }
