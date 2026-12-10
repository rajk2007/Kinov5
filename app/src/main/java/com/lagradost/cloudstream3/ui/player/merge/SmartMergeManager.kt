package com.lagradost.cloudstream3.ui.player.merge

import android.util.Log
import com.lagradost.cloudstream3.ui.player.VideoLink
import com.lagradost.cloudstream3.ui.result.kinoLinkLanguageTier
import com.lagradost.cloudstream3.ui.result.kdesaLanguageLabel
import com.lagradost.cloudstream3.ui.result.parseKdesaLanguage
import com.lagradost.cloudstream3.ui.result.parseLanguageFromLinkName
import com.lagradost.cloudstream3.ui.result.parseQualityFromLinkName

/** One visible row after the merge: the group's label + its best link. */
data class MergedSourceRow(
    val label: String,
    val link: VideoLink,
    val score: Int,
    /** V68: the whole group behind the row — the quality sheet's swap list. */
    val groupKey: String? = null,
    val members: List<VideoLink> = emptyList(),
)

/**
 * V68: labels and ranks the merged source list. The ranking is the
 * language-aware tier (kinoLinkLanguageTier), shape-driven: ADAPTIVE
 * multi-audio masters first, then the preferred language's rows, then
 * the rest. ONE visible row per source group (see SourceGroups) — the
 * group's languages/qualities are the UNION across its rows, and
 * TrackSessionCache overrides a group's languages once the player
 * reports real tracks, so "Unknown language" only survives when probe
 * AND player both know nothing.
 */
object SmartMergeManager {
    private const val TAG = "KinoMerge"

    /** The ranked flat list — nextMirror()'s fallback chain walks this. */
    fun ranked(links: List<VideoLink>): List<VideoLink> =
        links.sortedWith(
            compareBy<VideoLink> { kinoLinkLanguageTier(it.first?.name) }
                .thenByDescending { it.first?.let { link -> StreamShapeProbe.shapeOf(link.url)?.maxHeight } ?: 0 }
        )

    /** Every language a link's shape and name evidence give — no guesses. */
    fun languagesFor(shape: StreamShape?, name: String): List<String> {
        val fromShape = shape?.audioLanguages.orEmpty()
        return (fromShape + nameLanguages(name)).distinct()
    }

    /** "Hindi + Telugu" / "Multi audio" / "Unknown language" for a group. */
    fun groupLanguageText(languages: List<String>): String = when {
        languages.size >= 3 -> "Multi audio"
        languages.size == 2 -> "${languages[0]} + ${languages[1]}"
        languages.isNotEmpty() -> languages[0]
        else -> "Unknown language"
    }

    /** "480p" from a link name, or null — used for the group quality list. */
    fun qualityFromName(name: String): String? =
        parseKdesaQuality(name) ?: parseQualityFromLinkName(name)

    private fun parseKdesaQuality(name: String): String? {
        val match = Regex("""\b(2160|1080|720|480|360)p\b""", RegexOption.IGNORE_CASE).find(name)
        return match?.value?.lowercase()
    }

    /** Languages a link NAME carries ("Orion · Hindi", "multi-dub", ...). */
    private fun nameLanguages(name: String): List<String> {
        val lower = name.lowercase()
        val found = mutableListOf<String>()
        if (lower.contains("hindi")) found.add("Hindi")
        if (lower.contains("telugu")) found.add("Telugu")
        if (lower.contains("tamil")) found.add("Tamil")
        if (lower.contains("malayalam")) found.add("Malayalam")
        if (lower.contains("kannada")) found.add("Kannada")
        if (lower.contains("bengali")) found.add("Bengali")
        if (lower.contains("english")) found.add("English")
        if (lower.contains("japanese") || lower.contains("jap")) found.add("Japanese")
        if (lower.contains("multi") || lower.contains("dual")) found.add("Multi audio")
        return found
    }

    /**
     * The visible rows. ONE row per source group — every Instant row
     * becomes one "Instant" entry, each showing the UNION of its
     * languages and the range of its qualities. The group's hidden
     * members stay in the ranked flat list that nextMirror() walks as
     * backups. TrackSessionCache overrides a group's languages once the
     * player reports real tracks. Same-label rows merge (the other
     * becomes a hidden fallback).
     */
    fun sourceRows(links: List<VideoLink>): List<MergedSourceRow> {
        return try {
            val ranked = ranked(links)
            val groups = SourceGroups.group(ranked)
            val rows = groups.map { group ->
                // The session cache speaks LAST: real player tracks win.
                val cached = group.members.firstNotNullOfOrNull { member ->
                    TrackSessionCache.languagesFor(member.first?.url, group.key).takeIf { it.isNotEmpty() }
                }
                val languages = (cached ?: group.languages).distinct()
                val lang = groupLanguageText(languages)
                val quals = group.qualities
                val qualityText = when {
                    quals.isEmpty() -> ""
                    quals.size == 1 -> quals[0]
                    else -> "${quals.first()}-${quals.last()}"
                }
                val label = listOf(lang, qualityText, group.sourceName)
                    .filter { it.isNotBlank() }
                    .joinToString(" • ")
                MergedSourceRow(label, group.best, score(group.best), group.key, group.members)
            }
            rows.distinctBy { it.label }
                .sortedByDescending { it.score }
        } catch (error: Exception) {
            Log.e(TAG, "sourceRows failed: ${error.message}")
            emptyList()
        }
    }

    private fun score(link: VideoLink): Int {
        val tier = kinoLinkLanguageTier(link.first?.name)
        val height = link.first?.let { StreamShapeProbe.shapeOf(it.url)?.maxHeight } ?: 0
        return (4 - tier) * 1000 + height
    }
}
