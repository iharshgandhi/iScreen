package io.github.seancheung.airplayer.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPlaybackTrackerRegressionTest {

    @Test
    fun jitterBoundaryExactThresholdTransitionsToPausedAtLastAudioTimestamp() {
        val tracker = AudioPlaybackTracker(jitterMs = 400L)

        assertTrue(tracker.onAudioPacket(1_000L))
        tracker.onProgress(posMs = 5_000L, durMs = 60_000L, nowMs = 1_000L)

        // At 1_399ms (399ms < 400ms), audio is still active and playing.
        assertTrue(tracker.isAudioActive(1_399L))
        assertFalse(tracker.refresh(1_399L))
        assertTrue(tracker.isPlaying)
        assertEquals(5_399L, tracker.currentPositionMs(1_399L))

        // At 1_400ms (400ms == jitterMs), audio becomes inactive and freezes at lastAudioAt (1_000ms -> 5_000ms).
        assertFalse(tracker.isAudioActive(1_400L))
        assertTrue(tracker.refresh(1_400L))
        assertFalse(tracker.isPlaying)
        assertEquals(5_000L, tracker.currentPositionMs(1_400L))
        assertEquals(5_000L, tracker.currentPositionMs(10_000L))
    }

    @Test
    fun explicitPlayGraceAndPauseSuppressExactBoundaries() {
        val tracker = AudioPlaybackTracker(
            jitterMs = 400L,
            explicitPlayGraceMs = 1_200L,
            explicitPauseSuppressMs = 500L,
        )

        assertTrue(tracker.onAudioPacket(1_000L))
        tracker.onProgress(posMs = 10_000L, durMs = 120_000L, nowMs = 1_000L)

        // Keep the stream active until the button press, within the 400 ms jitter limit.
        for (ms in 1_250L..1_750L step 250L) assertFalse(tracker.onAudioPacket(ms))

        // Explicit pause at t=2_000ms sets suppress window [2_000, 2_500).
        assertTrue(tracker.setPlayingExplicit(false, 2_000L))
        assertFalse(tracker.isPlaying)
        assertEquals(11_000L, tracker.currentPositionMs(2_000L))

        // Packet at 2_499ms is still suppressed.
        assertFalse(tracker.onAudioPacket(2_499L))
        assertFalse(tracker.isPlaying)

        // Progress during suppress window updates position while staying paused.
        assertFalse(tracker.onProgress(posMs = 12_000L, durMs = 120_000L, nowMs = 2_499L))
        assertFalse(tracker.isPlaying)
        assertEquals(12_000L, tracker.currentPositionMs(2_499L))

        // Packet at exact boundary 2_500ms is NOT suppressed and resumes from 12_000ms.
        assertTrue(tracker.onAudioPacket(2_500L))
        assertTrue(tracker.isPlaying)

        assertFalse(tracker.onAudioPacket(2_750L))
        // Pause again at 3_000ms, then explicit play at 4_000ms sets grace [4_000, 5_200).
        assertTrue(tracker.setPlayingExplicit(false, 3_000L))
        assertTrue(tracker.setPlayingExplicit(true, 4_000L))
        assertFalse(tracker.refresh(5_199L))
        assertTrue(tracker.isPlaying)

        // At exact grace end 5_200ms with no packets, refresh settles back to paused.
        assertTrue(tracker.refresh(5_200L))
        assertFalse(tracker.isPlaying)
    }

    @Test
    fun rapidTrackMetadataChangesPreservePlayingStateAndClampDuration() {
        val tracker = AudioPlaybackTracker(jitterMs = 400L)

        tracker.onAudioPacket(1_000L)
        tracker.onProgress(posMs = 40_000L, durMs = 100_000L, nowMs = 1_000L)
        tracker.onAudioPacket(1_200L)
        assertEquals(40_200L, tracker.currentPositionMs(1_200L))

        // Rapid skip to Track 2 while playing -> position resets to 0, stays playing.
        tracker.onTrackMetadata(durMs = 150_000L, trackChanged = true, nowMs = 1_200L)
        assertTrue(tracker.isPlaying)
        assertEquals(0L, tracker.currentPositionMs(1_200L))
        assertEquals(150_000L, tracker.durationMs)

        // Rapid skip to Track 3 with missing duration (0L) -> position resets to 0, duration is 0L.
        tracker.onAudioPacket(1_300L)
        assertEquals(100L, tracker.currentPositionMs(1_300L))
        tracker.onTrackMetadata(durMs = 0L, trackChanged = true, nowMs = 1_300L)
        assertEquals(0L, tracker.currentPositionMs(1_300L))
        assertEquals(0L, tracker.durationMs)

        // Same-track metadata arrives later with actual duration -> keeps position, updates duration.
        tracker.onAudioPacket(1_500L)
        assertEquals(200L, tracker.currentPositionMs(1_500L))
        tracker.onTrackMetadata(durMs = 180_000L, trackChanged = false, nowMs = 1_500L)
        assertEquals(200L, tracker.currentPositionMs(1_500L))
        assertEquals(180_000L, tracker.durationMs)
    }

    @Test
    fun clampsOutOfRangeProgressAndDurationUpdates() {
        val tracker = AudioPlaybackTracker(jitterMs = 400L)

        tracker.onAudioPacket(1_000L)
        // Negative duration coerces to 0, negative position coerces to 0.
        tracker.onProgress(posMs = -500L, durMs = -10L, nowMs = 1_000L)
        assertEquals(0L, tracker.durationMs)
        assertEquals(0L, tracker.currentPositionMs(1_000L))

        // Position exceeding positive duration clamps to duration.
        tracker.onProgress(posMs = 95_000L, durMs = 60_000L, nowMs = 1_000L)
        assertEquals(60_000L, tracker.durationMs)
        assertEquals(60_000L, tracker.currentPositionMs(1_000L))

        // Extrapolation past duration clamps at durationMs.
        tracker.onAudioPacket(1_300L)
        assertEquals(60_000L, tracker.currentPositionMs(1_300L))

        // Same-track metadata shrinking duration clamps existing position.
        tracker.onTrackMetadata(durMs = 45_000L, trackChanged = false, nowMs = 1_300L)
        assertEquals(45_000L, tracker.durationMs)
        assertEquals(45_000L, tracker.currentPositionMs(1_300L))
    }

    @Test
    fun onProgressDetectsStaleAudioWithoutPriorRefresh() {
        val tracker = AudioPlaybackTracker(jitterMs = 400L)

        assertTrue(tracker.onAudioPacket(1_000L))
        assertTrue(tracker.isPlaying)

        // No packets for 1_000ms (>= jitterMs). onProgress transitions isPlaying true -> false.
        assertTrue(tracker.onProgress(posMs = 25_000L, durMs = 100_000L, nowMs = 2_000L))
        assertFalse(tracker.isPlaying)
        assertEquals(25_000L, tracker.currentPositionMs(2_000L))
    }

    @Test
    fun resetClearsAllStateAndAllowsCleanRestart() {
        val tracker = AudioPlaybackTracker(jitterMs = 400L)

        tracker.onAudioPacket(1_000L)
        tracker.onProgress(posMs = 30_000L, durMs = 90_000L, nowMs = 1_000L)
        tracker.setPlayingExplicit(false, 1_100L)

        tracker.reset()
        assertFalse(tracker.isPlaying)
        assertFalse(tracker.isAudioActive(1_100L))
        assertEquals(0L, tracker.positionMs)
        assertEquals(0L, tracker.durationMs)
        assertEquals(0L, tracker.currentPositionMs(1_100L))

        // Immediately after reset, explicit pause suppress window is also cleared.
        assertTrue(tracker.onAudioPacket(1_150L))
        assertTrue(tracker.isPlaying)
        assertEquals(0L, tracker.currentPositionMs(1_150L))
    }
}
