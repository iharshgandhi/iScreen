package io.github.seancheung.airplayer.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DecoderInputPumpTest {

    @Test
    fun returnsImmediatelyWhenFirstDequeueSucceeds() {
        val timeouts = mutableListOf<Long>()
        var drainCount = 0

        val index = DecoderInputPump.acquire(
            dequeue = { timeoutUs ->
                timeouts += timeoutUs
                2
            },
            drain = { drainCount++ },
            now = { 1_000L },
        )

        assertEquals(2, index)
        assertEquals(listOf(5_000L), timeouts)
        assertEquals(0, drainCount)
    }

    @Test
    fun recoversAfterDrainBetweenAttempts() {
        val events = mutableListOf<String>()
        var clockNs = 10_000_000L
        var attempt = 0

        val index = DecoderInputPump.acquire(
            dequeue = { timeoutUs ->
                events += "dequeue:$timeoutUs"
                clockNs += 5_000_000L
                if (++attempt < 4) -1 else 7
            },
            drain = { events += "drain" },
            now = { clockNs },
        )

        assertEquals(7, index)
        assertEquals(
            listOf(
                "dequeue:5000",
                "drain",
                "dequeue:5000",
                "drain",
                "dequeue:5000",
                "drain",
                "dequeue:5000",
            ),
            events,
        )
    }

    @Test
    fun stopsOnAttemptLimitWhenClockDoesNotAdvance() {
        var dequeueCount = 0
        var drainCount = 0
        val timeouts = mutableSetOf<Long>()

        val index = DecoderInputPump.acquire(
            dequeue = { timeoutUs ->
                dequeueCount++
                timeouts += timeoutUs
                -1
            },
            drain = { drainCount++ },
            now = { 0L },
        )

        assertEquals(-1, index)
        assertEquals(DecoderInputPump.MAX_ATTEMPTS, dequeueCount)
        assertEquals(DecoderInputPump.MAX_ATTEMPTS - 1, drainCount)
        assertEquals(setOf(5_000L), timeouts)
    }

    @Test
    fun stopsOnMonotonicTimeCapBeforeAttemptLimit() {
        var clockNs = 0L
        var dequeueCount = 0
        var drainCount = 0

        val index = DecoderInputPump.acquire(
            dequeue = {
                dequeueCount++
                clockNs += 100_000_000L // 100ms per dequeue
                -1
            },
            drain = { drainCount++ },
            now = { clockNs },
        )

        assertEquals(-1, index)
        assertEquals(3, dequeueCount)
        assertEquals(2, drainCount)
        assertTrue(dequeueCount < DecoderInputPump.MAX_ATTEMPTS)
    }

    @Test
    fun stopsAfterDrainWhenDrainExhaustsTimeCap() {
        var clockNs = 0L
        var dequeueCount = 0
        var drainCount = 0

        val index = DecoderInputPump.acquire(
            dequeue = {
                dequeueCount++
                clockNs += 50_000_000L // 50ms
                -1
            },
            drain = {
                drainCount++
                clockNs += 200_000_000L // pushes elapsed to 250ms
            },
            now = { clockNs },
        )

        assertEquals(-1, index)
        assertEquals(1, dequeueCount)
        assertEquals(1, drainCount)
    }
}
