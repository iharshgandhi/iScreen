package io.github.seancheung.airplayer.visualizer

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.*

private const val N = 1024
private const val MASK = N - 1

/** Only the visible listening room subscribes. Never wait for the UI from AudioTrack. */
internal object MusicTap {
    @Volatile var sink: Spectrum? = null
}

internal class Spectrum {
    val signal = Signal()
    private val ring = FloatArray(N)
    private val lock = ReentrantLock()
    private var index = 0
    private var fresh = false
    private val real = FloatArray(N)
    private val imag = FloatArray(N)
    private val window = FloatArray(N) { (.5 - .5 * cos(2 * PI * it / N)).toFloat() }
    private val cosine = FloatArray(N / 2) { cos(2 * PI * it / N).toFloat() }
    private val sine = FloatArray(N / 2) { -sin(2 * PI * it / N).toFloat() }
    // At 44.1 kHz each bin spans 43 Hz. Keep bass bins separate, then group logarithmically.
    private val edges = intArrayOf(1,2,3,4,5,6,7,8,10,12,14,17,20,24,28,33,39,
        46,54,64,75,88,103,121,142,166,195,229,268,314,368,431,512)
    private var averageBass = 0f

    /** Interleaved signed little-endian PCM16 stereo, only bytes accepted by AudioTrack. */
    fun offer(pcm: ByteArray, written: Int) {
        if (written < 4 || !lock.tryLock()) return
        try {
            val end = min(pcm.size, written) and -4
            var i = max(0, end - N * 4)
            while (i < end) {
                val left = (pcm[i].toInt() and 255) + (pcm[i+1].toInt() shl 8)
                val right = (pcm[i+2].toInt() and 255) + (pcm[i+3].toInt() shl 8)
                ring[index] = (left + right) / 65536f
                index = (index + 1) and MASK
                i += 4
            }
            fresh = true
        } finally {
            lock.unlock()
        }
    }

    /** One Hann-windowed FFT per display frame, outside the audio thread and lock. */
    fun update() {
        val received = lock.withLock {
            val received = fresh
            if (received) {
                ring.copyInto(real, 0, index, N)
                ring.copyInto(real, N - index, 0, index)
                fresh = false
            }
            received
        }
        if (received) {
            for (i in signal.wave.indices) signal.wave[i] = real[i * 4]
            for (i in real.indices) real[i] *= window[i]
            imag.fill(0f)
            fft()
        } else {
            for (i in signal.wave.indices) signal.wave[i] *= .72f
        }
        val bands = signal.bands
        for (i in bands.indices) {
            var peak = 0f
            if (received) for (k in edges[i] until edges[i+1]) {
                peak = max(peak, real[k] * real[k] + imag[k] * imag[k])
            }
            val level = (ln(1f + sqrt(peak) * .7f) / 4.5f).coerceIn(0f, 1f)
            bands[i] = max(level, bands[i] * .79f)
        }
        signal.bass = strongest(0, 5)
        signal.mid = strongest(5, 19)
        signal.treble = strongest(19, 32)
        signal.beat = max(signal.beat * .72f, ((signal.bass - averageBass) * 2.8f).coerceIn(0f, 1f))
        averageBass += (signal.bass - averageBass) * .12f
    }

    private fun strongest(from: Int, end: Int): Float {
        var result = 0f
        for (i in from until end) result = max(result, signal.bands[i])
        return result
    }

    private fun fft() {
        for (i in 0 until N) {
            val j = Integer.reverse(i) ushr (32 - 10)
            if (i < j) {
                val tmp = real[i]
                real[i] = real[j]
                real[j] = tmp
            }
        }
        var half = 1
        while (half < N) {
            val stride = N / (half * 2)
            for (base in 0 until N step (half * 2)) {
                for (k in 0 until half) {
                    val a = base + k
                    val b = a + half
                    val c = cosine[k * stride]
                    val s = sine[k * stride]
                    val x = c * real[b] - s * imag[b]
                    val y = s * real[b] + c * imag[b]
                    real[b] = real[a] - x
                    imag[b] = imag[a] - y
                    real[a] += x
                    imag[a] += y
                }
            }
            half *= 2
        }
    }
}
