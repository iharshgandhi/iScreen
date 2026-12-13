package io.github.seancheung.airplayer.audio

import org.junit.Assert.*
import org.junit.Test

class TrackBoundaryTest {
    private val boundary = TrackBoundary()

    @Test fun earlyProgressAndDelayedMetadataProduceOneSwap() {
        assertFalse(boundary.onProgress(1, 0, 180000, 0, 0))
        assertTrue(boundary.onProgress(2, 200, 220000, 179900, 180000))
        assertFalse(boundary.onMetadata(false))
        assertFalse(boundary.onMetadata(true))
        assertTrue(boundary.onMetadata(true))
    }

    @Test fun seekAndSessionResetDoNotAdvance() {
        boundary.onProgress(1, 0, 180000, 0, 0)
        assertFalse(boundary.onProgress(2, 0, 180000, 80000, 180000))
        boundary.reset()
        assertFalse(boundary.onProgress(3, 0, 240000, 80000, 180000))
    }

    @Test fun metadataFirstResetsPositionBeforeProgress() {
        boundary.onProgress(1, 0, 180000, 0, 0)
        assertTrue(boundary.onMetadata(true))
        assertFalse(boundary.onProgress(2, 0, 210000, 350, 210000))
    }
}
