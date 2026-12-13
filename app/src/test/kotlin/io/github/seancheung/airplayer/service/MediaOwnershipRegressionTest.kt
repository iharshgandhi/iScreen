package io.github.seancheung.airplayer.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression scenarios for [MediaOwnershipCoordinator] covering:
 * - audio -> photos / video / mirror -> audio transitions
 * - disconnect / reconnect and multi-client reference counting
 * - stop / resetAll and late-arriving callbacks
 */
class MediaOwnershipRegressionTest {

    private class Harness {
        var stopSecondaryCalls = 0
        var flushMainAudioCalls = 0
        var stopHlsCalls = 0
        var clearPhotoCalls = 0
        var clearPinCalls = 0
        var resetMainAudioCalls = 0
        val audioOnlyEvents = mutableListOf<Boolean>()
        val diagnosticsHistory = mutableListOf<Pair<AirPlayService.DiagnosticsStage, String>>()

        val coordinator = MediaOwnershipCoordinator(
            stopSecondaryMusic = { stopSecondaryCalls++ },
            flushMainAudio = { flushMainAudioCalls++ },
            stopHlsVideo = { stopHlsCalls++ },
            clearPhoto = { clearPhotoCalls++ },
            clearPin = { clearPinCalls++ },
            setAudioOnly = { audioOnlyEvents.add(it) },
            resetMainAudioSession = { resetMainAudioCalls++ },
            setDiagnostics = { stage, detail -> diagnosticsHistory.add(stage to detail) },
        )

        val lastDiagnostics: Pair<AirPlayService.DiagnosticsStage, String>?
            get() = diagnosticsHistory.lastOrNull()
    }

    @Test
    fun mainAudioToPhotoAndBackToMainAudioRoundTrip() {
        val h = Harness()

        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = false)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)

        // Photo interrupts main music: flushes audio, clears audioOnly, marks photoActive
        h.coordinator.onPhotoShown(1920, 1080)
        assertEquals(MediaOwner.MAIN_PHOTO, h.coordinator.owner)
        assertTrue(h.coordinator.photoActive)
        assertFalse(h.coordinator.audioOnly)
        assertEquals(1, h.flushMainAudioCalls)
        assertFalse(h.coordinator.canAcceptMainAudioData())

        // Photo cleared -> returns to NONE, then new main audio format resumes music
        h.coordinator.onPhotoCleared()
        assertEquals(MediaOwner.NONE, h.coordinator.owner)
        assertFalse(h.coordinator.photoActive)

        h.coordinator.onAudioFormat(usingScreen = false)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)
        assertTrue(h.coordinator.canAcceptMainAudioData())
        assertEquals(listOf(true, false, true), h.audioOnlyEvents)
    }

    @Test
    fun secondaryAudioToPhotoToVideoAndBackToSecondaryAudio() {
        val h = Harness()

        assertTrue(h.coordinator.onSecondaryFirstAudio())
        assertEquals(MediaOwner.SECONDARY_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)

        // Photo takes over from secondary music
        h.coordinator.onPhotoShown(1280, 720)
        assertEquals(MediaOwner.MAIN_PHOTO, h.coordinator.owner)
        assertEquals(1, h.stopSecondaryCalls)
        assertFalse(h.coordinator.audioOnly)
        assertFalse(h.coordinator.canAcceptSecondaryData())

        // Video takes over from photo: clears active photo and becomes MAIN_VIDEO
        h.coordinator.onVideoPlay("hls")
        h.coordinator.onHlsActiveChanged(true)
        assertEquals(MediaOwner.MAIN_VIDEO, h.coordinator.owner)
        assertFalse(h.coordinator.photoActive)
        assertEquals(1, h.clearPhotoCalls)

        // Video stops -> secondary music can start cleanly again when no main clients exist
        h.coordinator.onVideoStop()
        h.coordinator.onHlsActiveChanged(false)
        assertEquals(MediaOwner.NONE, h.coordinator.owner)
        assertTrue(h.coordinator.canAcceptSecondaryData())
        assertTrue(h.coordinator.onSecondaryFirstAudio())
        assertEquals(MediaOwner.SECONDARY_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)
    }

    @Test
    fun mainAudioToMirrorAndBackToMainAudioFlushesBothTransitions() {
        val h = Harness()

        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = false)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.needsMirrorTakeover())

        // Mirror starts via onVideoSize
        h.coordinator.onVideoSize(1920, 1080)
        assertEquals(MediaOwner.MAIN_MIRROR, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertFalse(h.coordinator.needsMirrorTakeover())
        assertEquals(1, h.flushMainAudioCalls)
        assertTrue(h.coordinator.isMainAudioOwner())

        // Switching back from mirror to audio-only flushes mirror audio and re-enables audioOnly
        h.coordinator.onAudioFormat(usingScreen = false)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)
        assertEquals(2, h.flushMainAudioCalls)
        assertEquals(AirPlayService.DiagnosticsStage.MEDIA_ARRIVAL to "audio", h.lastDiagnostics)
    }

    @Test
    fun mainAudioToVideoAndBackToMainAudioAfterHlsStops() {
        val h = Harness()

        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = false)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)

        h.coordinator.onVideoPlay("video")
        h.coordinator.onHlsActiveChanged(true)
        assertEquals(MediaOwner.MAIN_VIDEO, h.coordinator.owner)
        assertEquals(1, h.flushMainAudioCalls)

        // While MAIN_VIDEO owns playback, audio/mirror signals are ignored without stopping HLS
        h.coordinator.onAudioFormat(usingScreen = true)
        h.coordinator.onVideoSize(1280, 720)
        h.coordinator.onMirrorFrame()
        assertEquals(MediaOwner.MAIN_VIDEO, h.coordinator.owner)
        assertEquals(0, h.stopHlsCalls)

        // After HLS stops, main audio can take ownership again
        h.coordinator.onVideoStop()
        h.coordinator.onHlsActiveChanged(false)
        assertEquals(MediaOwner.NONE, h.coordinator.owner)

        h.coordinator.onAudioFormat(usingScreen = false)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)
    }

    @Test
    fun multiClientDisconnectKeepsSessionUntilLastClientLeavesThenReconnects() {
        val h = Harness()

        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = false)
        h.coordinator.onConnectionInit() // second control connection

        // First client disconnects -> session remains active
        h.coordinator.onConnectionDestroy(serverRunning = true)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)
        assertEquals(0, h.flushMainAudioCalls)
        assertEquals(0, h.resetMainAudioCalls)

        // Connection reset while a client is still connected does not emit DISCONNECTED
        val diagCountBeforeReset = h.diagnosticsHistory.size
        h.coordinator.onConnectionReset(104)
        assertEquals(diagCountBeforeReset, h.diagnosticsHistory.size)

        // Last client disconnects -> flushes, resets session, emits DISCONNECTED
        h.coordinator.onConnectionDestroy(serverRunning = true)
        assertEquals(MediaOwner.NONE, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertEquals(1, h.flushMainAudioCalls)
        assertEquals(1, h.resetMainAudioCalls)
        assertEquals(AirPlayService.DiagnosticsStage.DISCONNECTED to "listening", h.lastDiagnostics)

        // Extra destroy below zero is clamped and safe; reconnect enters CONNECTING_AUTH
        h.coordinator.onConnectionDestroy(serverRunning = false)
        h.coordinator.onConnectionInit()
        assertEquals(AirPlayService.DiagnosticsStage.CONNECTING_AUTH to "clients=1", h.lastDiagnostics)
    }

    @Test
    fun connectionResetDiagnosticsOnlyApplyWhenIdleOrLastMainClientGone() {
        val h = Harness()

        // Idle reset records DISCONNECTED
        h.coordinator.onConnectionReset(54)
        assertEquals(AirPlayService.DiagnosticsStage.DISCONNECTED to "reset:54", h.lastDiagnostics)

        // Secondary music active -> reset does not overwrite diagnostics
        assertTrue(h.coordinator.onSecondaryFirstAudio())
        val countWhileSecondary = h.diagnosticsHistory.size
        h.coordinator.onConnectionReset(32)
        assertEquals(countWhileSecondary, h.diagnosticsHistory.size)
    }

    @Test
    fun stopResetAllBlocksLateCallbacksFromTakingOver() {
        val h = Harness()

        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = true)
        assertEquals(MediaOwner.MAIN_MIRROR, h.coordinator.owner)

        // Simulate service stop/restart teardown
        h.coordinator.resetAll()
        assertEquals(MediaOwner.NONE, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertFalse(h.coordinator.photoActive)

        val diagBeforeLate = h.diagnosticsHistory.size

        // Late mirror render callback after stop
        h.coordinator.onFirstMirrorFrameRendered()
        assertEquals(MediaOwner.NONE, h.coordinator.owner)
        assertEquals(diagBeforeLate, h.diagnosticsHistory.size)

        // Late secondary end callbacks after stop
        assertFalse(h.coordinator.onSecondarySessionEnded())
        h.coordinator.finishSecondarySessionEnded(serverRunning = true)
        assertEquals(0, h.resetMainAudioCalls)

        // Late external audioOnly(false) after stop
        h.coordinator.onExternalAudioOnly(false)
        assertEquals(MediaOwner.NONE, h.coordinator.owner)
        assertEquals(0, h.flushMainAudioCalls)

        // Late photo cleared after stop
        h.coordinator.onPhotoCleared()
        assertEquals(MediaOwner.NONE, h.coordinator.owner)
    }

    @Test
    fun lateHlsAndSecondaryCallbacksDoNotClobberActiveMainMusic() {
        val h = Harness()

        h.coordinator.onConnectionInit()
        h.coordinator.onAudioFormat(usingScreen = false)
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)

        // Late HLS inactive/stop callbacks must not clear MAIN_MUSIC
        h.coordinator.onHlsActiveChanged(false)
        h.coordinator.onVideoStop()
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)
        assertTrue(h.coordinator.audioOnly)

        // Late secondary audio start is rejected while MAIN_MUSIC is active
        assertFalse(h.coordinator.onSecondaryFirstAudio())
        assertEquals(MediaOwner.MAIN_MUSIC, h.coordinator.owner)

        // External audioOnly(false) while connected transitions MAIN_MUSIC -> MAIN_MIRROR
        h.coordinator.onExternalAudioOnly(false)
        assertEquals(MediaOwner.MAIN_MIRROR, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        assertEquals(1, h.flushMainAudioCalls)
    }

    @Test
    fun secondarySessionEndWithoutAudioOnlyResetsMainAudioSession() {
        val h = Harness()

        assertTrue(h.coordinator.onSecondaryFirstAudio())
        assertTrue(h.coordinator.onSecondarySessionEnded())

        // If external audioOnly(false) is ignored for SECONDARY_MUSIC, audioOnly stays true
        h.coordinator.onExternalAudioOnly(false)
        assertTrue(h.coordinator.audioOnly)

        // Finishing secondary session clears owner and audioOnly
        h.coordinator.finishSecondarySessionEnded(serverRunning = false)
        assertEquals(MediaOwner.NONE, h.coordinator.owner)
        assertFalse(h.coordinator.audioOnly)
        // serverRunning = false -> no DISCONNECTED diagnostics emitted
        assertTrue(h.diagnosticsHistory.isEmpty())
    }
}
