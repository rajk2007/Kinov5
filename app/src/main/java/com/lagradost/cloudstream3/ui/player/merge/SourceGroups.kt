package com.lagradost.cloudstream3.ui.player.merge

import android.util.Log
import com.lagradost.cloudstream3.ui.player.VideoLink

/**
 * V68: ONE visible row per source. HDHub4u emits many rows per server —
 * 480p/720p/1080p Instant, 480p/720p/1080p T3 … — and a flat list draws
 * one row per link. Now every link of the same (provider, source) lands
 * in ONE SourceGroup:
 *
 *  - key = source name with the quality words removed
 *    (\d{3,4}p, 4K, 2160p, "up to", "Auto", size words);
 *  - languages = the UNION across the group's rows (one per language);
 *  - qualities = the UNION of the rows' heights (480p, 720p, 1080p…);
 *  - label = "{languages} • {lowest}p–{highest}p • {source}" (no "Auto").
 *
 * Row data that a probe or the player later discovers lands in the same
 * group (see TrackSessionCache), so a row that probed empty no longer
 * says "Unknown language" once its sibling or its own player tracks are
 * known: the group's label is computed from the union, never from one
 * member's probe alone.
 */
data class SourceGroup(
    val key: String,
    val provider: String,
    val sourceName: String,
    val members: List<VideoLink>,
) {
    /** Union of the languages every member's shape/name evidence gave. */
    val languages: List<String> by lazy {
        members.flatMap { link ->
            val name = link.first?.name.orEmpty()
            val shape = link.first?.let { StreamShapeProbe.shapeOf(it.url) }
            SmartMergeManager.languagesFor(shape, name)
        }.distinct()
    }

    /** Union of the members' heights, sorted ("480p", "720p", "1080p"). */
    val qualities: List<String> by lazy {
        members.mapNotNull { member ->
            val h = member.first?.let { StreamShapeProbe.shapeOf(it.url)?.maxHeight } ?: 0
            if (h > 0) "${h}p" else SmartMergeManager.qualityFromName(member.first?.name.orEmpty())
        }.distinct().sortedBy { it.removeSuffix("p").toIntOrNull() ?: 0 }
    }

    /** The best member (ranked order is kept). */
    val best: VideoLink get() = members.first()

    /**
     * "Hindi + Telugu • 480p–1080p • Instant" — single quality collapses
     * to "480p", and a source with no known height keeps whatever the
     * name says. No "Auto", no "up to".
     */
    fun label(): String {
        val lang = SmartMergeManager.groupLanguageText(languages)
        val quals = qualities
        val qualityText = when {
            quals.isEmpty() -> ""
            quals.size == 1 -> quals[0]
            else -> "${quals.first()}-${quals.last()}"
        }
        return listOf(lang, qualityText, sourceName)
            .filter { it.isNotBlank() }
            .joinToString(" • ")
    }
}

object SourceGroups {
    private const val TAG = "KinoMerge"

    /** Words that make a source name "the same server in another quality". */
    private val qualityStrip = Regex(
        """\d{3,4}p|4k|2160p|8k|uhd|up to|auto|\d+(\.\d+)?\s*(gb|mb)\b""",
        RegexOption.IGNORE_CASE
    )

    /** "Instant 720p" -> "Instant"; "T3 1080p" -> "T3". */
    fun stripQuality(sourceName: String): String =
        qualityStrip.replace(sourceName, "")
            .replace("""[-_]+\s*$""".toRegex(), "")
            .replace("""\s{2,}""".toRegex(), " ")
            .trim()

    /**
     * Groups ranked links by (quality-stripped source). Links whose
     * stripped name is empty (rare) keep their own group keyed by the
     * URL host so they never merge into a stranger's group.
     */
    fun group(links: List<VideoLink>): List<SourceGroup> {
        return try {
            val byKey = LinkedHashMap<String, MutableList<VideoLink>>()
            links.forEach { link ->
                val rawSource = link.first?.source.orEmpty()
                val namedSource = if (rawSource.isBlank()) {
                    // the leading word of the link name
                    val name = link.first?.name.orEmpty()
                    name.substringBefore(' ').substringBefore('[').trim()
                } else rawSource
                val stripped = stripQuality(namedSource)
                // Host of the URL as the group key's tail — plain string
                // parsing (no okhttp dependency here).
                val host = link.first?.url
                    ?.substringAfter("://", "")
                    ?.substringBefore("/")
                    .orEmpty()
                val key = "|${stripped.ifBlank { host }}"
                byKey.getOrPut(key) { mutableListOf() }.add(link)
            }
            byKey.map { (key, members) ->
                SourceGroup(
                    key = key,
                    provider = "",
                    sourceName = key.substringAfter('|').ifBlank {
                        members.first().first?.source.orEmpty()
                    },
                    members = members,
                )
            }
        } catch (error: Exception) {
            Log.e(TAG, "SourceGroups.group failed: ${error.message}")
            emptyList()
        }
    }
}
