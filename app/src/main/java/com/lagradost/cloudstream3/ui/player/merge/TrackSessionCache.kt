package com.lagradost.cloudstream3.ui.player.merge

import android.util.Log
import com.lagradost.cloudstream3.ui.player.CS3IPlayer
import com.lagradost.cloudstream3.ui.player.VideoLink

/**
 * V68: the session cache of what the PLAYER really plays. When ExoPlayer
 * prepares a link, onTracksInfoChanged hands the REAL audio languages
 * and video heights to this cache, keyed by URL and by group key (see
 * SourceGroups). Two consumers:
 *
 *  1. Labels — a group whose every probe came back empty (rows that
 *     showed "unknown-language fallback" while the player's audio list really had
 *     Hindi + Telugu) now reads its languages from here: the label is
 *     corrected the moment the player knows, and the sheet is refreshed.
 *     Siblings of one source inherit the same languages.
 *  2. "unknown-language fallback" is only ever shown when BOTH the playlist probe
 *     AND the player tracks have nothing. Nothing is guessed from track
 *     order.
 */
object TrackSessionCache {
    private const val TAG = "KinoMerge"
    private const val MAX = 40

    /** url/groupKey -> (languages, heights) the player reported. */
    private data class Tracks(
        val languages: List<String>,
        val heights: List<Int>,
    )

    private val byUrl = LinkedHashMap<String, Tracks>()
    private val byGroup = LinkedHashMap<String, Tracks>()
    private val listeners = mutableListOf<(String) -> Unit>()

    /** Feed from the player's onTracksInfoChanged. Cheap: called per track change. */
    @Synchronized
    fun record(
        url: String?,
        groupKey: String?,
        languages: List<String>,
        heights: List<Int>,
    ) {
        if (url.isNullOrBlank() && groupKey.isNullOrBlank()) return
        if (languages.isEmpty() && heights.isEmpty()) return
        val tracks = Tracks(languages.distinct(), heights.distinct().sorted())
        if (!url.isNullOrBlank()) {
            byUrl[url] = tracks
            trim(byUrl)
        }
        if (!groupKey.isNullOrBlank()) {
            byGroup[groupKey] = tracks
            trim(byGroup)
        }
        if (groupKey != null) listeners.forEach { it(groupKey) }
        Log.i(TAG, "TrackSessionCache recorded group=$groupKey langs=$languages heights=$heights")
    }

    /** Languages known for a URL or any member of its group. */
    @Synchronized
    fun languagesFor(url: String?, groupKey: String?): List<String> =
        (byUrl[url]?.languages ?: emptyList()) +
            (byGroup[groupKey]?.languages ?: emptyList())

    /** Heights known for a URL or its group. */
    @Synchronized
    fun heightsFor(url: String?, groupKey: String?): List<Int> =
        (byUrl[url]?.heights ?: emptyList()) +
            (byGroup[groupKey]?.heights ?: emptyList())

    /** Sheet refresh hook: called with the group key that changed. */
    @Synchronized
    fun onGroupUpdated(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun clearListeners() {
        listeners.clear()
    }

    private fun trim(map: LinkedHashMap<String, Tracks>) {
        while (map.size > MAX) map.remove(map.keys.first())
    }

    /** Adapter: pull languages/heights off a CS3IPlayer at track-change time. */
    fun recordFromPlayer(player: CS3IPlayer, url: String?, groupKey: String?) {
        try {
            val tracks = player.getVideoTracks()
            val langs = tracks.allAudioTracks
                .mapNotNull { it.language }
                .mapNotNull { StreamShapeProbe.displayNameForLanguage(it) }
                .distinct()
            val heights = tracks.allVideoTracks
                .mapNotNull { it.height }
                .filter { it > 0 }
            record(url, groupKey, langs, heights)
        } catch (error: Exception) {
            Log.e(TAG, "recordFromPlayer failed: ${error.message}")
        }
    }
}

/**
 * V68 (Option B): the quality swap that keeps what the user chose.
 * Picking another quality of a grouped source swaps the media item to
 * that sibling link, seeks to the SAME position, and re-selects the
 * SAME audio language.
 */
object QualitySwap {
    private const val TAG = "KinoMerge"

    /**
     * The members of [group] as quality choices: "480p" -> link, sorted
     * low to high, plus the current one FIRST so the sheet marks it.
     */
    fun qualityChoices(group: SourceGroup): List<Pair<String, VideoLink>> =
        qualityChoicesMemberList(group.members)

    /** Same, for a plain member list (the quality sheet only holds members).
     *  V70: HDHub4u groups carry several siblings whose names all say
     *  "480p" — the sheet listed the SAME quality many times. One row per
     *  DISTINCT label now; when several siblings share a label, the
     *  best-ranked one (first in the members' ranked order) stands for it. */
    fun qualityChoicesMemberList(members: List<VideoLink>): List<Pair<String, VideoLink>> {
        return try {
            members.mapNotNull { member ->
                val h = member.first?.let { StreamShapeProbe.shapeOf(it.url)?.maxHeight } ?: 0
                val label = if (h > 0) "${h}p" else SmartMergeManager.qualityFromName(member.first?.name.orEmpty())
                if (label != null) label to member else null
            }
                .distinctBy { it.first }
                .sortedBy { it.first.removeSuffix("p").toIntOrNull() ?: 0 }
        } catch (error: Exception) {
            Log.e(TAG, "qualityChoices failed: ${error.message}")
            emptyList()
        }
    }
}
