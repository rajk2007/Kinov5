package com.lagradost.cloudstream3.ui.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** Main-thread adapter around the pure [StallDetector]. */
class PlayerStallWatchdog(
    private val player: ExoPlayer,
    private val onGiveUp: (positionMs: Long) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val detector = StallDetector()
    private var started = false
    private var gaveUp = false
    private var recoveryPosition: Long? = null
    private var recoveryStartedAt = 0L
    private var recoveryNumber = 0

    private val monitor = object : Runnable {
        override fun run() {
            if (!started) return
            val position = player.currentPosition
            val buffered = player.bufferedPosition
            val state = when {
                !player.playWhenReady -> StallPlaybackState.PAUSED
                player.playbackState == Player.STATE_BUFFERING -> StallPlaybackState.BUFFERING
                player.playbackState == Player.STATE_READY -> StallPlaybackState.READY
                player.playbackState == Player.STATE_ENDED -> StallPlaybackState.ENDED
                else -> StallPlaybackState.IDLE
            }
            val now = SystemClock.elapsedRealtime()
            val activeRecovery = recoveryPosition
            if (activeRecovery != null && (position != activeRecovery || state == StallPlaybackState.READY)) {
                val duration = now - recoveryStartedAt
                Log.i("PlayerStall", "recovered attempt=$recoveryNumber position=$position durationMs=$duration buffered=$buffered")
                PlayerTrace.record("stall recovered attempt=$recoveryNumber position=$position durationMs=$duration")
                recoveryPosition = null
            }

            when (detector.sample(state, position, buffered, now)) {
                StallDecision.WAIT -> Unit
                StallDecision.RECOVER -> {
                    recoveryNumber = detector.recoveries()
                    recoveryPosition = position
                    recoveryStartedAt = now
                    Log.w("PlayerStall", "stall-detected recovery-attempt($recoveryNumber) position=$position buffered=$buffered frozenMs>8000")
                    PlayerTrace.record("stall detected recovery-attempt($recoveryNumber) position=$position buffered=$buffered")
                    player.seekTo(position)
                    PlayerTrace.record("stall seek-nudge position=$position")
                    handler.postDelayed({
                        if (started && player.playbackState == Player.STATE_BUFFERING && player.currentPosition == position) {
                            Log.w("PlayerStall", "reprepare attempt=$recoveryNumber position=$position afterMs=5000")
                            PlayerTrace.record("stall reprepare attempt=$recoveryNumber position=$position")
                            player.seekTo(position)
                            player.prepare()
                            player.playWhenReady = true
                        }
                    }, REPREPARE_AFTER_MS)
                }
                StallDecision.GIVE_UP -> if (!gaveUp) {
                    gaveUp = true
                    val stuckPosition = position
                    Log.e("PlayerStall", "gave-up position=$stuckPosition buffered=$buffered recoveries=${detector.recoveries()}")
                    PlayerTrace.record("stall gave-up position=$stuckPosition buffered=$buffered recoveries=${detector.recoveries()}")
                    onGiveUp(stuckPosition)
                }
            }
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    fun start() {
        if (started) return
        started = true
        gaveUp = false
        detector.reset()
        handler.postDelayed(monitor, POLL_INTERVAL_MS)
    }

    fun stop() {
        started = false
        gaveUp = false
        handler.removeCallbacks(monitor)
        recoveryPosition = null
        detector.reset()
    }

    fun retryAt(positionMs: Long) {
        if (!started) return
        Log.i("PlayerStall", "retry-tapped position=$positionMs")
        PlayerTrace.record("stall retry position=$positionMs")
        gaveUp = false
        detector.reset()
        recoveryPosition = null
        player.seekTo(positionMs)
        player.prepare()
        player.playWhenReady = true
    }

    private companion object {
        const val POLL_INTERVAL_MS = 1_000L
        const val REPREPARE_AFTER_MS = 5_000L
    }
}
