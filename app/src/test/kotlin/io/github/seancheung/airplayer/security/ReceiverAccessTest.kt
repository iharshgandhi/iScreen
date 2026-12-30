package io.github.seancheung.airplayer.security

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiverAccessTest {

    @Test
    fun requestPromptsAndAllowsWhenApprovedThenStaysGrantedUntilClose() {
        val gate = AccessGate(timeoutMs = 2_000L)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val result = executor.submit<Boolean> { gate.request("Living Room iPhone", 10L) }
            val prompt = awaitPrompt(gate)
            assertEquals("Living Room iPhone", prompt.peer)

            gate.respond(prompt.id, allow = true)

            assertTrue(result.get(2, TimeUnit.SECONDS))
            assertNull(gate.pending.value)

            // Same active connection stays granted without prompting again.
            assertTrue(gate.request("Living Room iPhone", 10L))
            assertNull(gate.pending.value)

            // Explicit close releases the grant; a new connection from the same peer must prompt again.
            gate.close(10L)
            val second = executor.submit<Boolean> { gate.request("Living Room iPhone", 11L) }
            val secondPrompt = awaitPrompt(gate)
            assertNotEquals(prompt.id, secondPrompt.id)
            gate.respond(secondPrompt.id, allow = false)
            assertFalse(second.get(2, TimeUnit.SECONDS))
            assertNull(gate.pending.value)
        } finally {
            gate.cancelAll()
            executor.shutdownNow()
        }
    }

    @Test
    fun deniedOrTimedOutConnectionDoesNotRepromptUntilClosed() {
        val gate = AccessGate(timeoutMs = 300L)
        val executor = Executors.newSingleThreadExecutor()
        try {
            // Timed out prompt fails closed.
            val timedOut = executor.submit<Boolean> { gate.request("192.168.1.50", 20L) }
            val prompt = awaitPrompt(gate)
            assertFalse(timedOut.get(2, TimeUnit.SECONDS))
            assertNull(gate.pending.value)

            // Late allow after timeout is ignored.
            gate.respond(prompt.id, allow = true)
            assertFalse(gate.request("192.168.1.50", 20L))
            assertNull(gate.pending.value)

            // Closing releases the denial record so a subsequent session prompts again.
            gate.close(20L)
            val retry = executor.submit<Boolean> { gate.request("192.168.1.50", 20L) }
            val retryPrompt = awaitPrompt(gate)
            gate.respond(retryPrompt.id, allow = true)
            assertTrue(retry.get(2, TimeUnit.SECONDS))
        } finally {
            gate.cancelAll()
            executor.shutdownNow()
        }
    }

    @Test
    fun allowAnyoneSkipsPromptWhenPinNotRequired() {
        val allowAnyone = AtomicBoolean(true)
        val gate = AccessGate(timeoutMs = 2_000L, allowAnyoneProvider = { allowAnyone.get() })

        assertTrue(gate.request("Guest iPad", 1L))
        assertTrue(gate.request("Guest iPad", -1L))
        assertNull(gate.pending.value)

        // Turning allow_anyone back off immediately asks on new connections.
        allowAnyone.set(false)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val result = executor.submit<Boolean> { gate.request("Guest iPad", 2L) }
            val prompt = awaitPrompt(gate)
            gate.respond(prompt.id, allow = false)
            assertFalse(result.get(2, TimeUnit.SECONDS))
        } finally {
            gate.cancelAll()
            executor.shutdownNow()
        }
    }

    @Test
    fun requirePinSkipsOnlyNativeConnectionsAndFailsClosedForMusic() {
        val allowAnyoneCalls = AtomicInteger(0)
        val gate = AccessGate(
            timeoutMs = 2_000L,
            allowAnyoneProvider = {
                allowAnyoneCalls.incrementAndGet()
                true
            },
        )
        gate.configure(requirePin = true)

        assertTrue(gate.request("Native Peer", 0L))
        assertTrue(gate.request("Native Peer", 42L))
        assertFalse(gate.request("Music Peer", -1L))
        assertFalse(gate.request("Music Peer", -99L))
        assertEquals(0, allowAnyoneCalls.get())
        assertNull(gate.pending.value)
    }

    @Test
    fun switchingRequirePinCancelsActivePromptAndClearsGrants() {
        val gate = AccessGate(timeoutMs = 2_000L)
        val executor = Executors.newSingleThreadExecutor()
        try {
            // Establish a grant while PIN mode is off.
            val first = executor.submit<Boolean> { gate.request("Peer A", 10L) }
            gate.respond(awaitPrompt(gate).id, allow = true)
            assertTrue(first.get(2, TimeUnit.SECONDS))

            // Start another prompt, then enable PIN mode.
            val second = executor.submit<Boolean> { gate.request("Peer B", -1L) }
            awaitPrompt(gate)
            gate.configure(requirePin = true)

            assertFalse(second.get(2, TimeUnit.SECONDS))
            assertNull(gate.pending.value)

            // Switching PIN mode back off must NOT resurrect the prior grant for connection 10.
            gate.configure(requirePin = false)
            val third = executor.submit<Boolean> { gate.request("Peer A", 10L) }
            val thirdPrompt = awaitPrompt(gate)
            gate.respond(thirdPrompt.id, allow = false)
            assertFalse(third.get(2, TimeUnit.SECONDS))
        } finally {
            gate.cancelAll()
            executor.shutdownNow()
        }
    }

    @Test
    fun concurrentRequestFailsClosedWithoutReplacingActivePrompt() {
        val gate = AccessGate(timeoutMs = 2_000L)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val first = executor.submit<Boolean> { gate.request("First Phone", 100L) }
            val firstPrompt = awaitPrompt(gate)
            assertEquals("First Phone", firstPrompt.peer)

            val second = executor.submit<Boolean> { gate.request("Second Phone", 101L) }
            assertFalse(second.get(1, TimeUnit.SECONDS))

            // Active prompt must remain untouched.
            assertEquals(firstPrompt, gate.pending.value)

            gate.respond(firstPrompt.id, allow = true)
            assertTrue(first.get(2, TimeUnit.SECONDS))
            assertNull(gate.pending.value)
        } finally {
            gate.cancelAll()
            executor.shutdownNow()
        }
    }

    @Test
    fun staleAndDuplicateResponsesAreIgnored() {
        val gate = AccessGate(timeoutMs = 2_000L)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val first = executor.submit<Boolean> { gate.request("Phone", 1L) }
            val prompt = awaitPrompt(gate)

            // Wrong prompt ID must not resolve or clear the active prompt.
            gate.respond(prompt.id + 99L, allow = true)
            assertEquals(prompt, gate.pending.value)

            gate.respond(prompt.id, allow = false)
            // Duplicate response cannot flip denial into allow.
            gate.respond(prompt.id, allow = true)

            assertFalse(first.get(2, TimeUnit.SECONDS))
            assertNull(gate.pending.value)
            assertFalse(gate.request("Phone", 1L))
        } finally {
            gate.cancelAll()
            executor.shutdownNow()
        }
    }

    @Test
    fun closeAndCancelAllUnblockPendingRequestsAndClearState() {
        val gate = AccessGate(timeoutMs = 5_000L)
        val executor = Executors.newSingleThreadExecutor()
        try {
            // Close on the waiting connection cancels its prompt immediately.
            val closedFuture = executor.submit<Boolean> { gate.request("Peer", -5L) }
            awaitPrompt(gate)
            gate.close(-5L)
            assertFalse(closedFuture.get(1, TimeUnit.SECONDS))
            assertNull(gate.pending.value)

            // Establish a grant on conn 1, then open a prompt on conn 2, then cancelAll.
            val grantedFuture = executor.submit<Boolean> { gate.request("Peer 1", 1L) }
            gate.respond(awaitPrompt(gate).id, allow = true)
            assertTrue(grantedFuture.get(1, TimeUnit.SECONDS))

            val waitingFuture = executor.submit<Boolean> { gate.request("Peer 2", 2L) }
            awaitPrompt(gate)
            gate.cancelAll()
            assertFalse(waitingFuture.get(1, TimeUnit.SECONDS))
            assertNull(gate.pending.value)

            // Grant on conn 1 was cleared by cancelAll.
            val recheck = executor.submit<Boolean> { gate.request("Peer 1", 1L) }
            val recheckPrompt = awaitPrompt(gate)
            gate.respond(recheckPrompt.id, allow = false)
            assertFalse(recheck.get(1, TimeUnit.SECONDS))
        } finally {
            gate.cancelAll()
            executor.shutdownNow()
        }
    }

    @Test
    fun mainThreadFailsClosedWithoutBlockingOrReadingPrefs() {
        val prefsRead = AtomicBoolean(false)
        val gate = AccessGate(
            timeoutMs = 5_000L,
            allowAnyoneProvider = {
                prefsRead.set(true)
                true
            },
            isMainThread = { true },
        )

        assertFalse(gate.request("Peer", 1L))
        assertFalse(prefsRead.get())
        assertNull(gate.pending.value)
    }

    @Test
    fun interruptedWaiterFailsClosedAndPreservesInterruptFlag() {
        val gate = AccessGate(timeoutMs = 5_000L)
        val result = AtomicReference<Boolean?>(null)
        val interruptedAfter = AtomicBoolean(false)
        val done = CountDownLatch(1)

        val worker = Thread {
            result.set(gate.request("Peer", 77L))
            interruptedAfter.set(Thread.currentThread().isInterrupted)
            done.countDown()
        }.apply { start() }

        awaitPrompt(gate)
        worker.interrupt()
        assertTrue(done.await(2, TimeUnit.SECONDS))
        assertEquals(false, result.get())
        assertTrue(interruptedAfter.get())
        assertNull(gate.pending.value)
    }

    @Test
    fun zeroTimeoutAndPeerSanitizationBehaveSafely() {
        val zeroGate = AccessGate(timeoutMs = 0L)
        assertFalse(zeroGate.request("Peer", 1L))
        assertNull(zeroGate.pending.value)

        assertEquals("Unknown device", AccessGate.sanitizePeer(""))
        assertEquals("Unknown device", AccessGate.sanitizePeer("  \r\n\t  "))
        assertEquals("iPhone Living Room", AccessGate.sanitizePeer("  iPhone\r\n\tLiving   Room  "))
        val truncated = AccessGate.sanitizePeer("x".repeat(500))
        assertEquals(AccessGate.MAX_PEER_LENGTH, truncated.length)
    }

    @Test
    fun receiverAccessSingletonContractsAndJvmSafety() {
        try {
            assertEquals("allow_anyone", ReceiverAccess.PREF_ALLOW_ANYONE)
            ReceiverAccess.cancelAll()
            assertNull(ReceiverAccess.pending.value)
            ReceiverAccess.respond(999L, allow = true)
            ReceiverAccess.close(-1L)
            assertNull(ReceiverAccess.pending.value)
        } finally {
            ReceiverAccess.cancelAll()
        }
    }

    private fun awaitPrompt(gate: AccessGate): AccessPrompt {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (System.nanoTime() < deadline) {
            gate.pending.value?.let { return it }
            Thread.sleep(5)
        }
        val prompt = gate.pending.value
        assertNotNull("Timed out waiting for AccessPrompt", prompt)
        return prompt!!
    }
}
