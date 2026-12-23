package com.lagradost.cloudstream3.ui.player

import com.lagradost.cloudstream3.utils.SubtitleHelper
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** Only BUFFERING is eligible for the frozen-position watchdog. */
enum class StallPlaybackState { IDLE, BUFFERING, READY, PAUSED, ENDED }
enum class StallDecision { WAIT, RECOVER, GIVE_UP }

/** Pure, deterministic watchdog decision logic; callers supply a monotonic wall-clock sample. */
class StallDetector(
    private val frozenThresholdMs: Long = 8_000L,
    private val recoveriesBeforeGiveUp: Int = 2,
) {
    private var frozenSinceMs: Long? = null
    private var lastPositionMs: Long? = null
    private var lastBufferedPositionMs: Long? = null
    private var recoveryCount = 0
    private var gaveUp = false

    fun sample(
        state: StallPlaybackState,
        positionMs: Long,
        bufferedPositionMs: Long,
        wallClockMs: Long,
    ): StallDecision {
        val previousPosition = lastPositionMs
        lastPositionMs = positionMs
        lastBufferedPositionMs = bufferedPositionMs

        if (previousPosition != null && previousPosition != positionMs) {
            frozenSinceMs = if (state == StallPlaybackState.BUFFERING) wallClockMs else null
            gaveUp = false
            return StallDecision.WAIT
        }
        if (state != StallPlaybackState.BUFFERING) {
            frozenSinceMs = null
            gaveUp = false
            return StallDecision.WAIT
        }
        if (gaveUp) return StallDecision.WAIT

        val since = frozenSinceMs ?: wallClockMs.also { frozenSinceMs = it }
        if (wallClockMs - since <= frozenThresholdMs) return StallDecision.WAIT

        frozenSinceMs = wallClockMs
        return if (recoveryCount >= recoveriesBeforeGiveUp) {
            gaveUp = true
            StallDecision.GIVE_UP
        } else {
            recoveryCount += 1
            StallDecision.RECOVER
        }
    }

    fun reset() {
        frozenSinceMs = null
        lastPositionMs = null
        lastBufferedPositionMs = null
        recoveryCount = 0
        gaveUp = false
    }

    fun recoveries(): Int = recoveryCount
}

enum class SubtitleToggleAction { QUEUED, APPLY, NO_OP, FAILED }

data class SubtitleToggleDecision(
    val action: SubtitleToggleAction,
    val desiredEnabled: Boolean,
    val optimisticEnabled: Boolean,
)

/**
 * Latest-intent-wins queue for a subtitle switch tapped before track discovery completes.
 * The UI can render optimisticEnabled immediately; complete(false) restores the last confirmed
 * value, while repeated requests for an in-flight value never apply it twice.
 */
class SubtitleToggleApplyQueue(initialEnabled: Boolean = false) {
    var confirmedEnabled: Boolean = initialEnabled
        private set
    var optimisticEnabled: Boolean = initialEnabled
        private set
    private var queuedEnabled: Boolean? = null
    private var inFlightEnabled: Boolean? = null

    val hasQueuedIntent: Boolean get() = queuedEnabled != null
    val hasPendingIntent: Boolean get() = queuedEnabled != null || inFlightEnabled != null

    fun request(enabled: Boolean, tracksReady: Boolean): SubtitleToggleDecision {
        optimisticEnabled = enabled
        if (!tracksReady) {
            queuedEnabled = enabled
            return decision(SubtitleToggleAction.QUEUED, enabled)
        }
        if (inFlightEnabled == null) queuedEnabled = null
        return begin(enabled)
    }

    fun tracksReady(hasTracks: Boolean): SubtitleToggleDecision? {
        val desired = queuedEnabled ?: return null
        queuedEnabled = null
        if (!hasTracks && desired) {
            optimisticEnabled = confirmedEnabled
            return decision(SubtitleToggleAction.FAILED, desired)
        }
        return begin(desired)
    }

    fun complete(enabled: Boolean, success: Boolean): SubtitleToggleDecision {
        if (inFlightEnabled != enabled) return decision(SubtitleToggleAction.NO_OP, enabled)
        inFlightEnabled = null
        if (success) {
            confirmedEnabled = enabled
            optimisticEnabled = enabled
            val queued = queuedEnabled
            if (queued != null && queued != confirmedEnabled) {
                queuedEnabled = null
                return begin(queued)
            }
            queuedEnabled = null
            return decision(SubtitleToggleAction.NO_OP, enabled)
        }
        queuedEnabled = null
        optimisticEnabled = confirmedEnabled
        return decision(SubtitleToggleAction.FAILED, enabled)
    }

    fun cancelPending(): SubtitleToggleDecision {
        val desired = queuedEnabled ?: optimisticEnabled
        queuedEnabled = null
        inFlightEnabled = null
        optimisticEnabled = confirmedEnabled
        return decision(SubtitleToggleAction.FAILED, desired)
    }

    fun sync(enabled: Boolean) {
        confirmedEnabled = enabled
        optimisticEnabled = enabled
        queuedEnabled = null
        inFlightEnabled = null
    }

    private fun begin(enabled: Boolean): SubtitleToggleDecision {
        if (inFlightEnabled == enabled) return decision(SubtitleToggleAction.NO_OP, enabled)
        if (inFlightEnabled != null) {
            queuedEnabled = enabled
            return decision(SubtitleToggleAction.QUEUED, enabled)
        }
        if (enabled == confirmedEnabled) {
            queuedEnabled = null
            optimisticEnabled = confirmedEnabled
            return decision(SubtitleToggleAction.NO_OP, enabled)
        }
        inFlightEnabled = enabled
        return decision(SubtitleToggleAction.APPLY, enabled)
    }

    private fun decision(action: SubtitleToggleAction, desired: Boolean) =
        SubtitleToggleDecision(action, desired, optimisticEnabled)
}

/** Match the sheet's chosen language against embedded/stream audio metadata. */
fun findPreferredAudioTrack(chosen: String?, tracks: List<AudioTrack>): AudioTrack? {
    val wanted = chosen?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (wanted.equals("Original", true)) return null
    val wantedName = SubtitleHelper.fromTagToEnglishLanguageName(wanted) ?: wanted
    val wantedIso = SubtitleHelper.fromLanguageToTagIETF(wantedName)?.lowercase()
    fun matches(value: String?): Boolean {
        val normalized = value?.trim()?.lowercase()?.replace('_', '-') ?: return false
        if (normalized.isBlank()) return false
        return normalized == wantedName.lowercase() || normalized == wanted.lowercase() ||
            normalized == wantedIso || (wantedIso != null && normalized.startsWith("$wantedIso-")) ||
            normalized.contains(wantedName.lowercase())
    }
    return tracks.firstOrNull { matches(it.language) || matches(it.label) }
}

/** Last 50 timestamped player events for diagnostic export; never contains media URLs. */
object PlayerTrace {
    private const val CAPACITY = 50
    private val events = ArrayDeque<String>(CAPACITY)
    private val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun record(event: String, wallClockMs: Long = System.currentTimeMillis()) {
        events.addLast("${formatter.format(Date(wallClockMs))} $event".take(240))
        while (events.size > CAPACITY) events.removeFirst()
    }

    @Synchronized
    fun snapshot(): String = events.joinToString("\n").ifBlank { "(no player events recorded)" }
}
