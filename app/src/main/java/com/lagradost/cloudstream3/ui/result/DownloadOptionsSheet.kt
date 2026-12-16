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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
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

private suspend fun getActualFileSize(link: ExtractorLink): Long? = withContext(Dispatchers.IO) {
    runCatching {
        (URL(link.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 5_000
            readTimeout = 5_000
            instanceFollowRedirects = true
            link.getAllHeaders().forEach { (key, value) -> setRequestProperty(key, value) }
        }.let { connection ->
            try {
                connection.connect()
                connection.contentLengthLong.takeIf { it > 0L }
            } finally {
                connection.disconnect()
            }
        }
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

@Composable
fun DownloadOptionsSheet(
    links: List<ExtractorLink>,
    title: String = "",
    apiName: String = "",
    isMovie: Boolean = false,
    originalLanguage: String? = null,
    downloadedHeights: Set<Int> = emptySet(),
    onDownload: (ExtractorLink, Int, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val normalized = remember(links) {
        filterKdesaLinks(links).map { link ->
            if (link.effectiveQuality() != link.quality) ExtractorLink(link.source, link.name, link.url, link.referer, link.effectiveQuality(), link.headers, link.extractorData, link.type, link.audioTracks) else link
        }
    }
    // V56: a Vexon link is ONE multi-audio stream — its languages
    // (Hindi, Tamil, Telugu, Malayalam, ...) are inside the manifest's
    // audio tracks, never in the link name. Read them from the manifest
    // (the quality probe already fetches it) and expand the link into
    // ONE ROW PER LANGUAGE, so the sheet shows every language Vexon
    // really has — exactly like the original app's player track list.
    // A Vexon "Original" track is re-keyed onto the original-language row
    // (ONE such tab, merged with BigBang); links whose manifest cannot be
    // read fall back to the old single original-language row.
    var multiAudioLanguages by remember(links) { mutableStateOf<Map<ExtractorLink, List<String>>>(emptyMap()) }
    LaunchedEffect(links) {
        // V60: EVERY link is probed now, not just Vexon-named ones — CNC
        // Verse's sources ("Netflix", "Prime Video", "Hotstar", "Disney")
        // carry their languages in the stream's audio tracks exactly like
        // Vexon did. Single-audio manifests return nothing and keep their
        // plain row; the probe fails fast on non-HLS links.
        normalized.forEach { link ->
            val langs = QualityProbe.probeAudioLanguages(link)
            if (langs.isNotEmpty()) multiAudioLanguages = multiAudioLanguages + (link to langs)
        }
    }
    // V53: re-keyed on originalLanguage so the chips relabel when the TMDB
    // lookup resolves after the sheet opened. V56: re-keyed on
    // multiAudioLanguages too, so the Vexon language tabs appear as soon
    // as its manifest has been read. V57: the tab ORDER is the user's
    // source priority — Vexon's own languages first, then Orion's (its
    // language is in the link name), then the original-language row
    // (BigBang, plus Vexon's "Original" track), and the pure
    // single-language rows last; alphabetical inside each tier. An
    // ordered map keeps that order in the tab row, and the FIRST tab is
    // selected on open, so the Vexon languages are right there — the
    // user never has to tap anything to find them.
    // V98: preserve the source/version boundary before grouping audio languages.
    // The old sheet grouped every link by language first, so sibling files from
    // Kino V1/V2/V3 were mixed and the quality list for non-original languages
    // inherited only one provider's top tier.
    val versionSections = remember(normalized, originalLanguage, multiAudioLanguages) {
        normalized
            .groupBy { link -> SourceGroups.serverToken(link.name, link.url) }
            .map { (server, versionLinks) ->
                val languageRows = versionLinks.flatMap { link ->
                    val tracks = multiAudioLanguages[link].orEmpty()
                    if (tracks.isEmpty()) {
                        listOf(link.languageKey(originalLanguage) to link.languageKey(originalLanguage))
                    } else {
                        tracks.map { track ->
                            val language = if (track.equals("Original", ignoreCase = true)) {
                                originalLanguage?.takeIf { it.isNotBlank() } ?: "Original"
                            } else normalizeLanguageName(track, fallback = originalLanguage ?: "Original")
                            val label = if (tracks.size > 1) "$language + Multiple" else language
                            language to label
                        }
                    }
                }
                val languages = languageRows
                    .groupBy({ it.first.lowercase() }, { it.second })
                    .map { (key, labels) ->
                        val label = labels.firstOrNull { it.startsWith("Hindi", ignoreCase = true) }
                            ?: labels.firstOrNull().orEmpty()
                        val links = versionLinks.filter { link ->
                            val tracks = multiAudioLanguages[link].orEmpty()
                            if (tracks.isEmpty()) {
                                link.languageKey(originalLanguage).equals(key, ignoreCase = true)
                            } else {
                                tracks.any { track ->
                                    val language = if (track.equals("Original", ignoreCase = true)) {
                                        originalLanguage?.takeIf { it.isNotBlank() } ?: "Original"
                                    } else normalizeLanguageName(track, fallback = originalLanguage ?: "Original")
                                    language.equals(key, ignoreCase = true)
                                }
                            }
                        }.distinctBy { it.url }
                        DownloadLanguageSection(key, label, links)
                    }
                    .sortedWith(compareBy({ !it.label.startsWith("Hindi", ignoreCase = true) }, { it.label.lowercase() }))
                DownloadVersionSection(server, SourceGroups.displayName(server), SourceGroups.serverTier(server), languages)
            }
            .sortedWith(compareBy({ it.tier }, { it.label.lowercase() }))
    }

    // V37/V98: probe every link once per sheet open. Each version-language
    // section below filters this same cache to its own files only.
    var probedQualities by remember(links) { mutableStateOf<Map<ExtractorLink, List<ProbedQuality>>>(emptyMap()) }
    val isProbing = remember(normalized, probedQualities) {
        normalized.any { it !in probedQualities }
    }

    LaunchedEffect(links) {
        android.util.Log.e("QUALITY_UI", "title=$title type=${if (isMovie) "Movie" else "Episode"} api=$apiName")
        android.util.Log.e("QUALITY_UI", "links count=${normalized.size}")
        android.util.Log.e("QUALITY_UI", "versions=${versionSections.map { it.label to it.languages.map { language -> language.label to language.links.size } }}")
        val results = Channel<Pair<ExtractorLink, List<ProbedQuality>>>(Channel.UNLIMITED)
        try {
            val pending = normalized.map { link ->
                async {
                    android.util.Log.e("QUALITY_UI", "probing url=${link.url} type=${getActualLinkType(link)}")
                    results.send(link to QualityProbe.probeVideoQualities(link))
                }
            }
            val probed = linkedMapOf<ExtractorLink, List<ProbedQuality>>()
            repeat(pending.size) {
                val (link, qualities) = results.receive()
                probed[link] = qualities
                probedQualities = probed.toMap()
            }
        } finally {
            results.close()
        }
    }

    fun buildQualityOptions(sectionLinks: List<ExtractorLink>): List<QualityOption> {
        val options = sectionLinks.flatMap { link ->
            val qualities = probedQualities[link].orEmpty()
            val isHls = getActualLinkType(link) == "HLS"
            if (!isHls) {
                // Direct files are real files, not a shared HLS tier. Keep one
                // row per URL even when several files have the same height.
                val parsedDisplay = displayLinkName(link.name)
                val label = if (parsedDisplay != link.name) parsedDisplay else when {
                    link.effectiveQuality() >= 2160 -> "2160p"
                    link.effectiveQuality() >= 1080 -> "1080p"
                    link.effectiveQuality() >= 720 -> "720p"
                    link.effectiveQuality() >= 480 -> "480p"
                    else -> "Original Quality"
                }
                val height = link.effectiveQuality().takeIf { it > 0 && it != Qualities.Unknown.value } ?: 0
                listOf(QualityOption("${link.url}|direct", label, 0, height, link, link.url, null))
            } else {
                val measuredTier = qualities.firstOrNull { !it.measuredLabel.isNullOrBlank() }?.measuredLabel
                val probedTop = qualities.filter { it.height > 0 }.maxOfOrNull { it.height }
                val nameTier = parseKdesaQuality(link.name)
                val taggedTier = link.effectiveQuality().takeIf { it > 0 && it != Qualities.Unknown.value }
                    ?.let { Qualities.getStringByInt(it) }
                val topTier = measuredTier
                    ?: probedTop?.let { Qualities.getStringByInt(heightToQualitiesInt(it)) }
                    ?: nameTier
                    ?: taggedTier

                // QualityProbe resolves bandwidth-only rows through measured
                // frames or estimateHeightFromBandwidth. A measuredLabel with
                // height 0 is promoted here so the sheet exposes a real tier.
                val resolved = qualities.mapNotNull { probed ->
                    val resolvedHeight = probed.height.takeIf { it > 0 }
                        ?: probed.measuredLabel?.let { parseQualityFromLinkName(it)?.let(::getQualityFromName) }
                            ?.takeIf { it > 0 }
                    resolvedHeight?.let {
                        probed.copy(
                            width = if (probed.width > 0) probed.width else 0,
                            height = it,
                            label = probed.measuredLabel ?: probed.label,
                        )
                    }
                }
                if (resolved.isNotEmpty()) {
                    val variants = resolved.map { probed ->
                        QualityOption(
                            "${link.url}|${probed.selectionKey}", probed.label,
                            probed.width, probed.height, link, probed.variantUrl, probed.estimatedSizeBytes,
                        )
                    }
                    if (resolved.size > 1) {
                        variants + QualityOption(
                            "${link.url}|preset-0",
                            "Auto (best: ${topTier ?: "Original Quality"})",
                            0, 0, link, link.url, null,
                        )
                    } else variants
                } else {
                    // An HLS master with no resolvable height still gets one
                    // honest, non-blank fallback label. Never expose the old
                    // bare "Auto (best available)" fallback text.
                    listOf(QualityOption(
                        "${link.url}|hls-auto",
                        "Auto (up to ${topTier ?: "Original Quality"})",
                        0, 0, link, link.url,
                        qualities.maxOfOrNull { it.estimatedSizeBytes ?: 0L }?.takeIf { it > 0L },
                    ))
                }
            }
        }
        return options
            .sortedWith(compareByDescending<QualityOption> { it.height }.thenByDescending { it.estimatedSizeBytes ?: 0L })
            .distinctBy { option ->
                when {
                    option.height > 0 && getActualLinkType(option.link) == "HLS" -> "hls-height:${option.height}"
                    getActualLinkType(option.link) == "HLS" -> "hls-auto"
                    else -> "direct:${option.id}"
                }
            }
            .ifEmpty {
                sectionLinks.map { link ->
                    QualityOption("${link.url}|direct", "Original Quality", 0, 0, link, link.url, null)
                }
            }
    }

    val sectionOptions = remember(probedQualities, versionSections) {
        versionSections.flatMap { version ->
            version.languages.map { language ->
                val sectionQualities = language.links.flatMap { probedQualities[it].orEmpty() }
                val probedHeights = sectionQualities.mapNotNull { quality ->
                    quality.height.takeIf { it > 0 }
                        ?: quality.measuredLabel?.let { parseQualityFromLinkName(it)?.let(::getQualityFromName) }
                }.distinct().sortedDescending()
                val mode = when {
                    language.links.any { getActualLinkType(it) == "HLS" } && probedHeights.isNotEmpty() -> "hls-variants"
                    language.links.any { getActualLinkType(it) == "HLS" } -> "hls-auto"
                    else -> "direct"
                }
                android.util.Log.e(
                    "QUALITY_UI",
                    "section=${version.label}|${language.label} links=${language.links.size} probedHeights=$probedHeights mode=$mode",
                )
                val options = buildQualityOptions(language.links).map { option ->
                    option.copy(id = "${version.server}|${language.key}|${option.id}")
                }
                Triple("${version.server}|${language.key}", "${version.label} · ${language.label}", options)
            }
        }
    }
    val qualityOptions = sectionOptions.flatMap { it.third }
    var selectedId by remember(qualityOptions, downloadedHeights) {
        mutableStateOf(qualityOptions.firstOrNull { it.height !in downloadedHeights }?.id.orEmpty())
    }
    val selectedOption = qualityOptions.firstOrNull { it.id == selectedId }
    val measuredSizes = remember { mutableStateMapOf<String, Long>() }
    var sizeSamplingDone by remember(qualityOptions) { mutableStateOf(false) }
    LaunchedEffect(qualityOptions) {
        sizeSamplingDone = false
        coroutineScope {
            qualityOptions.map { option ->
                launch {
                    val size = withTimeoutOrNull(20_000L) {
                        val sampled = when {
                            getActualLinkType(option.link) == "HLS" -> QualityProbe.sampleVariantSize(option.link, option.variantUrl)
                            else -> getActualFileSize(option.link)
                        }
                        sampled ?: if (getActualLinkType(option.link) == "HLS" && option.variantUrl != option.link.url) {
                            QualityProbe.measureExactSizeForVariant(option.link, option.variantUrl)
                        } else null
                    }
                    if (size != null && size > 0L) measuredSizes[option.id] = size
                }
            }.joinAll()
        }
        sizeSamplingDone = true
    }
    LaunchedEffect(qualityOptions) {
        android.util.Log.e("QUALITY_UI", "displaying options=${sectionOptions.map { it.second to it.third.map { option -> option.label } }}")
    }
    Column(Modifier.fillMaxWidth().background(Color(0xFF121212)).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))) {
        Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Download Options", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
        }
        Text("Versions · languages", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        if (isProbing) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Color(0xFFE50914))
                Text("Detecting available qualities…", color = Color.Gray)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                sectionOptions.forEach { (sectionKey, sectionLabel, options) ->
                    item(key = "header:$sectionKey") {
                        Text(sectionLabel, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                    }
                    items(options, key = { it.id }) { option ->
                        val selected = option.id == selectedId
                        val downloaded = option.height in downloadedHeights
                        val qualityDisplay = if (option.width > 0 && option.height > 0) "${option.width}×${option.height} (${option.label})" else option.label
                        val measured = measuredSizes[option.id]?.takeIf { it > 0L }
                        val display = when {
                            measured != null -> "$qualityDisplay · ${formatFileSize(measured)}"
                            option.estimatedSizeBytes?.takeIf { it > 0L } != null -> "$qualityDisplay · ≈ ${formatFileSize(option.estimatedSizeBytes!!)}"
                            sizeSamplingDone -> "$qualityDisplay · size unavailable"
                            else -> "$qualityDisplay · measuring size…"
                        }
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(1.dp, if (selected) Color(0xFFE50914) else Color(0xFF333333), RoundedCornerShape(8.dp)).background(if (selected) Color(0xFF2A2A2A) else Color(0xFF1A1A1A)).clickable(enabled = !downloaded) { selectedId = option.id }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(display, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                if (downloaded) Text("Downloaded", color = Color(0xFFE50914), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                            Box(Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (selected) Color(0xFFE50914) else Color.Gray, CircleShape).padding(3.dp)) {
                                if (selected) Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFFE50914)))
                            }
                        }
                    }
                }
            }
        }
        Button(onClick = {
            selectedOption?.let { option ->
                // The probed HLS variant is only a quality selection. Keep the original
                // master URL so the downloader can resolve its audio/subtitle renditions.
                val isHls = getActualLinkType(option.link) == "HLS"
                val realUrl = if (isHls) cleanDownloadUrl(option.link.url) else cleanDownloadUrl(option.variantUrl)
                // V89: a concrete HLS row also names the EXACT variant the
                // user tapped. A variant the manifest describes only by
                // bandwidth has no height to pick by — the probe MEASURED
                // it — so the row's variant URL travels in extractorData
                // and the downloader takes that variant instead of guessing
                // by height. Rows that carry no variant of their own (Auto)
                // leave extractorData untouched.
                val tappedVariant = if (isHls && option.height > 0 && option.variantUrl != option.link.url) option.variantUrl else option.link.extractorData
                val downloadLink = if (realUrl != option.link.url || tappedVariant != option.link.extractorData || option.height > 0 && !isHls) ExtractorLink(option.link.source, option.link.name, realUrl, option.link.referer, heightToQualitiesInt(option.height), option.link.headers, tappedVariant, option.link.type, option.link.audioTracks) else option.link
                onDownload(downloadLink, option.height, measuredSizes[option.id] ?: option.estimatedSizeBytes ?: 0L)
            }
        }, enabled = selectedOption != null && selectedOption.height !in downloadedHeights && !isProbing, modifier = Modifier.fillMaxWidth().padding(16.dp).height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE50914))) {
            Icon(Icons.Default.PlayArrow, null, tint = Color.White); Spacer(Modifier.width(8.dp)); Text("Download", color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}
