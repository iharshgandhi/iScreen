package io.github.seancheung.airplayer.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaOwnershipCoordinatorTest {

    private class Harness {
        var stopSecondaryCalls = 0
        var flushMainAudioCalls = 0
        var stopHlsCalls = 0
        var clearPhotoCalls = 0
        var clearPinCalls = 0
        var resetMainAudioCalls = 0
        val audioOnlyEvents = mutableListOf<Boolean>()
        var lastStage: AirPlayService.DiagnosticsStage? = null
        var lastDetail: String = ""

        val coordinator = MediaOwnershipCoordinator(
            stopSecondaryMusic = { stopSecondaryCalls++ },
            flushMainAudio = { flushMainAudioCalls++ },
            stopHlsVideo = { stopHlsCalls++ },
            clearPhoto = { clearPhotoCalls++ },
            clearPin = { clearPinCalls++ },
            setAudioOnly = { audioOnlyEvents.add(it) },
            resetMainAudioSession = { resetMainAudioCalls++ },
            setDiagnostics = { stage, detail ->
                lastStage = stage
                lastDetail = detail
            },
        )
    }

    @Test
    fun mainMusicDisconnectThenScreenAudioFormatAndMirrorFrameClearsAudioOnlyAndFlushes() {
        val h = Harness()

        // 1. Main session ALAC music
        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = false)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)
        assertTrue(h.coordinator.canAcceptMainAudioData())

        // 2. Main session ALAC disconnects -> flushes previous audio and clears audioOnly
        h.coordinator.onConnectionDestroy(serverRunning = true)
        assertEquals(MediaOwner.NONE, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertEquals(1, h.flushMainAudioCalls)
        assertEquals(1, h.resetMainAudioCalls)

        // 3. New session connects with ct=8 screen=true (no onVideoSize yet)
        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = true)
        assertEquals(MediaOwner.MAIN_MIRROR, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertTrue(h.coordinator.canAcceptMainAudioData())

        // 4. First mirror frame arrives without onVideoSize -> allows mirrored audio+video without flushing mirror audio
        val flushBeforeMirrorFrame = h.flushMainAudioCalls
        h.coordinator.onMirrorFrame()
        assertEquals(MediaOwner.MAIN_MIRROR, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertEquals(flushBeforeMirrorFrame, h.flushMainAudioCalls)
        assertTrue(h.coordinator.canAcceptMainAudioData())
    }

    @Test
    fun overlappingMainMusicToScreenFormatClearsAudioOnlyAndFlushesOldAudio() {
        val h = Harness()

        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = false)
        assertTrue(h.coordinator.audioOnly)

        // Screen format arrives before old ALAC socket disconnects
        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = true)
        assertEquals(MediaOwner.MAIN_MIRROR, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertEquals(1, h.flushMainAudioCalls)

        // Subsequent onVideoSize and onFirstMirrorFrameRendered keep mirrored audio alive
        h.coordinator.onVideoSize(1920, 1080)
        h.coordinator.onFirstMirrorFrameRendered()
        assertEquals(1, h.flushMainAudioCalls)
        assertEquals(AirPlayService.DiagnosticsStage.RENDERING, h.lastStage)
        assertEquals("video", h.lastDetail)
    }

    @Test
    fun firstMirrorFrameClearsStaleAudioOnlyAndPhoto() {
        val h = Harness()

        h.coordinator.onConnectionInit()
        h.coordinator.onExternalAudioOnly(true)
        assertTrue(h.coordinator.audioOnly)

        h.coordinator.onMirrorFrame()
        assertEquals(MediaOwner.MAIN_MIRROR, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertEquals(1, h.flushMainAudioCalls)
    }

    @Test
    fun secondaryMusicStoppedWhenPhotoOrVideoWinsAndStaleCallbacksRejected() {
        val h = Harness()

        // Secondary AirPlay 2 music starts
        assertTrue(h.coordinator.onSecondaryFirstAudio())
        assertEquals(MediaOwner.SECONDARY_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)
        assertTrue(h.coordinator.canAcceptSecondaryData())

        // Photos wins
        h.coordinator.onPhotoShown(1920, 1080)
        assertEquals(MediaOwner.MAIN_PHOTO, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertTrue(h.coordinator.photoActive)
        assertEquals(1, h.stopSecondaryCalls)

        // Stale secondary callbacks must not take over
        assertFalse(h.coordinator.canAcceptSecondaryData())
        assertFalse(h.coordinator.onSecondaryFirstAudio())
        assertFalse(h.coordinator.onSecondarySessionEnded())
        assertEquals(MediaOwner.MAIN_PHOTO, h.coordinator.owner)

        // Stale main audio / metadata / mirror render callbacks must also be rejected while photo owns media
        assertFalse(h.coordinator.canAcceptMainAudioData())
        assertFalse(h.coordinator.canAcceptMainMetadata())
        h.coordinator.onFirstMirrorFrameRendered()
        assertEquals("photo 1920x1080", h.lastDetail)
    }

    @Test
    fun transientConnectionsDoNotResetActiveSecondaryMusicOrPhotoOrHls() {
        val h = Harness()

        // 1. Secondary music active -> transient connection opens, resets, closes
        assertTrue(h.coordinator.onSecondaryFirstAudio())
        h.coordinator.onConnectionInit()
        h.coordinator.onConnectionReset(104)
        h.coordinator.onConnectionDestroy(serverRunning = true)

        assertEquals(MediaOwner.SECONDARY_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)
        assertEquals(0, h.stopSecondaryCalls)
        assertEquals(0, h.resetMainAudioCalls)

        // 2. Photo active -> transient connection closes
        h.coordinator.onPhotoShown(1280, 720)
        h.coordinator.onConnectionInit()
        h.coordinator.onConnectionDestroy(serverRunning = true)
        assertEquals(MediaOwner.MAIN_PHOTO, h.coordinator.owner)
        assertTrue(h.coordinator.photoActive)
        assertEquals("photo 1280x720", h.lastDetail)

        // 3. HLS video active -> transient connection closes
        h.coordinator.onVideoPlay("hls")
        h.coordinator.onHlsActiveChanged(true)
        h.coordinator.onConnectionInit()
        h.coordinator.onConnectionDestroy(serverRunning = true)
        assertEquals(MediaOwner.MAIN_VIDEO, h.coordinator.owner)
        assertEquals("hls", h.lastDetail)
    }

    @Test
    fun videoPlayFlushesMainAudioAndStopsSecondary() {
        val h = Harness()

        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = false)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)

        h.coordinator.onVideoPlay("hls")
        assertEquals(MediaOwner.MAIN_VIDEO, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertEquals(1, h.flushMainAudioCalls)
        assertFalse(h.coordinator.canAcceptMainAudioData())
    }

    @Test
    fun secondarySessionEndsCleanlyWhenItStillOwnsMedia() {
        val h = Harness()

        assertTrue(h.coordinator.onSecondaryFirstAudio())
        assertTrue(h.coordinator.onSecondarySessionEnded())
        h.coordinator.finishSecondarySessionEnded(serverRunning = true)

        assertEquals(MediaOwner.NONE, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertEquals(AirPlayService.DiagnosticsStage.DISCONNECTED, h.lastStage)
        assertEquals("listening", h.lastDetail)
    }

    @Test
    fun delayedMusicAndMirrorCallbacksCannotReplaceDirectPlayback() {
        val h = Harness()
        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(false)
        h.coordinator.onVideoPlay("video")
        h.coordinator.onHlsActiveChanged(true)
        h.coordinator.onAudioFormat(false)
        h.coordinator.onExternalAudioOnly(true)
        h.coordinator.onVideoSize(1920, 1080)
        h.coordinator.onMirrorFrame()
        assertFalse(h.coordinator.canAcceptMainAudioData())
        assertFalse(h.coordinator.canAcceptSecondaryData())
        assertEquals(MediaOwner.MAIN_VIDEO, h.coordinator.owner)
        assertEquals(0, h.stopHlsCalls)
        h.coordinator.onHlsActiveChanged(false)
        h.coordinator.onAudioFormat(false)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)
    }
}
