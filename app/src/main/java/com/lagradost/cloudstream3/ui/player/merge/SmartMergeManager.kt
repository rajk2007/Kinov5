package com.lagradost.cloudstream3.ui.player.merge

import android.util.Log
import com.lagradost.cloudstream3.ui.player.VideoLink
import com.lagradost.cloudstream3.ui.result.kinoLinkLanguageTier

/** One visible row after the merge: the group's label + its best link. */
data class MergedSourceRow(
    val label: String,
    val link: VideoLink,
    val score: Int,
    /** V69: the whole group behind the row — the quality sheet's swap list. */
    val groupKey: String? = null,
    val members: List<VideoLink> = emptyList(),
)

/**
 * V69: labels and ranks the merged source list. ONE visible row per source
 * group (see SourceGroups) labeled "Kino V1 · Hindi + Telugu · 480p–1080p".
 * AniPm rows follow Raj's rules: dub -> English, sub/hardsub/original ->
 * Japanese, multi -> Multi. No "AniPm", no "MegaPlay", no plugin words,
 * and "Unknown language" only when BOTH the probe and the player tracks
 * know nothing.
 */
object SmartMergeManager {
    private const val TAG = "KinoMerge"

    /** The ranked flat list — nextMirror()'s fallback chain walks this. */
    fun ranked(links: List<VideoLink>): List<VideoLink> =
        links.sortedWith(
            compareBy<VideoLink> { kinoLinkLanguageTier(it.first?.name) }
                .thenByDescending { it.first?.let { link -> StreamShapeProbe.shapeOf(link.url)?.maxHeight } ?: 0 }
        )

    /**
     * V69: every language a link's evidence gives. AniPm's rules FIRST
     * (Raj's words): dub -> English, sub/hardsub/original -> Japanese,
     * multi -> Multi. Then probe/name evidence.
     */
    fun languagesFor(shape: StreamShape?, name: String): List<String> {
        val lower = name.lowercase()
        val animeLanguages = mutableListOf<String>()
        if (lower.contains("dub")) animeLanguages.add("English")
        if (lower.contains("hardsub") || lower.contains("hard sub")) animeLanguages.add("Japanese")
        if (lower.contains("sub") && !lower.contains("hardsub") && !lower.contains("dub")) animeLanguages.add("Japanese")
        if (lower.contains("multi")) animeLanguages.add("Multi")
        if (animeLanguages.isNotEmpty()) return animeLanguages.distinct()
        val fromShape = shape?.audioLanguages.orEmpty()
        return (fromShape + nameLanguages(name)).distinct()
    }

    /** "Hindi + Telugu" / "Multi" / "Japanese" for a group; never plugin words. */
    fun groupLanguageText(languages: List<String>): String = when {
        languages.size >= 3 -> "Multi"
        languages.size == 2 -> "${languages[0]} + ${languages[1]}"
        languages.isNotEmpty() -> languages[0]
        else -> {
            // V69: probe AND player both know nothing — but for AniPm names
            // we still can: Sub/Hardsub means Japanese. Only truly unknown
            // rows keep the label, and no provider words ever appear.
            "Unknown language"
        }
    }

    /** "480p" from a link name, or null — used for the group quality list. */
    fun qualityFromName(name: String): String? {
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
        return found
    }

    /**
     * The visible rows: "Kino V1 · Hindi + Telugu · 480p–1080p". ONE row
     * per server group; the group's languages/qualities are the UNION
     * across its rows; TrackSessionCache overrides languages once the
     * player reports real tracks.
     */
    fun sourceRows(links: List<VideoLink>): List<MergedSourceRow> {
        return try {
            val ranked = ranked(links)
            val groups = SourceGroups.group(ranked)
            val rows = groups.map { group ->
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
                val label = listOf(group.sourceName, lang, qualityText)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                MergedSourceRow(label, group.best, score(group.best), group.key, group.members)
            }
            rows.sortedByDescending { it.score }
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
