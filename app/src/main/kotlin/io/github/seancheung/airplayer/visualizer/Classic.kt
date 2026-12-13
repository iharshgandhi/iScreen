package io.github.seancheung.airplayer.visualizer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal object Classic {
    private const val W = 960f
    private const val H = 540f
    private const val CX = 480f
    private const val CY = 270f
    private const val TWO_PI = (PI * 2.0).toFloat()
    private const val HALF_PI = (PI * 0.5).toFloat()

    // Pre-allocated persistent state (zero per-frame allocations)
    private val smoothBands = FloatArray(32)
    private val peakLeft = FloatArray(32)
    private val peakRight = FloatArray(32)

    private const val WF_ROWS = 16
    private const val WF_COLS = 24
    private val waterfallBuf = FloatArray(WF_ROWS * WF_COLS)
    private var wfHead = 0
    private var wfAccum = 0f

    private const val RIBBON_ROWS = 12
    private const val RIBBON_PTS = 64
    private val ribbonBuf = FloatArray(RIBBON_ROWS * RIBBON_PTS)
    private var ribbonHead = 0
    private var ribbonAccum = 0f

    private var lastT = -1f
    private var lastIndex = -1

    val names: List<String> = listOf(
        // Family 1: Segmented green-amber-red classic stereo spectrum with peak caps (0..4)
        "Twin Tower 1996",
        "Mirror Horizon EQ",
        "Arc Rack Analyzer",
        "Perspective Stage Bars",
        "Spiral Staircase Spectrum",
        // Family 2: Reflected LED EQ (5..9)
        "Glass Floor 32",
        "Neon Waterline",
        "Diamond Prism EQ",
        "Staggered Cascade LED",
        "Orbital Ring Reflector",
        // Family 3: Scrolling oscilloscope ribbons (10..14)
        "Silk Tape Cascade",
        "Helix Wave Loom",
        "Canyon Echo Trace",
        "Vortex Scroll Ribbon",
        "Dual CRT Phosphor",
        // Family 4: Dot matrix waterfall (15..19)
        "Amber Phosphor Matrix",
        "Isometric Pegboard",
        "Radial Sonar Waterfall",
        "Twin Curtain Rain",
        "Hex Warp Matrix",
        // Family 5: Stereo vector scopes (20..24)
        "Classic Goniometer",
        "Lissajous Rose Lattice",
        "Quad Vector Kaleidoscope",
        "Tunnel Vector Scope",
        "Polar Phase Starburst"
    )

    fun draw(p: Plot, index: Int, t: Float, s: Signal) {
        val dt = updateState(index, t, s)
        when (((index % 25) + 25) % 25) {
            0 -> drawTwinTower(p, t, s)
            1 -> drawMirrorHorizon(p, t, s)
            2 -> drawArcRack(p, t, s)
            3 -> drawPerspectiveStage(p, t, s)
            4 -> drawSpiralStaircase(p, t, s)
            5 -> drawGlassFloor(p, t, s)
            6 -> drawNeonWaterline(p, t, s)
            7 -> drawDiamondPrism(p, t, s)
            8 -> drawStaggeredCascade(p, t, s)
            9 -> drawOrbitalRing(p, t, s)
            10 -> drawSilkTapeCascade(p, t, s)
            11 -> drawHelixWaveLoom(p, t, s)
            12 -> drawCanyonEchoTrace(p, t, s)
            13 -> drawVortexScrollRibbon(p, t, s)
            14 -> drawDualCrtPhosphor(p, t, s)
            15 -> drawAmberPhosphorMatrix(p, t, s, dt)
            16 -> drawIsometricPegboard(p, t, s)
            17 -> drawRadialSonarWaterfall(p, t, s)
            18 -> drawTwinCurtainRain(p, t, s)
            19 -> drawHexWarpMatrix(p, t, s)
            20 -> drawClassicGoniometer(p, t, s)
            21 -> drawLissajousRose(p, t, s)
            22 -> drawQuadKaleidoscope(p, t, s)
            23 -> drawTunnelVectorScope(p, t, s)
            24 -> drawPolarPhaseStarburst(p, t, s)
        }
    }

    private fun updateState(index: Int, t: Float, s: Signal): Float {
        val rawDt = if (lastT < 0f || t < lastT || t - lastT > 0.25f) 1f / 60f else (t - lastT)
        val dt = rawDt.coerceIn(0.001f, 0.1f)
        lastT = t

        if (index != lastIndex || t <= 0f) {
            smoothBands.fill(0f)
            waterfallBuf.fill(0f)
            ribbonBuf.fill(0f)
            wfAccum = .042f
            ribbonAccum = .033f
            lastIndex = index
            for (i in 0 until 32) {
                peakLeft[i] = 0.15f
                peakRight[i] = 0.15f
            }
        }

        val energy = (s.bass + s.mid + s.treble).coerceIn(0f, 3f)
        val idleMix = (1f - (energy * 3.5f).coerceIn(0f, 1f))
        val smoothRate = (1f - expDecay(dt, 14f)).coerceIn(0.15f, 0.85f)
        val peakDrop = dt * 0.42f

        for (i in 0 until 32) {
            val idleVal = 0.18f + 0.16f * sin(t * 2.1f + i * 0.35f) + 0.08f * cos(t * 3.7f - i * 0.22f)
            val liveVal = s.bands[i].coerceIn(0f, 1f)
            val target = liveVal * (1f - idleMix) + idleVal.coerceIn(0.04f, 0.75f) * idleMix
            smoothBands[i] = smoothBands[i] + (target - smoothBands[i]) * smoothRate

            val stereoBias = s.wave[(i * 7) and 255] * 0.14f
            val lVal = (smoothBands[i] + stereoBias).coerceIn(0f, 1f)
            val rVal = (smoothBands[i] - stereoBias).coerceIn(0f, 1f)

            peakLeft[i] = if (lVal >= peakLeft[i]) lVal else max(0f, peakLeft[i] - peakDrop)
            peakRight[i] = if (rVal >= peakRight[i]) rVal else max(0f, peakRight[i] - peakDrop)
        }

        // Advance waterfall ring buffer at ~24 Hz
        wfAccum += dt
        if (wfAccum >= 0.042f) {
            wfAccum %= 0.042f
            wfHead = (wfHead - 1 + WF_ROWS) % WF_ROWS
            val base = wfHead * WF_COLS
            for (c in 0 until WF_COLS) {
                val bIdx = (c * 31) / (WF_COLS - 1)
                waterfallBuf[base + c] = smoothBands[bIdx]
            }
        }

        // Advance ribbon ring buffer at ~30 Hz
        ribbonAccum += dt
        if (ribbonAccum >= 0.033f) {
            ribbonAccum %= 0.033f
            ribbonHead = (ribbonHead - 1 + RIBBON_ROWS) % RIBBON_ROWS
            val base = ribbonHead * RIBBON_PTS
            for (i in 0 until RIBBON_PTS) {
                ribbonBuf[base + i] = sampleWave(s, (i * 4) and 255, t, idleMix)
            }
        }

        return dt
    }

    private fun expDecay(dt: Float, rate: Float): Float {
        // Fast rational approximation for exp(-rate * dt)
        val x = rate * dt
        return 1f / (1f + x + 0.48f * x * x)
    }

    private fun idleBlend(s: Signal): Float {
        val energy = s.bass + s.mid + s.treble
        return 1f - (energy * 3.5f).coerceIn(0f, 1f)
    }

    private fun sampleWave(s: Signal, idx: Int, t: Float, idleMix: Float): Float {
        val i = idx and 255
        val live = s.wave[i].coerceIn(-1f, 1f)
        val phase = i * (TWO_PI / 256f)
        val idle = 0.42f * sin(phase * 2f + t * 2.4f) +
            0.22f * cos(phase * 5f - t * 3.1f) +
            0.12f * sin(phase * 9f + t * 4.5f)
        return live * (1f - idleMix) + idle * idleMix
    }

    private fun leftBand(i: Int, s: Signal): Float {
        val w = s.wave[(i * 8) and 255] * 0.14f
        return (smoothBands[i and 31] + w).coerceIn(0f, 1f)
    }

    private fun rightBand(i: Int, s: Signal): Float {
        val w = s.wave[(255 - i * 8) and 255] * 0.14f
        return (smoothBands[i and 31] + w).coerceIn(0f, 1f)
    }

    private fun classicSegHue(frac: Float): Float {
        // 0..0.55 green (125), 0.55..0.82 amber (42), 0.82..1.0 red (4)
        return when {
            frac < 0.55f -> 125f - frac * 30f
            frac < 0.82f -> 50f - (frac - 0.55f) * 80f
            else -> 12f - (frac - 0.82f) * 50f
        }
    }

    // =========================================================================
    // FAMILY 1: Segmented green-amber-red classic stereo spectrum with peak caps
    // =========================================================================

    // 0: Twin Tower 1996
    private fun drawTwinTower(p: Plot, t: Float, s: Signal) {
        val bands = 16
        val segs = 12
        val baseY = 478f
        val topY = 66f
        val totalH = baseY - topY
        val segStep = totalH / segs
        val segH = segStep * 0.72f
        val colW = 24f
        val gap = 3f
        val drift = sin(t * 0.9f) * 4f

        // Center stereo divider & base rails
        val railCol = p.ink(195f + s.treble * 30f, 0.35f, 0.5f)
        p.line(CX, topY - 12f, CX, baseY + 12f, railCol, 2f)
        p.line(36f, baseY + 8f, W - 36f, baseY + 8f, p.ink(130f, 0.4f + s.beat * 0.35f, 0.7f), 2.5f)

        for (b in 0 until bands) {
            val bIdx = b * 2
            val lVal = leftBand(bIdx, s)
            val rVal = rightBand(bIdx, s)
            val lx = 44f + b * (colW + gap)
            val rx = CX + 14f + b * (colW + gap)

            val lActive = (lVal * segs).toInt().coerceIn(0, segs)
            val rActive = (rVal * segs).toInt().coerceIn(0, segs)

            for (k in 0 until lActive) {
                val frac = (k + 0.5f) / segs
                val y2 = baseY - k * segStep + drift * (1f - frac) * 0.3f
                val y1 = y2 - segH
                p.rect(lx, y1, lx + colW, y2, p.ink(classicSegHue(frac), 0.9f, 0.9f))
            }
            for (k in 0 until rActive) {
                val frac = (k + 0.5f) / segs
                val y2 = baseY - k * segStep - drift * (1f - frac) * 0.3f
                val y1 = y2 - segH
                p.rect(rx, y1, rx + colW, y2, p.ink(classicSegHue(frac), 0.9f, 0.9f))
            }

            // Peak caps
            val lpY = baseY - peakLeft[bIdx] * totalH
            val rpY = baseY - peakRight[bIdx] * totalH
            p.rect(lx, lpY - 4f, lx + colW, lpY, p.ink(55f, 0.95f, 0.25f))
            p.rect(rx, rpY - 4f, rx + colW, rpY, p.ink(55f, 0.95f, 0.25f))
        }
    }

    // 1: Mirror Horizon EQ
    private fun drawMirrorHorizon(p: Plot, t: Float, s: Signal) {
        val bands = 20
        val segs = 10
        val maxH = 216f
        val segStep = maxH / segs
        val segH = segStep * 0.72f
        val marginX = 40f
        val colStep = (W - marginX * 2f) / bands
        val colW = colStep * 0.76f
        val horizonY = CY + sin(t * 1.1f) * (6f + s.bass * 10f)

        p.line(24f, horizonY, W - 24f, horizonY, p.ink(140f + s.mid * 40f, 0.55f, 0.6f), 2f)

        for (b in 0 until bands) {
            val bIdx = (b * 31) / (bands - 1)
            val lVal = leftBand(bIdx, s)
            val rVal = rightBand(bIdx, s)
            val x = marginX + b * colStep

            val lActive = (lVal * segs).toInt().coerceIn(0, segs)
            val rActive = (rVal * segs).toInt().coerceIn(0, segs)

            // Upward (Left)
            for (k in 0 until lActive) {
                val frac = (k + 0.5f) / segs
                val yBot = horizonY - 4f - k * segStep
                p.rect(x, yBot - segH, x + colW, yBot, p.ink(classicSegHue(frac), 0.9f, 0.9f))
            }
            // Downward (Right)
            for (k in 0 until rActive) {
                val frac = (k + 0.5f) / segs
                val yTop = horizonY + 4f + k * segStep
                p.rect(x, yTop, x + colW, yTop + segH, p.ink(classicSegHue(frac), 0.9f, 0.9f))
            }

            val lpY = horizonY - 6f - peakLeft[bIdx] * maxH
            val rpY = horizonY + 6f + peakRight[bIdx] * maxH
            p.rect(x, lpY - 3.5f, x + colW, lpY, p.ink(48f, 0.95f, 0.2f))
            p.rect(x, rpY, x + colW, rpY + 3.5f, p.ink(48f, 0.95f, 0.2f))
        }
    }

    // 2: Arc Rack Analyzer
    private fun drawArcRack(p: Plot, t: Float, s: Signal) {
        val bands = 16
        val segs = 10
        val innerR = 95f + s.bass * 18f
        val maxLen = 225f
        val segStep = maxLen / segs
        val baseAngleOffset = sin(t * 0.7f) * 0.12f

        // Center hub
        p.circle(CX, CY + 40f, innerR - 14f, p.ink(135f, 0.35f + s.beat * 0.25f, 0.75f), 2.5f)
        p.circle(CX, CY + 40f, 18f + s.bass * 20f, p.ink(45f, 0.5f, 0.85f), 0f)

        val originY = CY + 40f
        for (b in 0 until bands) {
            val bIdx = b * 2
            val lVal = leftBand(bIdx, s)
            val rVal = rightBand(bIdx, s)

            // Left half sweeps -PI to -PI/2; Right half sweeps -PI/2 to 0
            val lAngle = -PI.toFloat() + 0.12f + (b.toFloat() / (bands - 1)) * (HALF_PI - 0.18f) + baseAngleOffset
            val rAngle = -0.12f - (b.toFloat() / (bands - 1)) * (HALF_PI - 0.18f) + baseAngleOffset

            val lCos = cos(lAngle)
            val lSin = sin(lAngle)
            val rCos = cos(rAngle)
            val rSin = sin(rAngle)

            val lActive = (lVal * segs).toInt().coerceIn(0, segs)
            val rActive = (rVal * segs).toInt().coerceIn(0, segs)

            for (k in 0 until lActive) {
                val frac = (k + 0.5f) / segs
                val r0 = innerR + k * segStep
                val r1 = r0 + segStep * 0.72f
                p.line(
                    CX + lCos * r0, originY + lSin * r0,
                    CX + lCos * r1, originY + lSin * r1,
                    p.ink(classicSegHue(frac), 0.9f, 0.92f),
                    10f
                )
            }
            for (k in 0 until rActive) {
                val frac = (k + 0.5f) / segs
                val r0 = innerR + k * segStep
                val r1 = r0 + segStep * 0.72f
                p.line(
                    CX + rCos * r0, originY + rSin * r0,
                    CX + rCos * r1, originY + rSin * r1,
                    p.ink(classicSegHue(frac), 0.9f, 0.92f),
                    10f
                )
            }

            val lpR = innerR + peakLeft[bIdx] * maxLen
            val rpR = innerR + peakRight[bIdx] * maxLen
            p.line(
                CX + lCos * lpR, originY + lSin * lpR,
                CX + lCos * (lpR + 5f), originY + lSin * (lpR + 5f),
                p.ink(50f, 0.95f, 0.15f), 11f
            )
            p.line(
                CX + rCos * rpR, originY + rSin * rpR,
                CX + rCos * (rpR + 5f), originY + rSin * (rpR + 5f),
                p.ink(50f, 0.95f, 0.15f), 11f
            )
        }
    }

    // 3: Perspective Stage Bars
    private fun drawPerspectiveStage(p: Plot, t: Float, s: Signal) {
        val bands = 14
        val segs = 11
        val vpX = CX + sin(t * 0.8f) * 36f
        val vpY = 85f
        val floorY = 500f

        // Stage guide lines
        val guideCol = p.ink(160f, 0.28f, 0.6f)
        p.line(vpX, vpY, 36f, floorY, guideCol, 1.5f)
        p.line(vpX, vpY, W - 36f, floorY, guideCol, 1.5f)
        p.line(vpX, vpY, CX, floorY, guideCol, 1.5f)

        for (b in 0 until bands) {
            val bIdx = (b * 31) / (bands - 1)
            val depth = b.toFloat() / (bands - 1) // 0=near, 1=far
            val persp = 1f - depth * 0.62f
            val yBase = floorY - depth * 290f
            val barMaxH = 195f * persp
            val halfSpan = 420f * persp
            val barW = 28f * persp

            val lx = vpX - halfSpan
            val rx = vpX + halfSpan - barW

            val lVal = leftBand(bIdx, s)
            val rVal = rightBand(bIdx, s)
            val lActive = (lVal * segs).toInt().coerceIn(0, segs)
            val rActive = (rVal * segs).toInt().coerceIn(0, segs)
            val segStep = barMaxH / segs

            for (k in 0 until lActive) {
                val frac = (k + 0.5f) / segs
                val y = yBase - k * segStep
                p.line(lx, y, lx + barW, y, p.ink(classicSegHue(frac), 0.88f, 0.9f), max(2.5f, 7f * persp))
            }
            for (k in 0 until rActive) {
                val frac = (k + 0.5f) / segs
                val y = yBase - k * segStep
                p.line(rx, y, rx + barW, y, p.ink(classicSegHue(frac), 0.88f, 0.9f), max(2.5f, 7f * persp))
            }

            val lpY = yBase - peakLeft[bIdx] * barMaxH
            val rpY = yBase - peakRight[bIdx] * barMaxH
            val peakCol = p.ink(50f, 0.95f, 0.2f)
            p.line(lx, lpY, lx + barW, lpY, peakCol, max(2f, 3.5f * persp))
            p.line(rx, rpY, rx + barW, rpY, peakCol, max(2f, 3.5f * persp))
        }
    }

    // 4: Spiral Staircase Spectrum
    private fun drawSpiralStaircase(p: Plot, t: Float, s: Signal) {
        val bands = 16
        val segs = 10
        val segStep = 13f
        val barW = 20f

        // Spine wave
        p.begin(40f, CY)
        for (i in 1..32) {
            val x = 40f + (W - 80f) * (i / 32f)
            val y = CY + sin(t * 1.4f + i * 0.24f) * (58f + s.bass * 32f)
            p.to(x, y)
        }
        p.stroke(p.ink(130f, 0.35f, 0.65f), 2f)

        for (b in 0 until bands) {
            val bIdx = b * 2
            val fracX = b.toFloat() / (bands - 1)
            val x = 56f + fracX * (W - 112f)
            val spineY = CY + sin(t * 1.4f + fracX * 7.6f) * (58f + s.bass * 32f)

            val lVal = leftBand(bIdx, s)
            val rVal = rightBand(bIdx, s)
            val lActive = (lVal * segs).toInt().coerceIn(0, segs)
            val rActive = (rVal * segs).toInt().coerceIn(0, segs)

            // Left channel climbs above spine; Right channel descends below spine
            for (k in 0 until lActive) {
                val frac = (k + 0.5f) / segs
                val y = spineY - 8f - k * segStep
                p.rect(x - barW * 0.5f, y - 8f, x + barW * 0.5f, y, p.ink(classicSegHue(frac), 0.9f, 0.9f))
            }
            for (k in 0 until rActive) {
                val frac = (k + 0.5f) / segs
                val y = spineY + 8f + k * segStep
                p.rect(x - barW * 0.5f, y, x + barW * 0.5f, y + 8f, p.ink(classicSegHue(frac), 0.9f, 0.9f))
            }

            val lpY = spineY - 10f - peakLeft[bIdx] * (segs * segStep)
            val rpY = spineY + 10f + peakRight[bIdx] * (segs * segStep)
            p.rect(x - barW * 0.5f, lpY - 3f, x + barW * 0.5f, lpY, p.ink(52f, 0.95f, 0.2f))
            p.rect(x - barW * 0.5f, rpY, x + barW * 0.5f, rpY + 3f, p.ink(52f, 0.95f, 0.2f))
        }
    }

    // =========================================================================
    // FAMILY 2: Reflected LED EQ (5..9)
    // =========================================================================

    // 5: Glass Floor 32
    private fun drawGlassFloor(p: Plot, t: Float, s: Signal) {
        val bands = 32
        val segs = 8
        val floorY = 344f
        val maxUp = 278f
        val segStep = maxUp / segs
        val colStep = (W - 64f) / bands
        val colW = colStep * 0.72f
        val hueShift = t * 18f

        p.line(24f, floorY, W - 24f, floorY, p.ink(190f + hueShift, 0.55f, 0.7f), 2f)

        for (b in 0 until bands) {
            val v = smoothBands[b]
            val x = 32f + b * colStep
            val hue = 175f + b * 4.5f + hueShift
            val active = (v * segs).toInt().coerceIn(1, segs)

            // Upper crisp LED blocks
            for (k in 0 until active) {
                val yBot = floorY - 4f - k * segStep
                val alpha = 0.65f + (k.toFloat() / segs) * 0.35f
                p.rect(x, yBot - segStep * 0.72f, x + colW, yBot, p.ink(hue + k * 6f, alpha, 0.9f))
            }

            // Glossy compressed reflection (3 fading tiers)
            val reflH = v * 150f
            val tiers = 3
            val tierH = reflH / tiers
            for (r in 0 until tiers) {
                val yTop = floorY + 5f + r * (tierH + 3f)
                val alpha = (0.36f - r * 0.1f) * (0.6f + v * 0.4f)
                p.rect(x, yTop, x + colW, yTop + tierH, p.ink(hue, alpha.coerceIn(0.05f, 0.45f), 0.75f))
            }
        }
    }

    // 6: Neon Waterline
    private fun drawNeonWaterline(p: Plot, t: Float, s: Signal) {
        val bands = 24
        val segs = 8
        val waterY = 290f
        val maxH = 230f
        val segStep = maxH / segs
        val colStep = (W - 72f) / bands
        val colW = colStep * 0.7f
        val baseHue = 290f + sin(t * 0.5f) * 35f

        p.line(20f, waterY, W - 20f, waterY, p.ink(baseHue + 40f, 0.6f, 0.8f), 2f)

        for (b in 0 until bands) {
            val bIdx = (b * 31) / (bands - 1)
            val v = smoothBands[bIdx]
            val x = 36f + b * colStep
            val hue = baseHue + b * 3.5f
            val active = (v * segs).toInt().coerceIn(1, segs)

            for (k in 0 until active) {
                val yBot = waterY - 4f - k * segStep
                p.rect(x, yBot - segStep * 0.74f, x + colW, yBot, p.ink(hue - k * 8f, 0.9f, 0.9f))
            }

            // Rippling scanline reflection below waterline
            val reflSlices = 6
            val reflSpan = v * 195f
            val sliceStep = reflSpan / reflSlices
            for (r in 0 until reflSlices) {
                val y = waterY + 8f + r * sliceStep
                val rippleX = sin(t * 4.2f + r * 1.1f + b * 0.4f) * (5f + s.mid * 10f)
                val alpha = 0.42f * (1f - r.toFloat() / reflSlices)
                p.line(
                    x + rippleX, y,
                    x + colW + rippleX, y,
                    p.ink(hue, alpha.coerceIn(0.05f, 0.5f), 0.8f),
                    max(2f, sliceStep * 0.55f)
                )
            }
        }
    }

    // 7: Diamond Prism EQ
    private fun drawDiamondPrism(p: Plot, t: Float, s: Signal) {
        val bands = 16
        val segs = 7
        val hueBase = t * 22f
        val pulse = 1f + s.bass * 0.16f

        // Center diamond frame
        val dR = (38f + s.beat * 18f) * pulse
        p.begin(CX, CY - dR)
        p.to(CX + dR, CY)
        p.to(CX, CY + dR)
        p.to(CX - dR, CY)
        p.to(CX, CY - dR)
        p.stroke(p.ink(hueBase + 180f, 0.75f, 0.8f), 2.5f)

        // 4-quadrant reflected LED columns radiating horizontally & vertically
        val stepX = 24f
        val segStep = 19f * pulse
        for (b in 0 until bands) {
            val v = smoothBands[b * 2]
            val active = (v * segs).toInt().coerceIn(1, segs)
            val dx = 28f + b * stepX
            val hue = hueBase + b * 8f

            for (k in 0 until active) {
                val dy = 14f + k * segStep
                val alpha = 0.88f - k * 0.08f
                val col = p.ink(hue + k * 10f, alpha, 0.9f)
                val w = 16f
                val h = 11f
                // Top-right, top-left, bottom-right, bottom-left reflections
                p.rect(CX + dx - w * 0.5f, CY - dy - h, CX + dx + w * 0.5f, CY - dy, col)
                p.rect(CX - dx - w * 0.5f, CY - dy - h, CX - dx + w * 0.5f, CY - dy, col)
                p.rect(CX + dx - w * 0.5f, CY + dy, CX + dx + w * 0.5f, CY + dy + h, p.ink(hue + k * 10f, alpha * 0.55f, 0.8f))
                p.rect(CX - dx - w * 0.5f, CY + dy, CX - dx + w * 0.5f, CY + dy + h, p.ink(hue + k * 10f, alpha * 0.55f, 0.8f))
            }
        }
    }

    // 8: Staggered Cascade LED
    private fun drawStaggeredCascade(p: Plot, t: Float, s: Signal) {
        val bands = 22
        val segs = 9
        val colStep = (W - 80f) / bands
        val colW = colStep * 0.68f
        val hueBase = 150f + t * 14f

        for (b in 0 until bands) {
            val bIdx = (b * 31) / (bands - 1)
            val v = smoothBands[bIdx]
            val x = 40f + b * colStep
            val baseline = CY + 40f + sin(t * 1.3f + b * 0.28f) * 54f
            val active = (v * segs).toInt().coerceIn(1, segs)
            val segStep = 21f
            val hue = hueBase + b * 5f

            for (k in 0 until active) {
                val yBot = baseline - 4f - k * segStep
                p.rect(x, yBot - 14f, x + colW, yBot, p.ink(hue - k * 7f, 0.92f, 0.9f))
            }

            // Diagonal skew reflection
            val reflSegs = max(1, active / 2 + 1)
            for (r in 0 until reflSegs) {
                val yTop = baseline + 6f + r * 16f
                val skew = (r + 1) * 5f
                val alpha = 0.36f - r * 0.06f
                p.rect(x + skew, yTop, x + colW + skew, yTop + 10f, p.ink(hue, alpha.coerceIn(0.05f, 0.4f), 0.75f))
            }
        }
    }

    // 9: Orbital Ring Reflector
    private fun drawOrbitalRing(p: Plot, t: Float, s: Signal) {
        val bands = 28
        val segs = 6
        val ringR = 115f + s.bass * 18f
        val rot = t * 0.35f
        val hueBase = t * 20f

        p.circle(CX, CY, ringR, p.ink(hueBase + 120f, 0.45f, 0.75f), 2f)

        for (b in 0 until bands) {
            val bIdx = (b * 31) / (bands - 1)
            val v = smoothBands[bIdx]
            val ang = rot + (b.toFloat() / bands) * TWO_PI
            val ca = cos(ang)
            val sa = sin(ang)
            val hue = hueBase + b * (360f / bands)
            val active = (v * segs).toInt().coerceIn(1, segs)

            // Outer LED bars
            for (k in 0 until active) {
                val r0 = ringR + 6f + k * 21f
                val r1 = r0 + 15f
                p.line(CX + ca * r0, CY + sa * r0, CX + ca * r1, CY + sa * r1, p.ink(hue, 0.9f, 0.92f), 8f)
            }

            // Inner reflected LED bars
            val innerActive = (v * 4f).toInt().coerceIn(1, 4)
            for (k in 0 until innerActive) {
                val r0 = ringR - 6f - k * 17f
                val r1 = r0 - 11f
                if (r1 > 12f) {
                    p.line(
                        CX + ca * r0, CY + sa * r0,
                        CX + ca * r1, CY + sa * r1,
                        p.ink(hue, 0.38f - k * 0.07f, 0.8f),
                        6f
                    )
                }
            }
        }
    }

    // =========================================================================
    // FAMILY 3: Scrolling oscilloscope ribbons (10..14)
    // =========================================================================

    // 10: Silk Tape Cascade
    private fun drawSilkTapeCascade(p: Plot, t: Float, s: Signal) {
        val rows = 10
        val hueBase = 185f + t * 15f

        for (r in rows - 1 downTo 0) {
            val depth = r.toFloat() / (rows - 1) // 0=front, 1=back
            val yCenter = 450f - depth * 340f
            val xMargin = 28f + depth * 120f
            val spanW = W - xMargin * 2f
            val amp = (68f + s.bass * 45f) * (1f - depth * 0.45f)
            val bufRow = ((ribbonHead + r) % RIBBON_ROWS) * RIBBON_PTS
            val alpha = 0.92f - depth * 0.65f
            val hue = hueBase + r * 14f

            p.begin(xMargin, yCenter + ribbonBuf[bufRow] * amp)
            for (i in 1 until RIBBON_PTS) {
                val fx = i.toFloat() / (RIBBON_PTS - 1)
                val x = xMargin + fx * spanW
                val y = yCenter + ribbonBuf[bufRow + i] * amp + sin(t * 2f + fx * 6f + r * 0.5f) * 8f
                p.to(x, y)
            }
            p.stroke(p.ink(hue, alpha, 0.88f), 3.4f - depth * 1.6f)

            // Secondary harmonic silk edge
            p.begin(xMargin, yCenter - ribbonBuf[bufRow] * amp * 0.45f)
            for (i in 1 until RIBBON_PTS) {
                val fx = i.toFloat() / (RIBBON_PTS - 1)
                val x = xMargin + fx * spanW
                val y = yCenter - ribbonBuf[bufRow + i] * amp * 0.45f
                p.to(x, y)
            }
            p.stroke(p.ink(hue + 45f, alpha * 0.45f, 0.75f), 2f)
        }
    }

    // 11: Helix Wave Loom
    private fun drawHelixWaveLoom(p: Plot, t: Float, s: Signal) {
        val idleMix = idleBlend(s)
        val strands = 4
        val pts = 72
        val hueBase = t * 24f

        // Connecting harmonic rungs
        for (i in 0 until 24) {
            val fx = i.toFloat() / 23f
            val x = 36f + fx * (W - 72f)
            val wIdx = (i * 10) and 255
            val w = sampleWave(s, wIdx, t, idleMix)
            val carrier = sin(fx * TWO_PI * 2f + t * 2.2f) * (70f + s.mid * 55f)
            val y1 = CY + carrier + w * (75f + s.bass * 45f)
            val y2 = CY - carrier - w * (75f + s.bass * 45f)
            p.line(x, y1, x, y2, p.ink(hueBase + i * 10f, 0.25f + s.beat * 0.2f, 0.75f), 1.6f)
        }

        // Braided scrolling ribbons
        for (st in 0 until strands) {
            val sign = if (st % 2 == 0) 1f else -1f
            val trail = (st / 2) * 2
            val bufRow = ((ribbonHead + trail) % RIBBON_ROWS) * RIBBON_PTS
            val phase = st * 0.65f
            val alpha = if (st < 2) 0.92f else 0.45f

            p.begin(30f, CY)
            for (i in 0 until pts) {
                val fx = i.toFloat() / (pts - 1)
                val x = 30f + fx * (W - 60f)
                val rIdx = (i * (RIBBON_PTS - 1)) / (pts - 1)
                val w = ribbonBuf[bufRow + rIdx]
                val carrier = sin(fx * TWO_PI * 2f + t * 2.2f + phase) * (70f + s.mid * 55f)
                val y = CY + sign * (carrier + w * (80f + s.bass * 50f))
                p.to(x, y)
            }
            p.stroke(p.ink(hueBase + st * 48f, alpha, 0.9f), if (st < 2) 3.2f else 2f)
        }
    }

    // 12: Canyon Echo Trace
    private fun drawCanyonEchoTrace(p: Plot, t: Float, s: Signal) {
        val rows = 12
        val hueBase = 25f + t * 12f

        for (r in rows - 1 downTo 0) {
            val depth = r.toFloat() / (rows - 1)
            val ox = 60f + depth * 220f
            val oy = 470f - depth * 350f
            val spanX = 640f - depth * 210f
            val bufRow = ((ribbonHead + r) % RIBBON_ROWS) * RIBBON_PTS
            val amp = (82f + s.bass * 55f) * (1f - depth * 0.45f)
            val alpha = 0.9f - depth * 0.62f

            p.begin(ox, oy)
            for (i in 0 until RIBBON_PTS) {
                val fx = i.toFloat() / (RIBBON_PTS - 1)
                val bVal = smoothBands[(fx * 31f).toInt().coerceIn(0, 31)]
                val x = ox + fx * spanX
                val y = oy - abs(ribbonBuf[bufRow + i]) * amp - bVal * 65f * (1f - depth * 0.4f)
                p.to(x, y)
            }
            p.stroke(p.ink(hueBase + r * 11f, alpha, 0.88f), 2.8f - depth * 1.2f)
        }
    }

    // 13: Vortex Scroll Ribbon
    private fun drawVortexScrollRibbon(p: Plot, t: Float, s: Signal) {
        val rings = 8
        val pts = 72
        val hueBase = 210f + t * 18f

        for (r in 0 until rings) {
            val frac = r.toFloat() / rings
            val scrollOffset = (t * 0.45f + frac) % 1f
            val baseR = 35f + scrollOffset * 255f
            val bufRow = ((ribbonHead + r) % RIBBON_ROWS) * RIBBON_PTS
            val amp = (24f + s.bass * 26f) * (0.5f + scrollOffset * 0.7f)
            val alpha = (1f - scrollOffset) * 0.85f + 0.1f
            val rot = t * (0.4f + r * 0.05f)

            for (i in 0..pts) {
                val idx = i % pts
                val ang = rot + (idx.toFloat() / pts) * TWO_PI
                val w = ribbonBuf[bufRow + (idx * RIBBON_PTS) / pts]
                val rad = baseR + w * amp
                val x = CX + cos(ang) * rad * 1.35f
                val y = CY + sin(ang) * rad * 0.92f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(hueBase + scrollOffset * 90f, alpha.coerceIn(0.08f, 0.95f), 0.9f), 2.6f)
        }
    }

    // 14: Dual CRT Phosphor
    private fun drawDualCrtPhosphor(p: Plot, t: Float, s: Signal) {
        // Graticule grid
        val gridCol = p.ink(130f, 0.18f, 0.5f)
        for (gx in 1..7) {
            val x = gx * (W / 8f)
            p.line(x, 30f, x, H - 30f, gridCol, 1f)
        }
        for (gy in 1..4) {
            val y = gy * (H / 5f)
            p.line(30f, y, W - 30f, y, gridCol, 1f)
        }

        // Scrolling phosphor trails for Ch A (upper) & Ch B (lower)
        val trails = 6
        for (tr in trails - 1 downTo 0) {
            val bufRow = ((ribbonHead + tr) % RIBBON_ROWS) * RIBBON_PTS
            val alpha = if (tr == 0) 0.95f else 0.38f * (1f - tr.toFloat() / trails)
            val width = if (tr == 0) 3.2f else 1.8f
            val yOffA = 155f + tr * 3f
            val yOffB = 385f - tr * 3f
            val ampA = 85f + s.bass * 45f
            val ampB = 85f + s.treble * 45f

            p.begin(36f, yOffA + ribbonBuf[bufRow] * ampA)
            for (i in 1 until RIBBON_PTS) {
                val x = 36f + (i.toFloat() / (RIBBON_PTS - 1)) * (W - 72f)
                p.to(x, yOffA + ribbonBuf[bufRow + i] * ampA)
            }
            p.stroke(p.ink(125f, alpha, 0.92f), width)

            p.begin(36f, yOffB - ribbonBuf[bufRow] * ampB)
            for (i in 1 until RIBBON_PTS) {
                val x = 36f + (i.toFloat() / (RIBBON_PTS - 1)) * (W - 72f)
                val inv = ribbonBuf[bufRow + (RIBBON_PTS - 1 - i)]
                p.to(x, yOffB + inv * ampB)
            }
            p.stroke(p.ink(175f + sin(t) * 20f, alpha, 0.92f), width)
        }
    }

    // =========================================================================
    // FAMILY 4: Dot matrix waterfall (15..19)
    // =========================================================================

    // 15: Amber Phosphor Matrix
    private fun drawAmberPhosphorMatrix(p: Plot, t: Float, s: Signal, dt: Float) {
        val cols = 22
        val rows = 15
        val marginX = 52f
        val marginY = 44f
        val stepX = (W - marginX * 2f) / (cols - 1)
        val stepY = (H - marginY * 2f) / (rows - 1)
        val shimmer = sin(t * 2f) * 8f

        for (r in 0 until rows) {
            val bufRow = ((wfHead + r) % WF_ROWS) * WF_COLS
            val y = marginY + r * stepY
            val ageFade = 1f - (r.toFloat() / rows) * 0.72f
            for (c in 0 until cols) {
                val valEnergy = waterfallBuf[bufRow + c]
                val x = marginX + c * stepX
                val rad = 3.5f + valEnergy * 11.5f
                val hue = 38f - valEnergy * 28f + shimmer
                val alpha = (0.18f + valEnergy * 0.8f) * ageFade
                p.circle(x, y, rad, p.ink(hue, alpha.coerceIn(0.06f, 0.96f), 0.92f), 0f)
            }
        }
        // Subtle live beat indicator bar at top
        p.line(40f, 22f, W - 40f, 22f, p.ink(42f, 0.35f + s.beat * 0.5f, 0.9f), 2f + dt * 0f)
    }

    // 16: Isometric Pegboard
    private fun drawIsometricPegboard(p: Plot, t: Float, s: Signal) {
        val cols = 20
        val rows = 15
        val hueBase = 165f + t * 12f

        for (r in rows - 1 downTo 0) {
            val depth = r.toFloat() / (rows - 1) // 0=front, 1=back
            val persp = 1f - depth * 0.55f
            val rowY = 485f - depth * 355f
            val rowSpan = 860f * persp
            val startX = CX - rowSpan * 0.5f + sin(t * 0.8f + r * 0.15f) * 18f * depth
            val stepX = rowSpan / (cols - 1)
            val bufRow = ((wfHead + r) % WF_ROWS) * WF_COLS
            val ageAlpha = 1f - depth * 0.68f

            for (c in 0 until cols) {
                val e = waterfallBuf[bufRow + c]
                val x = startX + c * stepX
                val lift = (e * 68f + s.bands[c] * 26f * (1f - depth)) * persp
                val rad = (3f + e * 9f) * persp
                val hue = hueBase + c * 4f - e * 45f
                p.circle(x, rowY - lift, rad, p.ink(hue, (0.22f + e * 0.78f) * ageAlpha, 0.9f), 0f)
            }
        }
    }

    // 17: Radial Sonar Waterfall
    private fun drawRadialSonarWaterfall(p: Plot, t: Float, s: Signal) {
        val spokes = 24
        val rings = 14
        val rot = t * 0.25f
        val hueBase = 140f + s.treble * 40f

        p.circle(CX, CY, 26f + s.bass * 18f, p.ink(hueBase, 0.55f, 0.85f), 2f)

        for (r in 0 until rings) {
            val frac = r.toFloat() / (rings - 1)
            val radius = 38f + frac * 225f
            val bufRow = ((wfHead + r) % WF_ROWS) * WF_COLS
            val ageFade = 1f - frac * 0.65f

            for (sp in 0 until spokes) {
                val e = waterfallBuf[bufRow + sp]
                val ang = rot + (sp.toFloat() / spokes) * TWO_PI
                val x = CX + cos(ang) * radius * 1.45f
                val y = CY + sin(ang) * radius * 0.95f
                val dotR = 2.5f + e * (8f + frac * 4f)
                val hue = hueBase + e * 60f + frac * 35f
                p.circle(x, y, dotR, p.ink(hue, (0.16f + e * 0.82f) * ageFade, 0.9f), 0f)
            }
        }
    }

    // 18: Twin Curtain Rain
    private fun drawTwinCurtainRain(p: Plot, t: Float, s: Signal) {
        val colsPerSide = 12
        val rows = 15
        val stepX = (CX - 48f) / colsPerSide
        val stepY = (H - 64f) / (rows - 1)
        val hueBase = 260f + t * 14f

        p.line(CX, 24f, CX, H - 24f, p.ink(hueBase + 60f, 0.35f + s.beat * 0.35f, 0.8f), 2f)

        for (r in 0 until rows) {
            val bufRow = ((wfHead + r) % WF_ROWS) * WF_COLS
            val y = 32f + r * stepY
            val ageFade = 1f - (r.toFloat() / rows) * 0.6f
            for (c in 0 until colsPerSide) {
                val e = waterfallBuf[bufRow + c * 2]
                val rad = 3f + e * 11f
                val alpha = (0.2f + e * 0.8f) * ageFade
                val hue = hueBase + c * 7f - e * 40f
                val lx = 36f + c * stepX
                val rx = W - 36f - c * stepX
                p.circle(lx, y, rad, p.ink(hue, alpha, 0.9f), 0f)
                p.circle(rx, y, rad, p.ink(hue + 25f, alpha, 0.9f), 0f)
            }
        }
    }

    // 19: Hex Warp Matrix
    private fun drawHexWarpMatrix(p: Plot, t: Float, s: Signal) {
        val cols = 20
        val rows = 15
        val marginX = 56f
        val stepX = (W - marginX * 2f) / (cols - 1)
        val stepY = (H - 72f) / (rows - 1)
        val hueBase = 310f + sin(t * 0.4f) * 40f

        for (r in 0 until rows) {
            // Scroll upward from bottom
            val bufRow = ((wfHead + (rows - 1 - r)) % WF_ROWS) * WF_COLS
            val y = 36f + r * stepY
            val stagger = if (r % 2 == 0) 0f else stepX * 0.5f
            val warp = sin(t * 2.3f + r * 0.35f) * (10f + s.mid * 18f)
            val ageFade = 0.3f + (r.toFloat() / rows) * 0.7f

            for (c in 0 until cols) {
                val e = waterfallBuf[bufRow + c]
                val x = marginX + c * stepX + stagger + warp
                val rad = 3.2f + e * 10.5f
                val hue = hueBase + r * 5f + e * 50f
                p.circle(x, y, rad, p.ink(hue, (0.18f + e * 0.8f) * ageFade, 0.9f), 0f)
            }
        }
    }

    // =========================================================================
    // FAMILY 5: Stereo vector scopes (20..24)
    // =========================================================================

    // 20: Classic Goniometer
    private fun drawClassicGoniometer(p: Plot, t: Float, s: Signal) {
        val idleMix = idleBlend(s)
        val radius = 215f + s.bass * 25f
        val hueBase = 135f + t * 10f

        // Radar reticle & 45-degree L/R axes
        p.circle(CX, CY, radius, p.ink(hueBase, 0.32f, 0.6f), 2f)
        p.circle(CX, CY, radius * 0.55f, p.ink(hueBase, 0.2f, 0.5f), 1.5f)
        val diag = radius * 0.7071f
        p.line(CX - diag, CY - diag, CX + diag, CY + diag, p.ink(hueBase, 0.25f, 0.5f), 1.5f)
        p.line(CX - diag, CY + diag, CX + diag, CY - diag, p.ink(hueBase, 0.25f, 0.5f), 1.5f)

        // Stereo vector trace rotated 45 deg (M/S projection)
        val pts = 128
        for (pass in 0..1) {
            val scale = if (pass == 0) radius * 0.95f else radius * 0.55f
            val phaseShift = if (pass == 0) 48 else 84
            val alpha = if (pass == 0) 0.92f else 0.45f
            for (i in 0..pts) {
                val idx = (i * 2) and 255
                val l = sampleWave(s, idx, t, idleMix)
                val r = sampleWave(s, idx + phaseShift, t + 0.3f, idleMix)
                // 45-degree stereo goniometer transform
                val x = CX + (l - r) * 0.7071f * scale * 1.15f
                val y = CY - (l + r) * 0.7071f * scale * 0.85f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(hueBase + pass * 35f, alpha, 0.9f), if (pass == 0) 3f else 2f)
        }
    }

    // 21: Lissajous Rose Lattice
    private fun drawLissajousRose(p: Plot, t: Float, s: Signal) {
        val idleMix = idleBlend(s)
        val pts = 160
        val hueBase = 295f + t * 18f

        for (layer in 0..2) {
            val rx = 310f - layer * 55f + s.bass * 35f
            val ry = 215f - layer * 35f + s.mid * 25f
            val freqA = 3f + layer
            val freqB = 2f + layer
            val phase = t * (0.8f + layer * 0.3f)

            for (i in 0..pts) {
                val u = (i.toFloat() / pts) * TWO_PI
                val wIdx = (i * 256 / pts) and 255
                val wL = sampleWave(s, wIdx, t, idleMix)
                val wR = sampleWave(s, wIdx + 64, t, idleMix)
                val x = CX + sin(u * freqA + phase) * rx * (0.72f + wL * 0.35f)
                val y = CY + cos(u * freqB - phase * 0.7f) * ry * (0.72f + wR * 0.35f)
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(hueBase + layer * 38f, 0.88f - layer * 0.2f, 0.9f), 3.2f - layer * 0.6f)
        }
    }

    // 22: Quad Vector Kaleidoscope
    private fun drawQuadKaleidoscope(p: Plot, t: Float, s: Signal) {
        val idleMix = idleBlend(s)
        val pts = 80
        val rot = t * 0.5f
        val cr = cos(rot)
        val sr = sin(rot)
        val scale = 210f + s.bass * 45f
        val hueBase = 175f + t * 22f

        for (q in 0 until 4) {
            val sx = if (q == 0 || q == 2) 1f else -1f
            val sy = if (q < 2) 1f else -1f
            for (i in 0..pts) {
                val idx = (i * 3) and 255
                val l = sampleWave(s, idx, t, idleMix)
                val r = sampleWave(s, idx + 42, t + 0.2f, idleMix)
                val px = l * scale * 1.35f
                val py = r * scale * 0.95f
                val rx = (px * cr - py * sr) * sx
                val ry = (px * sr + py * cr) * sy
                val x = CX + rx
                val y = CY + ry
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(hueBase + q * 45f, 0.82f, 0.9f), 2.5f)
        }
        p.circle(CX, CY, 14f + s.beat * 26f, p.ink(hueBase + 90f, 0.7f, 0.85f), 0f)
    }

    // 23: Tunnel Vector Scope
    private fun drawTunnelVectorScope(p: Plot, t: Float, s: Signal) {
        val idleMix = idleBlend(s)
        val frames = 8
        val pts = 64
        val hueBase = 215f + t * 16f

        for (f in frames - 1 downTo 0) {
            val z = ((f.toFloat() / frames) + (t * 0.35f)) % 1f
            val scale = 45f + z * 280f
            val driftX = CX + sin(t * 1.1f + z * 3f) * 65f * (1f - z)
            val driftY = CY + cos(t * 0.9f + z * 2.5f) * 40f * (1f - z)
            val alpha = (1f - z) * 0.75f + 0.15f
            val bMod = 0.7f + smoothBands[(f * 4) and 31] * 0.6f

            for (i in 0..pts) {
                val ang = (i.toFloat() / pts) * TWO_PI + t * 0.4f
                val wIdx = (i * 4) and 255
                val wL = sampleWave(s, wIdx, t, idleMix)
                val wR = sampleWave(s, wIdx + 64, t, idleMix)
                val x = driftX + cos(ang) * scale * (1.25f + wL * 0.35f) * bMod
                val y = driftY + sin(ang) * scale * (0.85f + wR * 0.35f) * bMod
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(hueBase + z * 110f, alpha.coerceIn(0.1f, 0.95f), 0.9f), 1.8f + z * 1.8f)
        }
    }

    // 24: Polar Phase Starburst
    private fun drawPolarPhaseStarburst(p: Plot, t: Float, s: Signal) {
        val idleMix = idleBlend(s)
        val rays = 32
        val rot = t * 0.3f
        val hueBase = 40f + t * 20f

        // Radial stereo phase vectors
        for (i in 0 until rays) {
            val l = sampleWave(s, i * 8, t, idleMix)
            val r = sampleWave(s, i * 8 + 64, t, idleMix)
            val diff = abs(l - r)
            val ang = rot + (i.toFloat() / rays) * TWO_PI + (l - r) * 0.25f
            val inner = 48f + s.bass * 18f
            val outer = inner + smoothBands[i] * 175f + diff * 65f
            val ca = cos(ang)
            val sa = sin(ang)
            p.line(
                CX + ca * inner * 1.2f, CY + sa * inner * 0.9f,
                CX + ca * outer * 1.2f, CY + sa * outer * 0.9f,
                p.ink(hueBase + i * 6f, 0.78f, 0.9f),
                2.5f
            )
        }

        // Central stereo vector loop
        val pts = 96
        for (i in 0..pts) {
            val idx = (i * 2) and 255
            val l = sampleWave(s, idx, t, idleMix)
            val r = sampleWave(s, idx + 48, t + 0.15f, idleMix)
            val x = CX + l * 155f
            val y = CY + r * 115f
            if (i == 0) p.begin(x, y) else p.to(x, y)
        }
        p.stroke(p.ink(hueBase + 160f, 0.92f, 0.9f), 3f)
    }
}
