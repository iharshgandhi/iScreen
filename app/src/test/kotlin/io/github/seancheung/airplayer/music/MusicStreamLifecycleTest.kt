package io.github.seancheung.airplayer.music

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicStreamLifecycleTest {

    private class FakeSink(private val onPlay: (ByteArray) -> Unit = {}) : MusicSink {
        val closeCount = AtomicInteger()

        override fun play(alac: ByteArray) = onPlay(alac)

        override fun volume(db: Float) = Unit

        override fun close() {
            closeCount.incrementAndGet()
        }
    }

    @Test
    fun ordinaryCloseDoesNotReportFailureAndClosesSinkOnce() {
        val sink = FakeSink()
        val failures = Collections.synchronizedList(mutableListOf<Exception>())
        DatagramSocket(0, InetAddress.getLoopbackAddress()).use { peerTiming ->
            val stream = MusicStream(InetAddress.getLoopbackAddress(), sink) { failures.add(it) }
            stream.startClock(peerTiming.localPort)
            stream.close()
            stream.close()
        }
        assertTrue(failures.isEmpty())
        assertEquals(1, sink.closeCount.get())
    }

    @Test
    fun receivedAudioCanReachTheSinkAndASinkFailureIsReportedOnce() {
        val received = AtomicReference<ByteArray>()
        val failure = AtomicReference<Exception>()
        val failureCount = AtomicInteger()
        val reported = CountDownLatch(1)
        val payload = byteArrayOf(10, 20, 30, 40)
        val sink = FakeSink {
            received.set(it)
            throw IOException("Test sink failure")
        }
        val loopback = InetAddress.getLoopbackAddress()
        DatagramSocket(0, loopback).use { sender ->
            val key = ByteArray(32)
            MusicStream(loopback, sink) { error ->
                failure.set(error)
                failureCount.incrementAndGet()
                reported.countDown()
            }.use { stream ->
                stream.startAudio(key, sender.localPort, sender.localPort)
                val rtp = ByteBuffer.allocate(12).put(0x80.toByte()).put(96.toByte())
                    .putShort(1).putInt(352).putInt(1).array()
                val suffix = ByteArray(8)
                val encrypted = crypt(Cipher.ENCRYPT_MODE, key, ByteArray(4) + suffix,
                    rtp.copyOfRange(4, 12), payload)
                val packet = rtp + encrypted + suffix
                sender.send(DatagramPacket(packet, packet.size, loopback, stream.data.localPort))
                assertTrue("Expected the worker to report the sink failure", reported.await(5, TimeUnit.SECONDS))
            }
        }
        assertArrayEquals(payload, received.get())
        assertTrue(failure.get() is IOException)
        assertEquals(1, failureCount.get())
        assertEquals(1, sink.closeCount.get())
    }
}
