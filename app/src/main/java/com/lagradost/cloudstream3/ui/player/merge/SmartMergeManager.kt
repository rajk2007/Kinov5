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
 * V70: labels and ranks the merged source list. ONE visible row per source
 * group (see SourceGroups) labeled "Kino V1 · Hindi + English" — NO quality
 * in the label (the quality sheet owns that). AniPm rows follow Raj's
 * rules: dub -> English, sub/hardsub/original -> Japanese, multi -> Multi.
 * V70: when NOTHING is known about a movie row's language, the label says
 * "Hindi + English" (HDHub4u's usual audio) instead of "unknown-language fallback";
 * real probe/player evidence still overrides it via the refresh pass.
 */
object SmartMergeManager {
    private const val TAG = "KinoMerge"

    /** The ranked flat list — nextMirror()'s fallback chain walks this.
     * V80: the Kino V-ladder is the PRIMARY key (V1 before V2 before V3 —
     * Raj: "always start from low"); language tier and resolution only
     * break ties INSIDE the same server. */
    fun ranked(links: List<VideoLink>): List<VideoLink> =
        links.sortedWith(
            compareBy<VideoLink> { SourceGroups.serverTier(SourceGroups.serverToken(it.first?.name, it.first?.url)) }
                .thenBy { kinoLinkLanguageTier(it.first?.name) }
                .thenByDescending { it.first?.let { link -> StreamShapeProbe.shapeOf(link.url)?.maxHeight } ?: 0 }
        )

    /**
     * V70: warm the probe cache for the links behind the sheet. Called
     * when the sheet opens; the existing 400ms-late refresh pass (V68)
     * then rebuilds the labels with whatever the probes found — this is
     * the fix for the probe NEVER being called (labels stuck at the
     * default because the shape cache was always empty).
     */
    suspend fun warmShapes(links: List<VideoLink>) {
        try {
            val extractorLinks = links.mapNotNull { it.first }
            if (extractorLinks.isEmpty()) return
            StreamShapeProbe.probeTop(extractorLinks, n = 8)
        } catch (error: Exception) {
            Log.e(TAG, "warmShapes failed: ${error.message}")
        }
    }

    /**
     * V69: every language a link's evidence gives. AniPm's rules FIRST
     * (Raj's words): dub -> English, sub/hardsub -> Japanese, multi ->
     * Multi. Then probe/name evidence.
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

    /**
     * V70: "Hindi + English" for a group; never plugin words, never
     * "unknown-language fallback" (Raj: the movie rows should show hindi english).
     */
    fun groupLanguageText(languages: List<String>): String = when {
        languages.size >= 3 -> "Multi"
        languages.size == 2 -> "${languages[0]} + ${languages[1]}"
        languages.isNotEmpty() -> languages[0]
        else -> "Hindi + English"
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
     * The visible rows: "Kino V1 · Hindi + English". ONE row per server
     * group; the group's languages are the UNION across its rows; the
     * quality is NOT in the label (the quality sheet lists the group's
     * qualities); TrackSessionCache overrides languages once the player
     * reports real tracks.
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
                val label = listOf(group.sourceName, lang)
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
        // V80: server tier dominates — V1 outranks everything; language
        // and height only order rows within the same server.
        val server = SourceGroups.serverTier(SourceGroups.serverToken(link.first?.name, link.first?.url))
        val tier = kinoLinkLanguageTier(link.first?.name)
        val height = link.first?.let { StreamShapeProbe.shapeOf(it.url)?.maxHeight } ?: 0
        return (1000 - server) * 100_000 + (4 - tier) * 1000 + height
    }
}
