package io.github.seancheung.airplayer.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsVideoPlayerTest {

    @Test
    fun sanitizeVideoUrl_enforcesTrustedFlagAndSenderIp() {
        // Default untrusted calls must reject loopback and local LAN cleartext.
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://localhost:7000/master.m3u8"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://192.168.1.50:8080/clip.mov"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://cdn.example.com/video.mp4"))

        // Trusted native-synthesized reverse-channel HLS URL succeeds.
        assertEquals(
            "http://localhost:7000/master.m3u8",
            HlsVideoPlayer.sanitizeVideoUrl("http://localhost:7000/master.m3u8", internalHlsProxy = true)
        )
        // Public HTTPS direct playback succeeds.
        assertEquals(
            "https://cdn.example.com/video.mp4?token=abc",
            HlsVideoPlayer.sanitizeVideoUrl("  https://cdn.example.com/video.mp4?token=abc  ")
        )
        // Direct local HTTP succeeds only for the exact approved sender IP.
        assertNotNull(
            HlsVideoPlayer.sanitizeVideoUrl("http://192.168.1.50:8080/clip.mov", senderIp = "192.168.1.50")
        )
        assertNull(
            HlsVideoPlayer.sanitizeVideoUrl("http://192.168.1.51:8080/clip.mov", senderIp = "192.168.1.50")
        )
    }

    @Test
    fun sanitizeVideoUrl_rejectsUnsafeSchemesAndControlChars() {
        assertNull(HlsVideoPlayer.sanitizeVideoUrl(""))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("   "))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("file:///etc/passwd"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("content://media/external/video/1"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("android.resource://local.iscreen.receiver/raw/a"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("javascript:alert(1)"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("data:video/mp4;base64,AAAA"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("https://example.com/v.mp4\r\nInjected: 1"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("https://example.com/" + "a".repeat(9000)))
    }

    @Test
    fun isHlsUrl_distinguishesHlsFromProgressive() {
        assertTrue(HlsVideoPlayer.isHlsUrl("http://localhost:7000/master.m3u8"))
        assertTrue(HlsVideoPlayer.isHlsUrl("https://cdn.example.com/live/playlist.M3U8?sig=1"))
        assertFalse(HlsVideoPlayer.isHlsUrl("https://cdn.example.com/movie.mp4?token=1"))
        assertFalse(HlsVideoPlayer.isHlsUrl("http://192.168.1.20/video.mov"))
        assertFalse(HlsVideoPlayer.isHlsUrl("https://example.com/stream?id=42"))
    }

    @Test
    fun numericSanitizers_clampAndRejectNonFiniteValues() {
        assertEquals(0f, HlsVideoPlayer.sanitizeStartPositionSec(-5f), 0f)
        assertEquals(0f, HlsVideoPlayer.sanitizeStartPositionSec(Float.NaN), 0f)
        assertEquals(0f, HlsVideoPlayer.sanitizeStartPositionSec(Float.POSITIVE_INFINITY), 0f)
        assertEquals(12.5f, HlsVideoPlayer.sanitizeStartPositionSec(12.5f), 0f)

        assertNull(HlsVideoPlayer.sanitizeScrubPositionMs(Float.NaN))
        assertNull(HlsVideoPlayer.sanitizeScrubPositionMs(Float.NEGATIVE_INFINITY))
        assertEquals(0L, HlsVideoPlayer.sanitizeScrubPositionMs(-3f))
        assertEquals(1500L, HlsVideoPlayer.sanitizeScrubPositionMs(1.5f))

        assertNull(HlsVideoPlayer.sanitizeRate(Float.NaN))
        assertNull(HlsVideoPlayer.sanitizeRate(Float.POSITIVE_INFINITY))
        assertEquals(0f, HlsVideoPlayer.sanitizeRate(-1f))
        assertEquals(0f, HlsVideoPlayer.sanitizeRate(0f))
        assertEquals(0.1f, HlsVideoPlayer.sanitizeRate(0.01f))
        assertEquals(8.0f, HlsVideoPlayer.sanitizeRate(99f))
        assertEquals(1.5f, HlsVideoPlayer.sanitizeRate(1.5f))
    }
}
