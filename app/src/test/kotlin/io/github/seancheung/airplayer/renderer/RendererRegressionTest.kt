package io.github.seancheung.airplayer.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Regression scenarios for renderer policies:
 * - [DecoderInputPump] backpressure, retry limits, monotonic time caps, and decoder error propagation
 * - [MirrorSync] sync-loss / random-access NAL detection across AVC & HEVC
 * - [ProxyConfig] and [HlsVideoPlayer] URL/parameter boundary policies
 */
class RendererRegressionTest {

    // --- DecoderInputPump: backpressure, retry limits, decoder errors ---

    @Test
    fun acquireRecoversOnExactMaxAttemptBoundary() {
        var attempt = 0
        var drainCount = 0

        val idx = DecoderInputPump.acquire(
            dequeue = {
                attempt++
                if (attempt < DecoderInputPump.MAX_ATTEMPTS) -1 else 11
            },
            drain = { drainCount++ },
            now = { 100L },
        )

        assertEquals(11, idx)
        assertEquals(DecoderInputPump.MAX_ATTEMPTS, attempt)
        assertEquals(DecoderInputPump.MAX_ATTEMPTS - 1, drainCount)
    }

    @Test
    fun acquireContinuesOneNsBeforeTimeCapAndStopsAtExactTimeCap() {
        var clockNs = 1_000_000_000L
        var dequeueCalls = 0
        var drainCalls = 0

        val idx = DecoderInputPump.acquire(
            dequeue = {
                dequeueCalls++
                when (dequeueCalls) {
                    1 -> {
                        // 1ns short of MAX_WAIT_NS -> must still drain and retry
                        clockNs += DecoderInputPump.MAX_WAIT_NS - 1L
                        -1
                    }
                    else -> {
                        // Pushes elapsed to >= MAX_WAIT_NS -> stops before second drain
                        clockNs += 1L
                        -1
                    }
                }
            },
            drain = { drainCalls++ },
            now = { clockNs },
        )

        assertEquals(-1, idx)
        assertEquals(2, dequeueCalls)
        assertEquals(1, drainCalls)
    }

    @Test
    fun acquirePropagatesDecoderExceptionImmediatelyWithoutRetrying() {
        var dequeueCalls = 0
        var drainCalls = 0

        try {
            DecoderInputPump.acquire(
                dequeue = {
                    dequeueCalls++
                    throw IllegalStateException("codec in error state")
                },
                drain = { drainCalls++ },
                now = { 0L },
            )
            fail("Expected IllegalStateException to propagate")
        } catch (expected: IllegalStateException) {
            assertEquals("codec in error state", expected.message)
        }

        assertEquals(1, dequeueCalls)
        assertEquals(0, drainCalls)
    }

    @Test
    fun acquirePropagatesDrainExceptionDuringBackpressure() {
        var dequeueCalls = 0
        var drainCalls = 0

        try {
            DecoderInputPump.acquire(
                dequeue = {
                    dequeueCalls++
                    -1
                },
                drain = {
                    drainCalls++
                    throw IllegalStateException("output drain failed")
                },
                now = { 0L },
            )
            fail("Expected IllegalStateException from drain to propagate")
        } catch (expected: IllegalStateException) {
            assertEquals("output drain failed", expected.message)
        }

        assertEquals(1, dequeueCalls)
        assertEquals(1, drainCalls)
    }

    // --- MirrorSync: sync loss & random-access boundaries ---

    @Test
    fun avcSyncLossRejectsTruncatedAndNonIdrBeforeIdr() {
        assertFalse(MirrorSync.isRandomAccess(byteArrayOf(), hevc = false))
        assertFalse(MirrorSync.isRandomAccess(byteArrayOf(0, 0, 1), hevc = false))
        assertFalse(MirrorSync.isRandomAccess(byteArrayOf(0, 0, 0, 1), hevc = false))

        // Extended zero run (4 zeros + 0x01) followed by IDR (type 5) is valid random access
        val extendedZeroIdr = byteArrayOf(0, 0, 0, 0, 1, 0x65)
        assertTrue(MirrorSync.isRandomAccess(extendedZeroIdr, hevc = false))

        // If a non-IDR slice (type 1) precedes an IDR (type 5), first VCL wins -> false
        val nonIdrThenIdr = byteArrayOf(0, 0, 1, 0x41, 0, 0, 1, 0x65)
        assertFalse(MirrorSync.isRandomAccess(nonIdrThenIdr, hevc = false))

        // AUD (9) + SEI (6) + SPS (7) + PPS (8) + IDR (5) -> true
        val fullAccessUnit = byteArrayOf(
            0, 0, 0, 1, 9,
            0, 0, 0, 1, 6,
            0, 0, 0, 1, 7,
            0, 0, 0, 1, 8,
            0, 0, 0, 1, 5,
        )
        assertTrue(MirrorSync.isRandomAccess(fullAccessUnit, hevc = false))
    }

    @Test
    fun hevcSyncChecksExactIrapRange16To21() {
        assertFalse(MirrorSync.isRandomAccess(byteArrayOf(), hevc = true))
        assertFalse(MirrorSync.isRandomAccess(byteArrayOf(0, 0, 1), hevc = true))

        // Boundary VCL types: 15 (non-IRAP), 16..21 (IRAP), 22 (reserved non-IRAP), 0/1/31 (non-IRAP)
        fun hevcPacket(nalType: Int): ByteArray =
            byteArrayOf(0, 0, 0, 1, ((nalType and 0x3F) shl 1).toByte(), 0x01)

        assertFalse(MirrorSync.isRandomAccess(hevcPacket(0), hevc = true))
        assertFalse(MirrorSync.isRandomAccess(hevcPacket(1), hevc = true))
        assertFalse(MirrorSync.isRandomAccess(hevcPacket(15), hevc = true))
        for (irap in 16..21) {
            assertTrue("Expected HEVC NAL type $irap to be random access", MirrorSync.isRandomAccess(hevcPacket(irap), hevc = true))
        }
        assertFalse(MirrorSync.isRandomAccess(hevcPacket(22), hevc = true))
        assertFalse(MirrorSync.isRandomAccess(hevcPacket(31), hevc = true))

        // VPS (32) + SPS (33) + PPS (34) + PREFIX_SEI (39) without VCL -> false
        val headersOnly = byteArrayOf(
            0, 0, 1, (32 shl 1).toByte(), 1,
            0, 0, 1, (33 shl 1).toByte(), 1,
            0, 0, 1, (34 shl 1).toByte(), 1,
            0, 0, 1, (39 shl 1).toByte(), 1,
        )
        assertFalse(MirrorSync.isRandomAccess(headersOnly, hevc = true))
        assertTrue(MirrorSync.isRandomAccess(headersOnly + hevcPacket(19), hevc = true))
    }

    // --- ProxyConfig & HlsVideoPlayer boundaries ---

    @Test
    fun proxyConfigValidatesHostAndPortBounds() {
        assertFalse(ProxyConfig(socks = false, host = "", port = 8080).valid)
        assertFalse(ProxyConfig(socks = true, host = "   ", port = 1080).valid)
        assertFalse(ProxyConfig(socks = false, host = "127.0.0.1", port = 0).valid)
        assertFalse(ProxyConfig(socks = false, host = "127.0.0.1", port = -1).valid)
        assertFalse(ProxyConfig(socks = false, host = "127.0.0.1", port = 65536).valid)

        assertTrue(ProxyConfig(socks = false, host = "127.0.0.1", port = 1).valid)
        assertTrue(ProxyConfig(socks = true, host = "proxy.local", port = 65535).valid)
    }

    @Test
    fun hlsUrlAndLengthBoundaries() {
        assertTrue(HlsVideoPlayer.isHlsUrl("http://localhost:7000/stream.m3u"))
        assertFalse(HlsVideoPlayer.isHlsUrl("not-a-url"))

        val base = "https://example.com/"
        val exactMax = base + "a".repeat(8192 - base.length)
        val overMax = base + "a".repeat(8193 - base.length)
        assertEquals(exactMax, HlsVideoPlayer.sanitizeVideoUrl(exactMax))
        assertEquals(null, HlsVideoPlayer.sanitizeVideoUrl(overMax))
        // A sender cannot select the receiver's own loopback service.
        assertEquals(null, HlsVideoPlayer.sanitizeVideoUrl("http://[::1]:7000/master.m3u8"))
        val relay = "http://localhost:7000/master.m3u8"
        assertEquals(relay, HlsVideoPlayer.sanitizeVideoUrl(relay, internalHlsProxy = true))
    }
}
