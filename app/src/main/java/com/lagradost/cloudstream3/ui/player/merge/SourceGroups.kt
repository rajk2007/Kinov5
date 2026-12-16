package com.lagradost.cloudstream3.ui.player.merge

import android.util.Log
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.ui.player.VideoLink

/**
 * V69: ONE visible row per source. HDHub4u link names are like
 * "1080p PlayDrive 1080p" or "480p instant 480p" — quality words AROUND
 * the server token. The server is what remains after stripping every
 * quality token from the WHOLE name ("PlayDrive", "instant", "T3").
 * Every link of the same server lands in ONE SourceGroup:
 *
 *  - languages = the UNION across the group's rows;
 *  - qualities = the UNION of the rows' heights;
 *  - display name = "Kino V1", "Kino V2", … — stable per session, V1/V2
 *    reserved for PlayDrive/HDStream4u (Raj: they work most of the time).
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
}

object SourceGroups {
    private const val TAG = "KinoMerge"

    /** Words that make a source name "the same server in another quality". */
    private val qualityStrip = Regex(
        """\d{3,4}p|4k|2160p|8k|uhd|up to|auto|\d+(\.\d+)?\s*(gb|mb)\b""",
        RegexOption.IGNORE_CASE
    )

    /** "1080p PlayDrive 1080p" -> "PlayDrive"; "480p instant 480p" -> "instant". */
    fun stripQuality(sourceName: String): String =
        qualityStrip.replace(sourceName, " ")
            .replace("""[-_]+\s*$""".toRegex(), "")
            .replace("""\s{2,}""".toRegex(), " ")
            .trim()

    /**
     * V69: links whose server is on the dead list never reach the sheet
     * (Raj: 10Gbps never works).
     */
    private val deadServers = listOf("10gbps", "10 gbps")

    /** Display names: V1 = PlayDrive, V2 = HDStream4u, then V3, V4… in
     *  first-seen order. Stable across app sessions. */
    private const val SOURCE_NAMES_KEY = "kino_source_names"
    private val displayNames = HashMap<String, String>()
    private val fixedNames = linkedMapOf(
        "playdrive" to "Kino V1",
        "hdstream4u" to "Kino V2",
    )
    private val persistedNames: MutableMap<String, String> by lazy {
        getKey<String>(SOURCE_NAMES_KEY).orEmpty()
            .lineSequence()
            .mapNotNull { line ->
                val separator = line.indexOf('\t')
                if (separator <= 0 || separator == line.lastIndex) return@mapNotNull null
                line.substring(0, separator) to line.substring(separator + 1)
            }
            .toMap()
            .toMutableMap()
    }

    private fun persistNames() {
        setKey(
            SOURCE_NAMES_KEY,
            persistedNames.entries.joinToString("\n") { (server, name) ->
                "${server.replace('\t', ' ')}\t${name.replace('\t', ' ')}"
            },
        )
    }

    /** "PlayDrive" -> "Kino V1"; "instant" -> "Kino V3" (first seen). */
    @Synchronized
    fun displayName(server: String): String {
        val lower = server.lowercase().trim()
        fixedNames[lower]?.let { return it }
        displayNames[lower]?.let { return it }
        persistedNames[lower]?.let {
            displayNames[lower] = it
            return it
        }
        val nextNumber = (fixedNames.values + persistedNames.values)
            .mapNotNull { Regex("""Kino V(\d+)""").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
            .maxOrNull()?.plus(1) ?: 1
        val assigned = "Kino V$nextNumber"
        persistedNames[lower] = assigned
        displayNames[lower] = assigned
        persistNames()
        return assigned
    }

    /**
     * V80: the server's ladder position — "Kino V1" → 1, "Kino V2" → 2,
     * "Kino V7" → 7, and anything unrecognized → 999 (dead last). This is
     * the PRIMARY sort key for playback: Raj asked for "first play kino
     * v1, if it's not available then kino v2, then kino v3 — always start
     * from low because kino v1, kino v2 are good".
     */
    fun serverTier(server: String): Int {
        val name = displayName(server)
        val match = Regex("""Kino V(\d+)""").find(name)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 999
    }

    /** Reset only in tests; the session map keeps labels stable. */
    @Synchronized
    /**
     * V89: the ONE chain that names a link's server — the link's name with
     * its quality words stripped ("1080p PlayDrive 1080p" -> "PlayDrive" ->
     * Kino V1), falling back to the URL host. The playback ladder already
     * used this chain (V88); the track sheet still ranked every link by
     * link.source, which is the provider's API name ("HDHub4u") for all of
     * them, so every row tied on the server, their order fell to language
     * and height, and the provider itself was handed the label "Kino V3".
     * Every ranking now reads the server through this function.
     */
    fun serverToken(name: String?, url: String?): String =
        stripQuality(name.orEmpty()).ifBlank {
            url.orEmpty().substringAfter("://", "").substringBefore("/")
        }

    fun resetDisplayNames() {
        displayNames.clear()
    }

    /**
     * Groups ranked links by their server token. Dead servers are dropped
     * BEFORE grouping. Links whose stripped name is empty keep their own
     * group keyed by the URL host so they never merge into a stranger's group.
     */
    fun group(links: List<VideoLink>): List<SourceGroup> {
        return try {
            val byKey = LinkedHashMap<String, MutableList<VideoLink>>()
            links.forEach { link ->
                val name = link.first?.name.orEmpty()
                val rawSource = link.first?.source.orEmpty()
                // V69: use the WHOLE name (quality words surround the server
                // token: "1080p PlayDrive 1080p"), not the first word — the
                // first word IS the quality and the old code grouped every
                // link under the empty host-key.
                val stripped = stripQuality(name)
                val server = stripped.ifBlank { name.trim() }
                val lower = server.lowercase()
                if (deadServers.any { lower.contains(it) }) return@forEach

                // V89: the same chain as serverToken() — and as the
                // playback ladder
                val key = "|${serverToken(name, link.first?.url)}"
                byKey.getOrPut(key) { mutableListOf() }.add(link)
            }
            byKey.map { (key, members) ->
                val serverToken = key.substringAfter('|')
                SourceGroup(
                    key = key,
                    provider = members.first().first?.source.orEmpty(),
                    sourceName = displayName(serverToken),
                    members = members,
                )
            }
        } catch (error: Exception) {
            Log.e(TAG, "SourceGroups.group failed: ${error.message}")
            emptyList()
        }
    }
}
