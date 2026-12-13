package io.github.seancheung.airplayer.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPlaybackTrackerTest {

    @Test
    fun initialStateIsPausedAndInactive() {
        val tracker = AudioPlaybackTracker()
        assertFalse(tracker.isPlaying)
        assertFalse(tracker.isAudioActive(1_000L))
        assertEquals(0L, tracker.currentPositionMs(1_000L))
        assertEquals(0L, tracker.durationMs)
    }

    @Test
    fun freezesProgressAtLastAudioAfterJitterAllowanceAndResumesWithoutJump() {
        val tracker = AudioPlaybackTracker(jitterMs = 400L)

        // Start streaming and receive progress report at t=1000ms (pos=10s, dur=180s)
        assertTrue(tracker.onAudioPacket(1_000L))
        tracker.onProgress(posMs = 10_000L, durMs = 180_000L, nowMs = 1_000L)
        assertTrue(tracker.isPlaying)
        assertTrue(tracker.isAudioActive(1_000L))

        // Packets continue until t=5000ms; small gap (250ms < 400ms) keeps playing
        for (t in 1100L..4900L step 100) tracker.onAudioPacket(t)
        assertFalse(tracker.onAudioPacket(5_000L))
        assertFalse(tracker.refresh(5_250L))
        assertTrue(tracker.isPlaying)
        assertTrue(tracker.isAudioActive(5_250L))
        assertEquals(14_250L, tracker.currentPositionMs(5_250L))

        // Sender pauses / call interrupts at t=5000ms -> at t=5400ms (400ms elapsed) freeze at lastAudioAt (14_000ms)
        assertTrue(tracker.refresh(5_400L))
        assertFalse(tracker.isPlaying)
        assertFalse(tracker.isAudioActive(5_400L))
        assertEquals(14_000L, tracker.currentPositionMs(5_400L))
        assertEquals(14_000L, tracker.currentPositionMs(20_000L))

        // Resume 15s later at t=20_000ms: continues from 14_000ms without jumping
        assertTrue(tracker.onAudioPacket(20_000L))
        assertTrue(tracker.isPlaying)
        assertTrue(tracker.isAudioActive(20_000L))
        assertEquals(14_000L, tracker.currentPositionMs(20_000L))
        for (t in 20100L..21000L step 100) tracker.onAudioPacket(t)
        assertEquals(15_000L, tracker.currentPositionMs(21_000L))
    }

    @Test
    fun honorsSenderSeeksWhilePlayingAndWhilePaused() {
        val tracker = AudioPlaybackTracker(jitterMs = 400L)

        // Seek while paused (no recent audio) updates position without starting playback
        assertFalse(tracker.onProgress(posMs = 45_000L, durMs = 180_000L, nowMs = 1_000L))
        assertFalse(tracker.isPlaying)
        assertEquals(45_000L, tracker.currentPositionMs(5_000L))

        // Start audio -> resumes from seeked position
        assertTrue(tracker.onAudioPacket(5_000L))
        for (t in 5100L..6000L step 100) tracker.onAudioPacket(t)
        assertEquals(46_000L, tracker.currentPositionMs(6_000L))

        // Backward seek while playing
        assertFalse(tracker.onProgress(posMs = 20_000L, durMs = 180_000L, nowMs = 6_000L))
        assertTrue(tracker.isPlaying)
        for (t in 6100L..7500L step 100) tracker.onAudioPacket(t)
        assertEquals(21_500L, tracker.currentPositionMs(7_500L))
    }

    @Test
    fun resetsOnTrackChangeAndDisconnect() {
        val tracker = AudioPlaybackTracker(jitterMs = 400L)
        tracker.onAudioPacket(1_000L)
        tracker.onProgress(posMs = 90_000L, durMs = 180_000L, nowMs = 1_000L)
        for (t in 1100L..3000L step 100) tracker.onAudioPacket(t)
        assertEquals(92_000L, tracker.currentPositionMs(3_000L))

        // Same track metadata refresh keeps position
        tracker.onTrackMetadata(durMs = 180_000L, trackChanged = false, nowMs = 3_000L)
        assertEquals(92_000L, tracker.currentPositionMs(3_000L))

        // New track resets position to 0
        tracker.onTrackMetadata(durMs = 210_000L, trackChanged = true, nowMs = 3_000L)
        assertEquals(0L, tracker.currentPositionMs(3_000L))
        assertEquals(210_000L, tracker.durationMs)

        // Disconnect resets all state
        tracker.reset()
        assertFalse(tracker.isPlaying)
        assertFalse(tracker.isAudioActive(3_000L))
        assertEquals(0L, tracker.currentPositionMs(3_000L))
        assertEquals(0L, tracker.durationMs)
    }

    @Test
    fun explicitPlayAndPauseAreIdempotentAndAvoidInFlightRebound() {
        val tracker = AudioPlaybackTracker(
            jitterMs = 400L,
            explicitPlayGraceMs = 1_200L,
            explicitPauseSuppressMs = 500L,
        )

        tracker.onAudioPacket(1_000L)
        tracker.onProgress(posMs = 30_000L, durMs = 120_000L, nowMs = 1_000L)

        // Explicit play while already playing is a no-op (no jump)
        for (t in 1100L..2000L step 100) tracker.onAudioPacket(t)
        assertFalse(tracker.setPlayingExplicit(true, 2_000L))
        assertEquals(31_000L, tracker.currentPositionMs(2_000L))

        // Explicit pause freezes immediately; second pause is idempotent
        assertTrue(tracker.setPlayingExplicit(false, 2_000L))
        assertFalse(tracker.setPlayingExplicit(false, 2_100L))
        assertFalse(tracker.isPlaying)
        assertEquals(31_000L, tracker.currentPositionMs(2_100L))

        // Brief in-flight packet within suppress window does not flip back to playing
        assertFalse(tracker.onAudioPacket(2_200L))
        assertFalse(tracker.isPlaying)

        // Explicit play starts grace window so it doesn't immediately auto-pause before packets arrive
        assertTrue(tracker.setPlayingExplicit(true, 3_000L))
        assertFalse(tracker.setPlayingExplicit(true, 3_100L))
        assertFalse(tracker.refresh(3_500L))
        assertTrue(tracker.isPlaying)

        // If no packets arrive past grace window, it settles back to paused
        assertTrue(tracker.refresh(4_300L))
        assertFalse(tracker.isPlaying)
    }

    @Test
    fun interruptionWithoutPollingAndStaleProgress() {
        val tracker = AudioPlaybackTracker()
        tracker.onAudioPacket(1000)
        tracker.onProgress(3000, 60000, 1000)
        tracker.onAudioPacket(1200)
        tracker.onAudioPacket(30100)
        assertEquals(3200L, tracker.currentPositionMs(30100))
        tracker.setPlayingExplicit(false, 30200)
        tracker.onProgress(3300, 60000, 30300)
        assertFalse(tracker.isPlaying)
        assertEquals(3300L, tracker.currentPositionMs(35000))
    }
}
