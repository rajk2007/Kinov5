package com.lagradost.cloudstream3.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerReliabilityTest {
    @Test
    fun bufferingWithFrozenPositionRecoversOnlyAfterEightSeconds() {
        val detector = StallDetector()
        assertEquals(StallDecision.WAIT, detector.sample(StallPlaybackState.BUFFERING, 10_000, 14_000, 0))
        assertEquals(StallDecision.WAIT, detector.sample(StallPlaybackState.BUFFERING, 10_000, 14_000, 8_000))
        assertEquals(StallDecision.RECOVER, detector.sample(StallPlaybackState.BUFFERING, 10_000, 14_000, 8_001))
    }

    @Test
    fun readyStateClearsFrozenTimerAndProgressStartsANewWindow() {
        val detector = StallDetector()
        detector.sample(StallPlaybackState.BUFFERING, 1_000, 4_000, 0)
        assertEquals(StallDecision.WAIT, detector.sample(StallPlaybackState.READY, 1_000, 4_000, 7_000))
        assertEquals(StallDecision.WAIT, detector.sample(StallPlaybackState.BUFFERING, 1_000, 4_000, 7_100))
        assertEquals(StallDecision.WAIT, detector.sample(StallPlaybackState.BUFFERING, 1_500, 4_500, 14_000))
        assertEquals(StallDecision.WAIT, detector.sample(StallPlaybackState.BUFFERING, 1_500, 4_500, 22_000))
        assertEquals(StallDecision.RECOVER, detector.sample(StallPlaybackState.BUFFERING, 1_500, 4_500, 22_001))
    }

    @Test
    fun thirdStallGivesUpAfterTwoRecoveries() {
        val detector = StallDetector()
        assertEquals(StallDecision.WAIT, detector.sample(StallPlaybackState.BUFFERING, 0, 0, 0))
        assertEquals(StallDecision.RECOVER, detector.sample(StallPlaybackState.BUFFERING, 0, 0, 8_001))
        assertEquals(StallDecision.RECOVER, detector.sample(StallPlaybackState.BUFFERING, 0, 0, 16_002))
        assertEquals(StallDecision.GIVE_UP, detector.sample(StallPlaybackState.BUFFERING, 0, 0, 24_003))
        assertEquals(2, detector.recoveries())
    }

    @Test
    fun tapBeforeReadyQueuesLatestIntentAndAppliesOnceWhenTracksArrive() {
        val queue = SubtitleToggleApplyQueue()
        assertEquals(SubtitleToggleAction.QUEUED, queue.request(true, tracksReady = false).action)
        assertEquals(SubtitleToggleAction.QUEUED, queue.request(true, tracksReady = false).action)
        assertTrue(queue.hasQueuedIntent)
        assertEquals(SubtitleToggleAction.APPLY, queue.tracksReady(hasTracks = true)?.action)
        assertFalse(queue.hasQueuedIntent)
        assertEquals(SubtitleToggleAction.NO_OP, queue.complete(true, success = true).action)
        assertTrue(queue.confirmedEnabled)
    }

    @Test
    fun doubleTapWhileApplyingDoesNotStartTheSameChangeTwice() {
        val queue = SubtitleToggleApplyQueue()
        assertEquals(SubtitleToggleAction.APPLY, queue.request(true, tracksReady = true).action)
        assertEquals(SubtitleToggleAction.NO_OP, queue.request(true, tracksReady = true).action)
        queue.complete(true, success = true)
        assertTrue(queue.confirmedEnabled)
    }

    @Test
    fun offTapCancelsAnEarlierQueuedEnable() {
        val queue = SubtitleToggleApplyQueue()
        assertEquals(SubtitleToggleAction.QUEUED, queue.request(true, tracksReady = false).action)
        assertEquals(SubtitleToggleAction.NO_OP, queue.request(false, tracksReady = true).action)
        assertFalse(queue.hasQueuedIntent)
        assertEquals(null, queue.tracksReady(hasTracks = true))
        assertFalse(queue.confirmedEnabled)
    }

    @Test
    fun failedApplySnapsOptimisticSwitchBackToConfirmedState() {
        val queue = SubtitleToggleApplyQueue()
        assertEquals(SubtitleToggleAction.APPLY, queue.request(true, tracksReady = true).action)
        assertEquals(SubtitleToggleAction.FAILED, queue.complete(true, success = false).action)
        assertFalse(queue.optimisticEnabled)
        assertFalse(queue.confirmedEnabled)
    }

    @Test
    fun preferredAudioMatchesHumanLanguageAndIsoVariants() {
        val hindi = AudioTrack("h", "Hindi", "hi-in", null, 2, 0)
        val tamil = AudioTrack("t", "Tamil", "ta", null, 2, 1)
        assertEquals(hindi, findPreferredAudioTrack("Hindi", listOf(hindi, tamil)))
        assertEquals(tamil, findPreferredAudioTrack("ta", listOf(hindi, tamil)))
    }

    @Test
    fun originalAndMissingAudioDoNotOverridePlayerDefault() {
        val tracks = listOf(AudioTrack("h", "Hindi", "hi", null, 2, 0))
        assertEquals(null, findPreferredAudioTrack("Original", tracks))
        assertEquals(null, findPreferredAudioTrack("Japanese", tracks))
    }
}
