package io.github.seancheung.airplayer.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackBoundaryAndAudioFlowRegressionTest {

    @Test
    fun seekVsSkipBoundaryConditions() {
        val boundary = TrackBoundary()

        // Establish Track 1 (start=100, dur=180s).
        assertFalse(boundary.onProgress(start = 100L, position = 0L, duration = 180_000L, oldPosition = 0L, oldDuration = 0L))

        // Seek back to start with same duration (even if start timestamp shifts) -> false.
        assertFalse(boundary.onProgress(start = 200L, position = 0L, duration = 180_000L, oldPosition = 50_000L, oldDuration = 180_000L))

        // Duration difference of 999ms (< 1000ms) -> treated as same track / seek, returns false.
        assertFalse(boundary.onProgress(start = 300L, position = 0L, duration = 180_999L, oldPosition = 50_000L, oldDuration = 180_000L))

        // New position > 6000ms (6001ms) -> seek into track, returns false.
        assertFalse(boundary.onProgress(start = 400L, position = 6_001L, duration = 210_000L, oldPosition = 50_000L, oldDuration = 180_000L))

        // Old position < 8000ms (7999ms) -> too early to confirm progress-first skip, returns false.
        assertFalse(boundary.onProgress(start = 500L, position = 500L, duration = 210_000L, oldPosition = 7_999L, oldDuration = 180_000L))

        // Exact thresholds: oldPosition == 8000ms, position == 6000ms, abs(durDiff) == 1000ms -> true.
        assertTrue(boundary.onProgress(start = 600L, position = 6_000L, duration = 181_000L, oldPosition = 8_000L, oldDuration = 180_000L))
    }

    @Test
    fun duplicateProgressAndDuplicateMetadataProduceSingleAdvance() {
        val boundary = TrackBoundary()

        assertFalse(boundary.onProgress(1L, 0L, 180_000L, 0L, 0L))
        // Progress-first track change.
        assertTrue(boundary.onProgress(2L, 100L, 210_000L, 90_000L, 180_000L))
        // Duplicate progress for the new track does not re-trigger.
        assertFalse(boundary.onProgress(2L, 300L, 210_000L, 100L, 210_000L))
        // Unchanged metadata does not clear awaitingMetadata or advance.
        assertFalse(boundary.onMetadata(changed = false))
        // Delayed metadata for Track 2 clears awaitingMetadata without double-advancing.
        assertFalse(boundary.onMetadata(changed = true))
        // Duplicate metadata for Track 2 does not advance.
        assertFalse(boundary.onMetadata(changed = false))
        // Next track (Track 3) metadata-first advances cleanly.
        assertTrue(boundary.onMetadata(changed = true))
    }

    @Test
    fun sameDurationConsecutiveTracksAdvanceViaMetadata() {
        val boundary = TrackBoundary()

        assertFalse(boundary.onProgress(1L, 0L, 180_000L, 0L, 0L))
        // Track 2 has identical duration (180_000ms) -> progress alone does not advance.
        assertFalse(boundary.onProgress(2L, 100L, 180_000L, 179_000L, 180_000L))
        // Metadata arrives -> advances once.
        assertTrue(boundary.onMetadata(changed = true))
    }

    @Test
    fun rapidSkipsWhenTrack2MetadataArrivesBeforeTrack3Metadata() {
        val boundary = TrackBoundary()

        assertFalse(boundary.onProgress(1L, 0L, 180_000L, 0L, 0L))
        // Track 1 -> Track 2 (progress-first).
        assertTrue(boundary.onProgress(2L, 200L, 200_000L, 60_000L, 180_000L))
        // Rapid skip to Track 3 before Track 2 metadata arrives (oldPosition=200ms < 8000ms).
        assertFalse(boundary.onProgress(3L, 150L, 240_000L, 200L, 200_000L))
        // Track 2 metadata arrives (clears awaitingMetadata without advancing).
        assertFalse(boundary.onMetadata(changed = true))
        // Track 3 metadata arrives -> advances for Track 3.
        assertTrue(boundary.onMetadata(changed = true))
    }

    @Test
    fun resetClearsAwaitingMetadataAndLastStart() {
        val boundary = TrackBoundary()

        assertFalse(boundary.onProgress(10L, 0L, 180_000L, 0L, 0L))
        assertTrue(boundary.onProgress(20L, 100L, 210_000L, 80_000L, 180_000L))

        // Session resets before metadata for Track 20 arrives.
        boundary.reset()

        // New session starts with Track 30 -> metadata advances cleanly, not swallowed by stale awaitingMetadata.
        assertFalse(boundary.onProgress(30L, 0L, 240_000L, 0L, 0L))
        assertTrue(boundary.onMetadata(changed = true))
    }

    @Test
    fun sameTitleDifferentRecordingAdvancesAndEmptyUpdatesDoNot() {
        val boundary = TrackBoundary()
        val first = TrackInfo().withMetadata(mapOf("minm" to "Intro", "mper" to 42L), boundary)
        assertEquals(first, first.withMetadata(emptyMap(), boundary))
        val second = first.withMetadata(mapOf("minm" to "Intro", "mper" to 43L), boundary)
        assertEquals(1L, second.sequence)
        val enriched = second.withMetadata(mapOf("minm" to "Intro", "mper" to 43L, "asal" to "Live"), boundary)
        assertEquals(1L, enriched.sequence)
    }

    @Test
    fun combinedAudioOnlyTrackChangeFlowWithTrackerAndMetadata() {
        val boundary = TrackBoundary()
        val tracker = AudioPlaybackTracker(jitterMs = 400L)
        var trackInfo = TrackInfo()

        fun simulateMetadata(map: Map<String, Any>, nowMs: Long) {
            val prev = trackInfo
            trackInfo = prev.withMetadata(map, boundary)
            tracker.onTrackMetadata(trackInfo.durationMs, trackInfo.sequence != prev.sequence, nowMs)
        }

        fun simulateProgress(posMs: Long, durMs: Long, start: Long, nowMs: Long) {
            if (boundary.onProgress(start, posMs, durMs, tracker.currentPositionMs(nowMs), tracker.durationMs)) {
                trackInfo = trackInfo.advanceTimeline()
            }
            tracker.onProgress(posMs, durMs, nowMs)
        }

        // Initial Track 1: audio starts, metadata & progress arrive.
        tracker.onAudioPacket(1_000L)
        simulateMetadata(mapOf("minm" to "Song A", "asar" to "Artist A", "astm" to 180_000L), 1_000L)
        simulateProgress(posMs = 0L, durMs = 180_000L, start = 1L, nowMs = 1_000L)
        assertEquals(0L, trackInfo.sequence)

        // Playback advances to 45s.
        tracker.onAudioPacket(46_000L)
        simulateProgress(posMs = 45_000L, durMs = 180_000L, start = 1L, nowMs = 46_000L)
        assertEquals(45_000L, tracker.currentPositionMs(46_000L))

        // Progress-first skip to Track 2 (dur=210s).
        simulateProgress(posMs = 200L, durMs = 210_000L, start = 2L, nowMs = 46_100L)
        assertEquals(1L, trackInfo.sequence)
        assertEquals(200L, tracker.currentPositionMs(46_100L))

        // Delayed metadata for Track 2 arrives -> sequence stays 1, position is not reset to 0.
        tracker.onAudioPacket(46_300L)
        simulateMetadata(mapOf("minm" to "Song B", "asar" to "Artist B", "astm" to 210_000L), 46_300L)
        assertEquals(1L, trackInfo.sequence)
        assertEquals("Song B", trackInfo.title)
        assertEquals(400L, tracker.currentPositionMs(46_300L))

        // Metadata-first skip to Track 3 (with only album set, title & artist empty).
        simulateMetadata(mapOf("asal" to "Only Album"), 46_500L)
        assertEquals(2L, trackInfo.sequence)
        assertEquals("Only Album", trackInfo.album)
        assertEquals(0L, tracker.currentPositionMs(46_500L))
    }
}
