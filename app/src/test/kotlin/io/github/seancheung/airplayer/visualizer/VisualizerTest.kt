package io.github.seancheung.airplayer.visualizer

import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.util.zip.*
import kotlin.math.*

class VisualizerTest {
    private fun tone(bin: Int, left: Boolean = true, right: Boolean = true): ByteArray {
        val data = ByteArray(4096)
        for (i in 0 until 1024) {
            val sample = (28000 * sin(2 * PI * bin * i / 1024)).toInt()
            for (channel in 0..1) {
                if (channel == 0 && !left || channel == 1 && !right) continue
                data[4 * i + channel * 2] = sample.toByte()
                data[4 * i + channel * 2 + 1] = (sample shr 8).toByte()
            }
        }
        return data
    }

    @Test fun separatesBassMiddleAndTrebleForBothAudioChannels() {
        for (left in listOf(true, false)) for ((index, bin) in listOf(2, 22, 230).withIndex()) {
            val a = Spectrum()
            val pcm = tone(bin, left, !left)
            a.offer(pcm, pcm.size)
            a.update()
            with(a.signal) {
                val energy = listOf(bass, mid, treble)
                assertTrue(energy[index] > .75f)
                assertTrue(energy.filterIndexed { i, _ -> i != index }.all { it < .02f })
                assertTrue(wave.min() < -.4f && wave.max() > .4f)
            }
        }
    }

    @Test fun onlyCompletedFramesEnterWindowAndPeaksDecayWhenInputStops() {
        val a = Spectrum()
        val pcm = tone(3)
        for (n in -1..3) a.offer(pcm, n)
        a.update()
        assertTrue(a.signal.bands.all { it == 0f })
        a.offer(pcm + ByteArray(4096), pcm.size)
        a.update()
        assertTrue(a.signal.beat > .9f)
        repeat(40) { a.update() }
        assertTrue(a.signal.bands.all { it < .001f })
        assertTrue(a.signal.beat < .001f)
    }

    @Test fun rollingWindowMatchesSingleWriteEvenAtWraparound() {
        val split = Spectrum()
        val whole = Spectrum()
        val bytes = tone(2) + tone(190)
        for (chunk in bytes.asList().chunked(352)) split.offer(chunk.toByteArray(), chunk.size)
        whole.offer(bytes, bytes.size)
        split.update()
        whole.update()
        assertArrayEquals(whole.signal.wave, split.signal.wave, 0f)
        assertArrayEquals(whole.signal.bands, split.signal.bands, 0f)
    }

    @Test fun everyOffsetVisitsEveryPatternBeforeRepeating() {
        assertEquals(100, (0..99).map(Patterns::name).toSet().size)
        for (offset in 0..99) {
            val cycle = (0L..99L).map { Patterns.select(it, offset) }
            assertEquals((0..99).toSet(), cycle.toSet())
            assertEquals(cycle.first(), Patterns.select(100, offset))
        }
    }

    @Test fun changingVolumeDoesNotRescaleTheEntireAnimationTimeline() {
        val signal = Signal()
        signal.bass = .5f
        signal.advance(3600f)
        val before = signal.bassTime
        signal.bass = 1f
        signal.advance(.04f)
        assertEquals(.04f, signal.bassTime - before, .001f)
    }

    @Test fun fullScaleAndLongSessionsStayInBounds() {
        val plot = Preview()
        val full = Signal().apply {
            bass = 1f
            mid = 1f
            treble = 1f
            beat = 1f
            bands.fill(1f)
            for (i in wave.indices) wave[i] = if (i % 2 == 0) -1f else 1f
        }
        for (id in 0..99) for (seconds in listOf(0f, .04f, 30f, 3600f, 14400f)) {
            full.advance(.04f)
            plot.frame(id, seconds, full)
        }
    }

    @Test fun everySceneRendersMovesAndRespondsToMusic() {
        val sheet = IntArray(1920 * 1080)
        val plot = Preview()
        val hashes = mutableSetOf<Int>()
        val errors = mutableListOf<String>()
        val active = Signal().apply {
            bass = .81f
            mid = .56f
            treble = .47f
            beat = .63f
            advance(4f)
            for (i in bands.indices) bands[i] = .15f + .75f * abs(cos(i * .41f))
            for (i in wave.indices) wave[i] = .8f * sin(i * .17f)
        }
        for (id in 0..99) {
            val tag = "$id ${Patterns.name(id)}"
            // Start from the same state and give the waterfall and scope history time to fill.
            fun sample(signal: Signal): Int {
                if (id < 25) repeat(18) { plot.frame(id, it * .05f, signal) }
                return plot.frame(id, 4f, signal)
            }
            val quiet = sample(Signal())
            val live = sample(active)
            if (quiet == live) errors.add("$tag ignores music")
            val moved = plot.frame(id, 6f, active)
            if (live == moved) errors.add("$tag static")
            if (!hashes.add(moved)) errors.add("$tag duplicate")
            if (plot.pixels.count { it and 0xffffff != 0 } < 30) errors.add("$tag blank")
            for (y in 0 until 108) plot.pixels.copyInto(sheet, (id / 10 * 108 + y) * 1920 + id % 10 * 192, y * 192, y * 192 + 192)
        }
        val file = File("build/reports/phosphor.png")
        file.parentFile.mkdirs()
        savePng(file, sheet)
        assertTrue(errors.joinToString(), errors.isEmpty())
    }

    // Android's unit test classpath has no AWT. Render small geometry samples without a device.
    private class Preview : Plot {
        val pixels = IntArray(192 * 108)
        private var calls = 0
        private var vertices = 0
        private val path = FloatArray(20000)
        private var used = 0

        fun frame(id: Int, t: Float, s: Signal): Int {
            calls = 0
            vertices = 0
            pixels.fill(0)
            Patterns.draw(this, id, t, s)
            check(calls in 1..1500 && vertices <= 6000) { "$id costs $calls draws and $vertices vertices" }
            return pixels.contentHashCode()
        }

        override fun ink(hue: Float, alpha: Float, saturation: Float): Int {
            check(hue.isFinite() && alpha.isFinite() && saturation.isFinite())
            val h = ((hue % 360f) + 360f) % 360f / 60f
            fun channel(n: Int): Int {
                val k = (n + h) % 6
                val v = 1 - saturation.coerceIn(0f, 1f) * min(k, 4 - k).coerceIn(0f, 1f)
                return (v * alpha.coerceIn(0f, 1f) * 255).roundToInt()
            }
            return (channel(5) shl 16) or (channel(3) shl 8) or channel(1)
        }

        override fun begin(x: Float, y: Float) {
            used = 0
            to(x, y)
        }

        override fun to(x: Float, y: Float) {
            check(x.isFinite() && y.isFinite())
            vertices++
            path[used++] = x
            path[used++] = y
        }

        override fun stroke(color: Int, width: Float) {
            calls++
            for (i in 2 until used step 2) segment(path[i-2], path[i-1], path[i], path[i+1], color)
        }

        private fun segment(x: Float, y: Float, x2: Float, y2: Float, color: Int) {
            val n = ceil(max(abs(x2 - x), abs(y2 - y)) / 5f).toInt().coerceIn(1, 1500)
            for (i in 0..n) {
                val a = ((x + (x2 - x) * i / n) / 5).toInt()
                val b = ((y + (y2 - y) * i / n) / 5).toInt()
                if (a in 0..191 && b in 0..107) pixels[b * 192 + a] = color
            }
        }

        override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
            begin(x1, y1)
            to(x2, y2)
            stroke(color, width)
        }

        override fun circle(x: Float, y: Float, radius: Float, color: Int, width: Float) {
            check(x.isFinite() && y.isFinite() && radius >= 0f && radius.isFinite())
            calls++
            if (radius < 4f) return segment(x, y, x, y, color)
            val n = (radius / 4).toInt().coerceIn(1, 240)
            for (i in -n..n) {
                val d = radius * i / n
                val dx = sqrt(max(0f, radius * radius - d * d))
                segment(x - dx, y + d, if (width == 0f) x + dx else x - dx, y + d, color)
                if (width > 0f) segment(x + dx, y + d, x + dx, y + d, color)
            }
        }

        override fun rect(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
            check(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite())
            calls++
            for (y in max(0, (top/5).toInt())..min(107, (bottom/5).toInt())) {
                segment(left, y * 5f, right, y * 5f, color)
            }
        }
    }

    private fun savePng(file: File, pixels: IntArray) {
        DataOutputStream(file.outputStream().buffered()).use { out ->
            fun chunk(type: String, data: ByteArray) {
                val name = type.toByteArray()
                out.writeInt(data.size)
                out.write(name)
                out.write(data)
                out.writeInt(CRC32().apply { update(name); update(data) }.value.toInt())
            }
            out.writeLong(0x89504e470d0a1a0aUL.toLong())
            val header = java.nio.ByteBuffer.allocate(13).putInt(1920).putInt(1080).put(8).put(2)
            chunk("IHDR", header.array())
            val compressed = ByteArrayOutputStream()
            DeflaterOutputStream(compressed).use { stream ->
                val row = ByteArray(1 + 1920 * 3)
                for (y in 0 until 1080) {
                    for (x in 0 until 1920) {
                        val c = pixels[y * 1920 + x]
                        for (j in 0..2) row[1 + x * 3 + j] = (c ushr (16 - 8 * j)).toByte()
                    }
                    stream.write(row)
                }
            }
            chunk("IDAT", compressed.toByteArray())
            chunk("IEND", byteArrayOf())
        }
    }
}
