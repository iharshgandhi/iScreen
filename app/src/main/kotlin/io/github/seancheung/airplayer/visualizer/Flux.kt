package io.github.seancheung.airplayer.visualizer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal object Flux {
    private const val W = 960f
    private const val H = 540f
    private const val CX = 480f
    private const val CY = 270f
    private const val PIF = PI.toFloat()
    private const val TAU = (PI * 2.0).toFloat()

    val names: List<String> = listOf(
        // 0..4: Flowing plasma contours
        "Tidal Isobars",
        "Vortex Topograph",
        "Interference Lattice",
        "Thermal Ridge",
        "Aurora Veil",
        // 5..9: Electric lightning filaments
        "Tesla Arc",
        "Jacob's Ladder",
        "Orbital Discharge",
        "Spiderweb Surge",
        "Ball Lightning",
        // 10..14: Twisting DNA particle fountains
        "Helix Cascade",
        "Torus Braid",
        "Twin Fountain",
        "Vortex Spire",
        "Cradle Ribbons",
        // 15..19: Parametric butterfly curves
        "Monarch Epicycle",
        "Prism Swallowtail",
        "Kaleido Papillon",
        "Superformula Moth",
        "Origami Flutter",
        // 20..24: Dancing firework pinwheels
        "Chrysanthemum Spin",
        "Spiral Catherine",
        "Starburst Carousel",
        "Comet Pinwheel",
        "Grand Finale Wheel"
    )

    fun draw(p: Plot, index: Int, t: Float, s: Signal) {
        when (index) {
            0 -> drawTidalIsobars(p, t, s)
            1 -> drawVortexTopograph(p, t, s)
            2 -> drawInterferenceLattice(p, t, s)
            3 -> drawThermalRidge(p, t, s)
            4 -> drawAuroraVeil(p, t, s)
            5 -> drawTeslaArc(p, t, s)
            6 -> drawJacobsLadder(p, t, s)
            7 -> drawOrbitalDischarge(p, t, s)
            8 -> drawSpiderwebSurge(p, t, s)
            9 -> drawBallLightning(p, t, s)
            10 -> drawHelixCascade(p, t, s)
            11 -> drawTorusBraid(p, t, s)
            12 -> drawTwinFountain(p, t, s)
            13 -> drawVortexSpire(p, t, s)
            14 -> drawCradleRibbons(p, t, s)
            15 -> drawMonarchEpicycle(p, t, s)
            16 -> drawPrismSwallowtail(p, t, s)
            17 -> drawKaleidoPapillon(p, t, s)
            18 -> drawSuperformulaMoth(p, t, s)
            19 -> drawOrigamiFlutter(p, t, s)
            20 -> drawChrysanthemumSpin(p, t, s)
            21 -> drawSpiralCatherine(p, t, s)
            22 -> drawStarburstCarousel(p, t, s)
            23 -> drawCometPinwheel(p, t, s)
            24 -> drawGrandFinaleWheel(p, t, s)
            else -> drawTidalIsobars(p, t, s)
        }
    }

    // -------------------------------------------------------------------------
    // Shared zero-allocation math & sampling helpers
    // -------------------------------------------------------------------------

    private fun clamp01(v: Float): Float = min(1f, max(0f, v))

    private fun bandLerp(s: Signal, u: Float): Float {
        val pos = clamp01(u) * 31f
        val i0 = pos.toInt().coerceIn(0, 31)
        val i1 = (i0 + 1).coerceIn(0, 31)
        val f = pos - i0
        return s.bands[i0] * (1f - f) + s.bands[i1] * f
    }

    private fun waveLerp(s: Signal, u: Float): Float {
        val pos = clamp01(u) * 255f
        val i0 = pos.toInt().coerceIn(0, 255)
        val i1 = (i0 + 1).coerceIn(0, 255)
        val f = pos - i0
        return s.wave[i0] * (1f - f) + s.wave[i1] * f
    }

    private fun fract(v: Float): Float = v - kotlin.math.floor(v.toDouble()).toFloat()

    private fun hash1(n: Float): Float = fract(sin(n * 127.1f + 311.7f) * 43758.547f)

    private fun hash2(x: Float, y: Float): Float = fract(sin(x * 127.1f + y * 311.7f) * 43758.547f)

    private fun smoothNoise(x: Float): Float {
        val i = kotlin.math.floor(x.toDouble()).toFloat()
        val f = x - i
        val u = f * f * (3f - 2f * f)
        return hash1(i) * (1f - u) + hash1(i + 1f) * u
    }

    private fun drawLightningBolt(
        p: Plot,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        segments: Int,
        amp: Float,
        seed: Float,
        t: Float,
        s: Signal,
        color: Int,
        width: Float
    ) {
        val dx = x2 - x1
        val dy = y2 - y1
        val len = max(1f, sqrt(dx * dx + dy * dy))
        val nx = -dy / len
        val ny = dx / len

        p.begin(x1, y1)
        for (i in 1 until segments) {
            val u = i.toFloat() / segments.toFloat()
            val env = sin(u * PIF)
            val b = bandLerp(s, u)
            val w = waveLerp(s, u)
            val n1 = sin(u * 17f + t * 11f + seed * 3.1f) * 0.5f
            val n2 = (smoothNoise(u * 14f + t * 16f + seed * 7.3f) - 0.5f) * 1.4f
            val n3 = w * 0.45f
            val disp = (n1 + n2 + n3) * amp * env * (0.65f + 0.85f * b)
            p.to(x1 + dx * u + nx * disp, y1 + dy * u + ny * disp)
        }
        p.to(x2, y2)
        p.stroke(color, width)
    }

    // =========================================================================
    // FAMILY 1 (0..4): FLOWING PLASMA CONTOURS
    // =========================================================================

    // 0: Tidal Isobars — horizontal/diagonal flowing plasma contour ribbons
    private fun drawTidalIsobars(p: Plot, t: Float, s: Signal) {
        val layers = 18
        val steps = 64
        val baseHue = t * 18f + s.bass * 35f

        for (l in 0 until layers) {
            val v = l.toFloat() / (layers - 1).toFloat()
            val yBase = 24f + v * (H - 48f)
            val band = bandLerp(s, v)
            val hue = baseHue + l * 13f + band * 40f
            val alpha = 0.35f + 0.45f * (0.4f + 0.6f * band) + 0.15f * sin(t * 1.3f + l * 0.4f)
            val width = 1.6f + 2.0f * band + 0.8f * s.bass

            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val x = u * W
                val p1 = sin(u * 5.2f + t * 1.4f + v * 4.1f) * (18f + 22f * s.bass)
                val p2 = cos(u * 9.7f - t * 1.9f + v * 7.3f) * (10f + 16f * s.mid)
                val p3 = sin((u - v) * 13f + t * 2.6f) * (5f + 12f * s.treble)
                val wv = waveLerp(s, u) * (8f + 20f * band)
                val y = yBase + p1 + p2 + p3 + wv
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(hue, clamp01(alpha), 0.88f), width)
        }
    }

    // 1: Vortex Topograph — warped concentric topographic contour rings around drifting poles
    private fun drawVortexTopograph(p: Plot, t: Float, s: Signal) {
        val rings = 20
        val steps = 72
        val poleX = CX + cos(t * 0.7f) * (90f + 50f * s.mid)
        val poleY = CY + sin(t * 0.9f) * (60f + 40f * s.bass)
        val baseHue = t * 22f + 160f

        for (r in 1..rings) {
            val uRing = r.toFloat() / rings.toFloat()
            val band = s.bands[(r * 31) / rings]
            val baseRad = 22f + uRing * 390f * (0.92f + 0.18f * s.bass)
            val twist = t * (0.8f - 0.5f * uRing) + uRing * 2.4f
            val hue = baseHue + r * 11f + s.treble * 45f
            val alpha = clamp01(0.28f + 0.52f * band + 0.2f * (1f - uRing))
            val width = 1.5f + 2.1f * band + 0.7f * s.beat

            for (i in 0..steps) {
                val a = (i.toFloat() / steps.toFloat()) * TAU
                val h1 = sin(a * 3f + twist) * (14f + 26f * s.bass)
                val h2 = cos(a * 5f - twist * 1.4f) * (9f + 18f * s.mid)
                val h3 = sin(a * 8f + t * 2.5f + uRing * 5f) * (5f + 14f * band)
                val rad = baseRad + h1 + h2 + h3
                val x = poleX + cos(a) * rad * 1.28f
                val y = poleY + sin(a) * rad * 0.82f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(hue, alpha, 0.9f), width)
        }
    }

    // 2: Interference Lattice — dual-focus moiré wave-crest contours across the canvas
    private fun drawInterferenceLattice(p: Plot, t: Float, s: Signal) {
        val f1x = CX - 190f + cos(t * 0.8f) * 85f
        val f1y = CY + sin(t * 1.1f) * 75f
        val f2x = CX + 190f + cos(t * 0.65f + 2.1f) * 85f
        val f2y = CY + sin(t * 0.95f + 1.4f) * 75f

        val arcsPerFocus = 13
        val steps = 56
        val baseHue = t * 20f + 210f

        for (k in 1..arcsPerFocus) {
            val u = k.toFloat() / arcsPerFocus.toFloat()
            val b1 = s.bands[(k * 2) % 32]
            val b2 = s.bands[(k * 2 + 1) % 32]
            val r1 = ((u * 460f + t * 55f) % 460f) + 25f
            val r2 = ((u * 460f + t * 48f + 180f) % 460f) + 25f

            val a1 = clamp01(0.30f + 0.50f * b1 + 0.15f * s.bass)
            val a2 = clamp01(0.30f + 0.50f * b2 + 0.15f * s.treble)

            for (i in 0..steps) {
                val ang = (i.toFloat() / steps.toFloat()) * TAU
                val wobble = sin(ang * 4f + t * 2.2f + u * 6f) * (10f + 20f * s.mid)
                val x = f1x + cos(ang) * (r1 + wobble)
                val y = f1y + sin(ang) * (r1 + wobble) * 0.85f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(baseHue + k * 14f, a1, 0.85f), 1.6f + 1.8f * b1)

            for (i in 0..steps) {
                val ang = (i.toFloat() / steps.toFloat()) * TAU
                val wobble = cos(ang * 5f - t * 2.0f + u * 5f) * (10f + 20f * s.treble)
                val x = f2x + cos(ang) * (r2 + wobble)
                val y = f2y + sin(ang) * (r2 + wobble) * 0.85f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(baseHue + 120f + k * 14f, a2, 0.88f), 1.6f + 1.8f * b2)
        }
    }

    // 3: Thermal Ridge — 3D perspective scrolling plasma terrain ridges
    private fun drawThermalRidge(p: Plot, t: Float, s: Signal) {
        val rows = 22
        val cols = 54
        val baseHue = t * 15f + 10f

        for (r in 0 until rows) {
            // Scroll depth smoothly from back (0) to front (1)
            val depth = fract(r.toFloat() / rows.toFloat() + t * 0.18f)
            val persp = 0.35f + 0.85f * depth * depth
            val yBase = 115f + depth * 395f
            val band = bandLerp(s, 1f - depth)
            val hue = baseHue + depth * 145f + band * 35f
            val alpha = clamp01((0.20f + 0.65f * depth) * (0.65f + 0.35f * band + 0.15f * s.bass))
            val width = 1.3f + 1.7f * depth + 1.1f * band

            for (c in 0..cols) {
                val u = c.toFloat() / cols.toFloat()
                val xOff = (u - 0.5f) * W * persp * 1.18f
                val x = CX + xOff
                val ridgeEnv = exp(-((u - 0.5f) * 2.2f).pow(2f))
                val spec = bandLerp(s, abs(u - 0.5f) * 2f)
                val plasma = sin(u * 9f + t * 1.6f + depth * 6f) * 18f +
                    cos(u * 16f - t * 2.1f - depth * 4f) * 9f
                val lift = (28f + 85f * spec + 35f * s.bass) * ridgeEnv + plasma * (0.6f + 0.6f * s.mid)
                val y = yBase - lift * persp
                if (c == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(hue, alpha, 0.92f), width)
        }
    }

    // 4: Aurora Veil — sweeping vertical/angled curtain contours with harmonic folds
    private fun drawAuroraVeil(p: Plot, t: Float, s: Signal) {
        val curtains = 16
        val steps = 48
        val baseHue = 135f + sin(t * 0.25f) * 45f + s.mid * 30f

        for (c in 0 until curtains) {
            val uC = c.toFloat() / (curtains - 1).toFloat()
            val xBase = 55f + uC * (W - 110f)
            val band = bandLerp(s, uC)
            val hue = baseHue + c * 9f + band * 55f
            val alpha = clamp01(0.32f + 0.48f * band + 0.18f * s.treble)
            val width = 1.8f + 2.2f * band

            for (i in 0..steps) {
                val v = i.toFloat() / steps.toFloat()
                val y = 20f + v * (H - 40f)
                val fold1 = sin(v * 5.5f + t * 1.3f + uC * 4.5f) * (34f + 42f * s.bass)
                val fold2 = cos(v * 11f - t * 1.8f + uC * 9f) * (14f + 24f * s.mid)
                val ripple = waveLerp(s, v) * (14f + 28f * band)
                val x = xBase + fold1 + fold2 + ripple
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(hue, alpha, 0.88f), width)
        }
    }

    // =========================================================================
    // FAMILY 2 (5..9): ELECTRIC LIGHTNING FILAMENTS
    // =========================================================================

    // 5: Tesla Arc — opposing orbiting electrodes firing multi-forked bolts & corona tendrils
    private fun drawTeslaArc(p: Plot, t: Float, s: Signal) {
        val lx = 110f + cos(t * 1.1f) * 35f
        val ly = CY + sin(t * 1.4f) * 110f
        val rx = W - 110f + cos(t * 1.0f + PIF) * 35f
        val ry = CY + sin(t * 1.3f + 1.8f) * 110f

        val baseHue = 195f + t * 25f + s.treble * 45f
        val boltCount = 7
        for (b in 0 until boltCount) {
            val u = b.toFloat() / (boltCount - 1).toFloat()
            val band = bandLerp(s, u)
            val amp = 32f + 55f * (0.35f + 0.65f * s.bass) + 35f * band
            val col = p.ink(baseHue + b * 14f, clamp01(0.45f + 0.5f * band + 0.15f * s.beat), 0.9f)
            val w = 1.5f + 2.2f * band + 0.8f * s.bass
            drawLightningBolt(p, lx, ly, rx, ry, 24, amp, b * 3.7f, t, s, col, w)

            // Branching forks from midpoints
            val fx = lx + (rx - lx) * (0.25f + 0.5f * hash1(b + 11f))
            val fy = ly + (ry - ly) * (0.25f + 0.5f * hash1(b + 11f))
            val tx = fx + cos(b * 2.1f + t * 2.3f) * (110f + 90f * band)
            val ty = fy + sin(b * 2.1f + t * 2.3f) * (110f + 90f * band)
            val fCol = p.ink(baseHue + 35f + b * 10f, clamp01(0.32f + 0.45f * band), 0.85f)
            drawLightningBolt(p, fx, fy, tx, ty, 12, 22f + 28f * band, b * 9.1f, t * 1.2f, s, fCol, 1.4f + band)
        }

        val coreCol = p.ink(baseHue, 0.85f, 0.7f)
        p.circle(lx, ly, 18f + 18f * s.bass, coreCol, 0f)
        p.circle(rx, ry, 18f + 18f * s.bass, coreCol, 0f)
        p.circle(lx, ly, 32f + 24f * s.beat, p.ink(baseHue + 20f, 0.5f, 0.9f), 2.5f)
        p.circle(rx, ry, 32f + 24f * s.beat, p.ink(baseHue + 20f, 0.5f, 0.9f), 2.5f)
    }

    // 6: Jacob's Ladder — climbing plasma arcs rising between tilted vertical rails
    private fun drawJacobsLadder(p: Plot, t: Float, s: Signal) {
        val railTopHalf = 285f
        val railBotHalf = 115f
        val railCol = p.ink(210f + t * 12f, 0.75f, 0.5f)
        p.line(CX - railBotHalf, H - 30f, CX - railTopHalf, 30f, railCol, 3.2f)
        p.line(CX + railBotHalf, H - 30f, CX + railTopHalf, 30f, railCol, 3.2f)

        val arcs = 9
        val baseHue = 175f + t * 20f
        for (a in 0 until arcs) {
            val phase = fract(a.toFloat() / arcs.toFloat() + (t * 0.28f + s.midTime * 0.12f))
            val y = (H - 35f) - phase * (H - 70f)
            val halfSpan = railBotHalf + phase * (railTopHalf - railBotHalf)
            val band = bandLerp(s, phase)
            val bow = 26f + 48f * band + 24f * s.bass
            val x1 = CX - halfSpan
            val x2 = CX + halfSpan
            val col = p.ink(baseHue + phase * 110f, clamp01(0.45f + 0.5f * band + 0.15f * (1f - phase)), 0.92f)
            val w = 1.6f + 2.4f * band + 0.7f * s.beat

            val segs = 22
            p.begin(x1, y)
            for (i in 1 until segs) {
                val u = i.toFloat() / segs.toFloat()
                val env = sin(u * PIF)
                val jitter = (smoothNoise(u * 12f + t * 15f + a * 5f) - 0.5f) * (28f + 45f * s.treble)
                val wv = waveLerp(s, u) * 24f * band
                val px = x1 + (x2 - x1) * u
                val py = y - bow * env + jitter * env + wv
                p.to(px, py)
            }
            p.to(x2, y)
            p.stroke(col, w)

            p.circle(x1, y, 5f + 6f * band, col, 0f)
            p.circle(x2, y, 5f + 6f * band, col, 0f)
        }
    }

    // 7: Orbital Discharge — central core shooting radial lightning streamers to outer ring nodes
    private fun drawOrbitalDischarge(p: Plot, t: Float, s: Signal) {
        val spokes = 16
        val baseHue = 260f + t * 24f + s.bass * 30f
        val coreR = 24f + 22f * s.bass + 12f * s.beat

        p.circle(CX, CY, coreR, p.ink(baseHue, 0.85f, 0.75f), 0f)
        p.circle(CX, CY, coreR + 14f, p.ink(baseHue + 30f, 0.55f, 0.95f), 2.5f)

        for (k in 0 until spokes) {
            val u = k.toFloat() / spokes.toFloat()
            val band = s.bands[(k * 2) % 32]
            val ang = u * TAU + (t * 0.45f + s.midTime * 0.2f)
            val reach = 195f + 95f * band + 40f * sin(t * 2.2f + k)
            val tx = CX + cos(ang) * reach * 1.32f
            val ty = CY + sin(ang) * reach * 0.86f
            val col = p.ink(baseHue + k * 12f + band * 35f, clamp01(0.4f + 0.55f * band), 0.92f)
            drawLightningBolt(p, CX, CY, tx, ty, 16, 20f + 34f * band + 16f * s.treble, k * 4.3f, t, s, col, 1.5f + 2.0f * band)
            p.circle(tx, ty, 4f + 6f * band, col, 0f)
        }
    }

    // 8: Spiderweb Surge — interconnected lightning mesh across drifting nodes
    private fun drawSpiderwebSurge(p: Plot, t: Float, s: Signal) {
        val ring1 = 8
        val ring2 = 12
        val baseHue = 185f + t * 18f

        // Compute inner & outer ring nodes inline without allocating arrays
        for (i in 0 until ring1) {
            val u1 = i.toFloat() / ring1.toFloat()
            val a1 = u1 * TAU + t * 0.4f
            val r1 = 105f + 28f * sin(t * 1.7f + i) + 30f * s.bass
            val x1 = CX + cos(a1) * r1 * 1.25f
            val y1 = CY + sin(a1) * r1 * 0.82f

            val aNext = ((i + 1).toFloat() / ring1.toFloat()) * TAU + t * 0.4f
            val rNext = 105f + 28f * sin(t * 1.7f + (i + 1) % ring1) + 30f * s.bass
            val xNext = CX + cos(aNext) * rNext * 1.25f
            val yNext = CY + sin(aNext) * rNext * 0.82f

            val b = s.bands[(i * 4) % 32]
            val col = p.ink(baseHue + i * 15f, clamp01(0.4f + 0.55f * b), 0.9f)
            drawLightningBolt(p, x1, y1, xNext, yNext, 10, 14f + 22f * b, i * 2.1f, t, s, col, 1.5f + 1.8f * b)
            p.circle(x1, y1, 4f + 5f * b, col, 0f)
        }

        for (j in 0 until ring2) {
            val u2 = j.toFloat() / ring2.toFloat()
            val a2 = u2 * TAU - t * 0.25f
            val r2 = 235f + 35f * cos(t * 1.3f + j * 1.4f) + 35f * s.mid
            val x2 = CX + cos(a2) * r2 * 1.45f
            val y2 = CY + sin(a2) * r2 * 0.88f

            val iInner = (j * ring1) / ring2
            val a1 = (iInner.toFloat() / ring1.toFloat()) * TAU + t * 0.4f
            val r1 = 105f + 28f * sin(t * 1.7f + iInner) + 30f * s.bass
            val x1 = CX + cos(a1) * r1 * 1.25f
            val y1 = CY + sin(a1) * r1 * 0.82f

            val b = s.bands[(j * 2 + 8) % 32]
            val col = p.ink(baseHue + 60f + j * 10f, clamp01(0.35f + 0.55f * b + 0.15f * s.beat), 0.88f)
            drawLightningBolt(p, x1, y1, x2, y2, 12, 16f + 26f * b + 12f * s.treble, j * 5.7f, t * 1.1f, s, col, 1.4f + 1.8f * b)
            p.circle(x2, y2, 4.5f + 5.5f * b, col, 0f)
        }
    }

    // 9: Ball Lightning — roaming energy sphere trailing ground strikes to frame borders
    private fun drawBallLightning(p: Plot, t: Float, s: Signal) {
        val bx = CX + sin(t * 0.85f) * 240f + cos(t * 1.9f) * 65f
        val by = CY + cos(t * 1.15f) * 125f + sin(t * 2.3f) * 40f
        val baseHue = 45f + t * 30f + s.bass * 40f
        val ballR = 30f + 22f * s.bass + 12f * s.beat

        // Ground strikes to 10 anchor points around frame perimeter
        val strikes = 10
        for (i in 0 until strikes) {
            val u = i.toFloat() / strikes.toFloat()
            val ang = u * TAU + sin(t * 0.6f + i) * 0.35f
            val ax = CX + cos(ang) * 465f
            val ay = CY + sin(ang) * 255f
            val band = s.bands[(i * 3) % 32]
            val col = p.ink(baseHue + i * 18f, clamp01(0.35f + 0.58f * band), 0.92f)
            drawLightningBolt(p, bx, by, ax, ay, 18, 26f + 42f * band + 18f * s.treble, i * 6.3f, t, s, col, 1.4f + 2.2f * band)
        }

        // Internal swirling plasma arcs inside the ball
        for (k in 0 until 5) {
            val a1 = t * 3.2f + k * 1.25f
            val a2 = a1 + PIF * 0.85f
            val x1 = bx + cos(a1) * ballR * 0.85f
            val y1 = by + sin(a1) * ballR * 0.85f
            val x2 = bx + cos(a2) * ballR * 0.85f
            val y2 = by + sin(a2) * ballR * 0.85f
            val c = p.ink(baseHue + 160f + k * 20f, 0.85f, 0.85f)
            drawLightningBolt(p, x1, y1, x2, y2, 8, 12f + 16f * s.mid, k * 2.7f, t * 1.5f, s, c, 2.0f)
        }

        p.circle(bx, by, ballR, p.ink(baseHue, 0.75f, 0.7f), 0f)
        p.circle(bx, by, ballR + 12f, p.ink(baseHue + 25f, 0.55f, 0.95f), 2.8f)
    }

    // =========================================================================
    // FAMILY 3 (10..14): TWISTING DNA PARTICLE FOUNTAINS
    // =========================================================================

    // 10: Helix Cascade — vertical double helix with base-pair rungs & rising particle fountain
    private fun drawHelixCascade(p: Plot, t: Float, s: Signal) {
        val steps = 52
        val baseHue = 165f + t * 20f
        val twistRate = 3.2f + 1.5f * s.mid
        val amp = 115f + 55f * s.bass

        // Strand A & B
        for (strand in 0..1) {
            val phaseOff = if (strand == 0) 0f else PIF
            val col = p.ink(baseHue + strand * 135f, 0.88f, 0.9f)
            for (i in 0..steps) {
                val v = i.toFloat() / steps.toFloat()
                val y = H - 25f - v * (H - 50f)
                val band = bandLerp(s, v)
                val ang = v * TAU * twistRate - t * 2.8f + phaseOff
                val x = CX + sin(ang) * (amp + 35f * band)
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(col, 2.8f + 1.4f * s.bass)
        }

        // Base-pair rungs
        val rungs = 18
        for (r in 0 until rungs) {
            val v = (r.toFloat() + 0.5f) / rungs.toFloat()
            val y = H - 25f - v * (H - 50f)
            val band = bandLerp(s, v)
            val ang = v * TAU * twistRate - t * 2.8f
            val x1 = CX + sin(ang) * (amp + 35f * band)
            val x2 = CX + sin(ang + PIF) * (amp + 35f * band)
            val depth = cos(ang)
            val alpha = clamp01(0.32f + 0.48f * band + 0.15f * abs(depth))
            val col = p.ink(baseHue + v * 110f, alpha, 0.85f)
            p.line(x1, y, x2, y, col, 1.5f + 1.8f * band)
            p.circle(x1, y, 4f + 4.5f * band, col, 0f)
            p.circle(x2, y, 4f + 4.5f * band, col, 0f)
        }

        // Buoyant fountain particles
        val particles = 38
        for (i in 0 until particles) {
            val seed = i.toFloat()
            val life = fract(t * (0.32f + 0.18f * hash1(seed)) + hash1(seed + 41f))
            val side = if (i % 2 == 0) 1f else -1f
            val band = s.bands[i % 32]
            val spread = (65f + 280f * life) * (0.7f + 0.7f * band + 0.4f * s.treble)
            val px = CX + side * spread * (0.4f + 0.6f * hash1(seed + 19f)) + sin(t * 2f + seed) * 24f
            val py = H - 20f - life * (H - 40f)
            val alpha = clamp01(sin(life * PIF) * (0.55f + 0.45f * band))
            p.circle(px, py, 2.5f + 4.5f * band, p.ink(baseHue + life * 140f, alpha, 0.92f), 0f)
        }
    }

    // 11: Torus Braid — 3D rotating toroidal double helix shedding tangential sparks
    private fun drawTorusBraid(p: Plot, t: Float, s: Signal) {
        val steps = 84
        val majorR = 165f + 30f * s.bass
        val minorR = 56f + 26f * s.mid
        val baseHue = 290f + t * 22f
        val rot = t * 0.75f

        for (strand in 0..1) {
            val off = if (strand == 0) 0f else PIF
            for (i in 0..steps) {
                val u = (i.toFloat() / steps.toFloat()) * TAU
                val v = u * 6f - t * 3.0f + off
                val band = bandLerp(s, i.toFloat() / steps.toFloat())
                val mr = minorR + 22f * band
                val r3 = majorR + cos(v) * mr
                val x3 = cos(u + rot) * r3
                val y3 = sin(u + rot) * r3 * 0.62f + sin(v) * mr * 0.68f
                val px = CX + x3 * 1.15f
                val py = CY + y3 * 0.95f
                if (i == 0) p.begin(px, py) else p.to(px, py)
            }
            p.stroke(p.ink(baseHue + strand * 140f, 0.85f, 0.9f), 2.5f + 1.5f * s.bass)
        }

        // Shedding tangential spark particles
        val sparks = 48
        for (k in 0 until sparks) {
            val u = (k.toFloat() / sparks.toFloat()) * TAU + rot
            val band = s.bands[k % 32]
            val age = fract(t * 0.75f + hash1(k.toFloat() * 3.1f))
            val radial = majorR + minorR + age * (95f + 140f * band + 60f * s.beat)
            val sx = CX + cos(u + age * 0.6f) * radial * 1.25f
            val sy = CY + sin(u + age * 0.6f) * radial * 0.78f
            val alpha = clamp01((1f - age) * (0.5f + 0.5f * band))
            p.circle(sx, sy, 2.8f + 4.2f * band, p.ink(baseHue + k * 6f, alpha, 0.95f), 0f)
        }
    }

    // 12: Twin Fountain — two counter-twisting diagonal DNA streams arcing from bottom corners
    private fun drawTwinFountain(p: Plot, t: Float, s: Signal) {
        val segs = 40
        val baseHue = 25f + t * 24f

        for (side in 0..1) {
            val dir = if (side == 0) 1f else -1f
            val startX = if (side == 0) 70f else W - 70f
            val startY = H - 30f

            for (strand in 0..1) {
                val pOff = if (strand == 0) 0f else PIF
                for (i in 0..segs) {
                    val u = i.toFloat() / segs.toFloat()
                    val band = bandLerp(s, u)
                    val cx = startX + dir * u * 520f
                    val cy = startY - sin(u * PIF * 0.85f) * (360f + 75f * s.bass) - u * 45f
                    val twist = sin(u * 14f - t * 3.6f + pOff) * (24f + 30f * band)
                    val px = cx + twist * 0.45f
                    val py = cy + twist
                    if (i == 0) p.begin(px, py) else p.to(px, py)
                }
                p.stroke(p.ink(baseHue + side * 120f + strand * 55f, 0.86f, 0.9f), 2.4f + 1.2f * s.mid)
            }
        }

        // Parabolic fountain droplets
        val drops = 44
        for (d in 0 until drops) {
            val side = if (d % 2 == 0) 1f else -1f
            val life = fract(t * 0.55f + hash1(d * 5.7f))
            val band = s.bands[d % 32]
            val sx = if (side > 0f) 70f else W - 70f
            val vx = side * (360f + 260f * hash1(d + 13f))
            val vy = -(420f + 180f * band + 90f * s.bass)
            val px = sx + vx * life
            val py = (H - 30f) + vy * life + 390f * life * life
            val alpha = clamp01(sin(life * PIF) * (0.55f + 0.45f * band))
            p.circle(px, py, 2.5f + 4.5f * band, p.ink(baseHue + d * 8f, alpha, 0.92f), 0f)
        }
    }

    // 13: Vortex Spire — conical ascending DNA spiral with orbital particle rings
    private fun drawVortexSpire(p: Plot, t: Float, s: Signal) {
        val steps = 68
        val baseHue = 195f + t * 20f

        for (strand in 0..1) {
            val off = if (strand == 0) 0f else PIF
            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val y = H - 30f - u * (H - 65f)
                val band = bandLerp(s, u)
                val rad = 28f + u * (240f + 65f * s.bass) + 32f * band
                val ang = u * TAU * 4.2f - t * 2.6f + off
                val px = CX + cos(ang) * rad * 1.25f
                val py = y + sin(ang) * rad * 0.16f
                if (i == 0) p.begin(px, py) else p.to(px, py)
            }
            p.stroke(p.ink(baseHue + strand * 150f, 0.88f, 0.92f), 2.5f + 1.5f * s.mid)
        }

        // Orbital particle rings per frequency band
        for (b in 0 until 32) {
            val u = b.toFloat() / 31f
            val band = s.bands[b]
            val y = H - 35f - u * (H - 75f)
            val rad = 28f + u * (240f + 65f * s.bass) + 32f * band
            val ang = u * TAU * 4.2f - t * 2.6f + b * 0.4f
            val px = CX + cos(ang) * rad * 1.25f
            val py = y + sin(ang) * rad * 0.16f
            val px2 = CX + cos(ang + PIF) * rad * 1.25f
            val py2 = y + sin(ang + PIF) * rad * 0.16f
            val col = p.ink(baseHue + b * 7f, clamp01(0.45f + 0.55f * band), 0.9f)
            p.circle(px, py, 3f + 5.5f * band, col, 0f)
            p.circle(px2, py2, 3f + 5.5f * band, col, 0f)
        }
    }

    // 14: Cradle Ribbons — horizontal sweeping DNA double-wave with antinode plumes
    private fun drawCradleRibbons(p: Plot, t: Float, s: Signal) {
        val steps = 64
        val baseHue = 315f + t * 18f

        for (strand in 0..1) {
            val off = if (strand == 0) 0f else PIF
            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val x = 35f + u * (W - 70f)
                val band = bandLerp(s, u)
                val ang = u * TAU * 3.0f - t * 2.5f + off
                val y = CY + sin(ang) * (75f + 65f * s.bass + 50f * band) + waveLerp(s, u) * 24f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(baseHue + strand * 115f, 0.88f, 0.9f), 2.8f + 1.5f * s.bass)
        }

        // Antinode vertical plumes
        val plumes = 32
        for (i in 0 until plumes) {
            val u = i.toFloat() / (plumes - 1).toFloat()
            val x = 35f + u * (W - 70f)
            val band = s.bands[i]
            val ang = u * TAU * 3.0f - t * 2.5f
            val y1 = CY + sin(ang) * (75f + 65f * s.bass + 50f * band)
            val y2 = CY + sin(ang + PIF) * (75f + 65f * s.bass + 50f * band)
            val col = p.ink(baseHue + i * 9f, clamp01(0.38f + 0.55f * band), 0.9f)
            p.line(x, y1, x, y2, col, 1.4f + 1.6f * band)

            val life = fract(t * 0.65f + i * 0.13f)
            val pyUp = y1 - life * (45f + 95f * band + 35f * s.treble)
            val pyDn = y2 + life * (45f + 95f * band + 35f * s.treble)
            val pAlpha = clamp01((1f - life) * (0.5f + 0.5f * band))
            p.circle(x, pyUp, 2.5f + 4f * band, p.ink(baseHue + i * 9f + 40f, pAlpha, 0.92f), 0f)
            p.circle(x, pyDn, 2.5f + 4f * band, p.ink(baseHue + i * 9f + 40f, pAlpha, 0.92f), 0f)
        }
    }

    // =========================================================================
    // FAMILY 4 (15..19): PARAMETRIC BUTTERFLY CURVES
    // =========================================================================

    private fun butterflyR(theta: Float, wingMod: Float): Float {
        val s5 = sin(theta / 12f)
        return exp(cos(theta)) - (2f + 0.55f * wingMod) * cos(4f * theta) + s5 * s5 * s5 * s5 * s5
    }

    // 15: Monarch Epicycle — layered Temple Fay butterfly wings pulsing with bands & bass
    private fun drawMonarchEpicycle(p: Plot, t: Float, s: Signal) {
        val layers = 5
        val steps = 140
        val baseHue = 22f + t * 18f
        val flap = 0.82f + 0.18f * sin(t * 3.2f) + 0.22f * s.bass

        for (l in 0 until layers) {
            val scale = (54f + l * 10f) * flap * (1f + 0.15f * s.bands[l * 5])
            val rot = sin(t * 0.7f + l * 0.2f) * 0.18f
            val cr = cos(rot)
            val sr = sin(rot)
            val band = s.bands[(l * 6) % 32]
            val hue = baseHue + l * 28f + band * 30f
            val alpha = clamp01(0.45f + 0.45f * band + 0.15f * (1f - l / 5f))

            for (i in 0..steps) {
                val th = (i.toFloat() / steps.toFloat()) * TAU * 2f
                val b = bandLerp(s, (i % 64) / 63f)
                val r = butterflyR(th, s.mid) * scale * (1f + 0.09f * b)
                // Classic orientation: wings spread left/right
                val bx = sin(th) * r
                val by = -cos(th) * r
                val x = CX + bx * cr - by * sr
                val y = CY + bx * sr + by * cr + 20f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(hue, alpha, 0.92f), 1.8f + 1.8f * band)
        }
    }

    // 16: Prism Swallowtail — twin orbiting tilted parametric butterflies with echo trails
    private fun drawPrismSwallowtail(p: Plot, t: Float, s: Signal) {
        val steps = 96
        val baseHue = 190f + t * 22f

        for (pair in 0..1) {
            val orbitAng = t * 0.65f + pair * PIF
            val cx = CX + cos(orbitAng) * (175f + 45f * s.mid)
            val cy = CY + sin(orbitAng) * (75f + 35f * s.bass)
            val tilt = orbitAng + PIF * 0.5f

            for (echo in 0..2) {
                val eScale = (38f - echo * 6f) * (0.9f + 0.25f * s.bass)
                val thShift = t * 1.4f - echo * 0.22f
                val band = s.bands[(pair * 12 + echo * 4) % 32]
                val hue = baseHue + pair * 145f + echo * 22f
                val alpha = clamp01((0.85f - echo * 0.22f) * (0.65f + 0.35f * band))

                for (i in 0..steps) {
                    val th = (i.toFloat() / steps.toFloat()) * TAU * 2f
                    val r = (exp(cos(th + thShift * 0.1f)) - 2f * cos(4f * th) + sin(th / 6f).pow(3f)) * eScale
                    val lx = sin(th) * r * (1f + 0.12f * s.treble)
                    val ly = -cos(th) * r * 0.88f
                    val px = cx + lx * cos(tilt) - ly * sin(tilt)
                    val py = cy + lx * sin(tilt) + ly * cos(tilt)
                    if (i == 0) p.begin(px, py) else p.to(px, py)
                }
                p.stroke(p.ink(hue, alpha, 0.9f), 2.2f - echo * 0.4f + band)
            }
        }
    }

    // 17: Kaleido Papillon — 6-fold radial mandala of morphing butterflies
    private fun drawKaleidoPapillon(p: Plot, t: Float, s: Signal) {
        val petals = 6
        val steps = 64
        val baseHue = 285f + t * 20f

        for (k in 0 until petals) {
            val pAng = (k.toFloat() / petals.toFloat()) * TAU + t * 0.35f
            val dist = 125f + 35f * sin(t * 1.5f + k) + 45f * s.bass
            val cx = CX + cos(pAng) * dist * 1.35f
            val cy = CY + sin(pAng) * dist * 0.85f
            val band = s.bands[(k * 5) % 32]
            val scale = 24f + 12f * band + 8f * s.mid
            val hue = baseHue + k * 48f + s.treble * 40f

            for (i in 0..steps) {
                val th = (i.toFloat() / steps.toFloat()) * TAU
                val r = butterflyR(th, s.beat) * scale
                val lx = sin(th) * r
                val ly = -cos(th) * r
                val rot = pAng + PIF * 0.5f
                val px = cx + lx * cos(rot) - ly * sin(rot)
                val py = cy + lx * sin(rot) + ly * cos(rot)
                if (i == 0) p.begin(px, py) else p.to(px, py)
            }
            p.stroke(p.ink(hue, clamp01(0.55f + 0.45f * band), 0.9f), 1.8f + 1.6f * band)
        }

        // Center hub butterfly
        val hubScale = 30f + 16f * s.bass
        for (i in 0..72) {
            val th = (i.toFloat() / 72f) * TAU
            val r = butterflyR(th, s.treble) * hubScale
            val px = CX + sin(th) * r
            val py = CY - cos(th) * r
            if (i == 0) p.begin(px, py) else p.to(px, py)
        }
        p.stroke(p.ink(baseHue + 180f, 0.9f, 0.85f), 2.4f + s.beat)
    }

    // 18: Superformula Moth — Gielis superformula moth silhouette with pulsing eyespots
    private fun drawSuperformulaMoth(p: Plot, t: Float, s: Signal) {
        val layers = 4
        val steps = 110
        val baseHue = 140f + t * 18f
        val m = 6f + 2f * sin(t * 0.4f)
        val n1 = 0.6f + 0.3f * s.bass
        val n2 = 1.2f + 0.6f * s.mid
        val n3 = 1.6f + 0.7f * s.treble

        for (l in 0 until layers) {
            val scale = (175f - l * 28f) * (0.9f + 0.22f * s.bass)
            val band = s.bands[l * 7]
            val hue = baseHue + l * 36f
            val alpha = clamp01(0.50f + 0.45f * band)

            for (i in 0..steps) {
                val th = (i.toFloat() / steps.toFloat()) * TAU
                val t1 = abs(cos(m * th * 0.25f)).pow(n2)
                val t2 = abs(sin(m * th * 0.25f)).pow(n3)
                val rSuper = (t1 + t2).pow(-1f / n1).coerceIn(0f, 2.2f)
                val wingEnv = 0.75f + 0.35f * sin(th * 2f + PIF * 0.5f)
                val r = rSuper * wingEnv * scale * (1f + 0.08f * bandLerp(s, i.toFloat() / steps.toFloat()))
                val px = CX + cos(th) * r * 1.25f
                val py = CY + sin(th) * r * 0.88f
                if (i == 0) p.begin(px, py) else p.to(px, py)
            }
            p.stroke(p.ink(hue, alpha, 0.9f), 2.2f + 1.4f * band)
        }

        // Wing eyespots
        val spotX = 145f + 35f * s.bass
        val spotY = 55f + 20f * sin(t * 1.6f)
        val spotR = 18f + 18f * s.treble + 10f * s.beat
        val spotCol = p.ink(baseHue + 170f, 0.85f, 0.92f)
        p.circle(CX - spotX, CY - spotY, spotR, spotCol, 2.6f)
        p.circle(CX + spotX, CY - spotY, spotR, spotCol, 2.6f)
        p.circle(CX - spotX, CY - spotY, spotR * 0.45f, spotCol, 0f)
        p.circle(CX + spotX, CY - spotY, spotR * 0.45f, spotCol, 0f)
    }

    // 19: Origami Flutter — crisp faceted polygonal butterfly tumbling along figure-8 path
    private fun drawOrigamiFlutter(p: Plot, t: Float, s: Signal) {
        val baseHue = 40f + t * 24f
        val fx = CX + sin(t * 0.7f) * 165f
        val fy = CY + sin(t * 1.4f) * 65f
        val rot = cos(t * 0.7f) * 0.35f
        val cr = cos(rot)
        val sr = sin(rot)

        val rings = 4
        val verts = 24
        for (r in 0 until rings) {
            val scale = (62f - r * 11f) * (0.88f + 0.28f * s.bass)
            val band = s.bands[(r * 8) % 32]
            val hue = baseHue + r * 35f + band * 30f

            for (i in 0..verts) {
                val th = (i.toFloat() / verts.toFloat()) * TAU * 2f
                val rad = butterflyR(th, s.mid) * scale
                val lx = sin(th) * rad
                val ly = -cos(th) * rad
                val px = fx + lx * cr - ly * sr
                val py = fy + lx * sr + ly * cr
                if (i == 0) p.begin(px, py) else p.to(px, py)

                if (r == 0 && i % 3 == 0 && i < verts) {
                    p.line(fx, fy, px, py, p.ink(hue + 90f, clamp01(0.3f + 0.45f * band), 0.85f), 1.4f)
                }
            }
            p.stroke(p.ink(hue, clamp01(0.55f + 0.4f * band), 0.92f), 2.2f + 1.4f * band)
        }
    }

    // =========================================================================
    // FAMILY 5 (20..24): DANCING FIREWORK PINWHEELS
    // =========================================================================

    // 20: Chrysanthemum Spin — multi-arm spinning pinwheel launching curved sparkler arcs
    private fun drawChrysanthemumSpin(p: Plot, t: Float, s: Signal) {
        val arms = 18
        val segs = 14
        val baseHue = t * 28f
        val spin = (t * 1.2f + s.midTime * 0.8f)

        for (a in 0 until arms) {
            val band = s.bands[(a * 31) / arms]
            val baseAng = (a.toFloat() / arms.toFloat()) * TAU + spin
            val reach = (165f + 145f * band + 60f * s.bass)
            val curl = 0.65f + 0.45f * sin(t * 1.4f + a * 0.5f)
            val hue = baseHue + a * 18f

            p.begin(CX, CY)
            var tipX = CX
            var tipY = CY
            for (i in 1..segs) {
                val u = i.toFloat() / segs.toFloat()
                val ang = baseAng + u * curl
                val r = u * reach
                tipX = CX + cos(ang) * r * 1.25f
                tipY = CY + sin(ang) * r * 0.88f
                p.to(tipX, tipY)
            }
            val col = p.ink(hue, clamp01(0.42f + 0.55f * band), 0.92f)
            p.stroke(col, 1.6f + 2.0f * band)
            p.circle(tipX, tipY, 3.5f + 5.5f * band + 3f * s.beat, col, 0f)
        }
        p.circle(CX, CY, 14f + 14f * s.bass, p.ink(baseHue + 180f, 0.85f, 0.7f), 0f)
    }

    // 21: Spiral Catherine — counter-rotating concentric wheels mapped to all 32 bands
    private fun drawSpiralCatherine(p: Plot, t: Float, s: Signal) {
        val baseHue = 300f + t * 24f

        // Inner fast wheel (16 arms)
        for (i in 0 until 16) {
            val band = s.bands[i]
            val ang = (i.toFloat() / 16f) * TAU + t * 2.4f
            val rIn = 18f + 12f * s.bass
            val rOut = 95f + 85f * band
            p.begin(CX + cos(ang) * rIn, CY + sin(ang) * rIn)
            p.to(CX + cos(ang + 0.35f) * (rIn + rOut) * 0.55f, CY + sin(ang + 0.35f) * (rIn + rOut) * 0.55f)
            val tx = CX + cos(ang + 0.75f) * rOut * 1.2f
            val ty = CY + sin(ang + 0.75f) * rOut * 0.9f
            p.to(tx, ty)
            val col = p.ink(baseHue + i * 11f, clamp01(0.45f + 0.55f * band), 0.92f)
            p.stroke(col, 1.8f + 1.8f * band)
            p.circle(tx, ty, 3f + 4.5f * band, col, 0f)
        }

        // Outer counter-rotating wheel (16 arms)
        for (i in 0 until 16) {
            val band = s.bands[16 + i]
            val ang = (i.toFloat() / 16f) * TAU - t * 1.15f
            val rStart = 125f + 25f * s.mid
            val rEnd = 225f + 95f * band + 35f * s.treble
            val sx = CX + cos(ang) * rStart * 1.25f
            val sy = CY + sin(ang) * rStart * 0.85f
            val mx = CX + cos(ang - 0.3f) * ((rStart + rEnd) * 0.52f) * 1.25f
            val my = CY + sin(ang - 0.3f) * ((rStart + rEnd) * 0.52f) * 0.85f
            val ex = CX + cos(ang - 0.65f) * rEnd * 1.25f
            val ey = CY + sin(ang - 0.65f) * rEnd * 0.85f
            val col = p.ink(baseHue + 160f + i * 11f, clamp01(0.4f + 0.55f * band), 0.9f)
            p.begin(sx, sy)
            p.to(mx, my)
            p.to(ex, ey)
            p.stroke(col, 1.6f + 2.0f * band)
            p.circle(ex, ey, 3.5f + 5f * band, col, 0f)
        }
    }

    // 22: Starburst Carousel — 5 orbiting satellite pinwheels dancing around a central hub
    private fun drawStarburstCarousel(p: Plot, t: Float, s: Signal) {
        val wheels = 5
        val armsPerWheel = 8
        val baseHue = 15f + t * 22f

        for (w in 0 until wheels) {
            val orbitAng = (w.toFloat() / wheels.toFloat()) * TAU + t * 0.55f
            val orbitR = 165f + 45f * sin(t * 1.2f + w) + 35f * s.bass
            val wx = CX + cos(orbitAng) * orbitR * 1.35f
            val wy = CY + sin(orbitAng) * orbitR * 0.85f
            val spin = t * (2.2f + 0.3f * w) * (if (w % 2 == 0) 1f else -1f)

            for (a in 0 until armsPerWheel) {
                val band = s.bands[(w * 6 + a) % 32]
                val ang = (a.toFloat() / armsPerWheel.toFloat()) * TAU + spin
                val armLen = 58f + 68f * band + 22f * s.mid
                val mx = wx + cos(ang + 0.32f) * armLen * 0.55f
                val my = wy + sin(ang + 0.32f) * armLen * 0.55f
                val tx = wx + cos(ang + 0.7f) * armLen
                val ty = wy + sin(ang + 0.7f) * armLen
                val col = p.ink(baseHue + w * 65f + a * 10f, clamp01(0.45f + 0.52f * band), 0.92f)
                p.begin(wx, wy)
                p.to(mx, my)
                p.to(tx, ty)
                p.stroke(col, 1.6f + 1.8f * band)
                p.circle(tx, ty, 3f + 4f * band, col, 0f)
            }
            p.circle(wx, wy, 9f + 9f * s.beat, p.ink(baseHue + w * 65f, 0.85f, 0.75f), 0f)
        }
    }

    // 23: Comet Pinwheel — sweeping vortex arms curling into secondary mini-spirals
    private fun drawCometPinwheel(p: Plot, t: Float, s: Signal) {
        val arms = 12
        val segs = 22
        val baseHue = 205f + t * 25f
        val spin = t * 1.05f

        for (a in 0 until arms) {
            val band = s.bands[(a * 31) / arms]
            val ang0 = (a.toFloat() / arms.toFloat()) * TAU + spin
            val reach = 185f + 115f * band + 45f * s.bass
            val hue = baseHue + a * 24f

            p.begin(CX, CY)
            var px = CX
            var py = CY
            for (i in 1..segs) {
                val u = i.toFloat() / segs.toFloat()
                val mainAng = ang0 + u * 1.35f
                val r = u * reach
                val hookR = max(0f, u - 0.65f) * (55f + 45f * s.treble)
                val hookAng = u * 14f + t * 3f
                px = CX + cos(mainAng) * r * 1.28f + cos(hookAng) * hookR
                py = CY + sin(mainAng) * r * 0.84f + sin(hookAng) * hookR
                p.to(px, py)
            }
            val col = p.ink(hue, clamp01(0.45f + 0.52f * band), 0.9f)
            p.stroke(col, 1.8f + 2.0f * band)
            p.circle(px, py, 4f + 5.5f * band, col, 0f)
        }
    }

    // 24: Grand Finale Wheel — layered mandala turbine, mid bursts, and Roman-candle arcs
    private fun drawGrandFinaleWheel(p: Plot, t: Float, s: Signal) {
        val baseHue = t * 32f

        // Inner rapid turbine
        for (i in 0 until 12) {
            val band = s.bands[i]
            val ang = (i.toFloat() / 12f) * TAU + t * 2.8f
            val r = 75f + 55f * band + 25f * s.bass
            val tx = CX + cos(ang) * r * 1.2f
            val ty = CY + sin(ang) * r * 0.9f
            val col = p.ink(baseHue + i * 20f, clamp01(0.55f + 0.45f * band), 0.92f)
            p.line(CX, CY, tx, ty, col, 2.0f + 1.8f * band)
            p.circle(tx, ty, 3.5f + 4f * band, col, 0f)
        }

        // Mid-ring chrysanthemum bursts
        val midNodes = 8
        for (m in 0 until midNodes) {
            val mAng = (m.toFloat() / midNodes.toFloat()) * TAU - t * 0.85f
            val mx = CX + cos(mAng) * (175f + 35f * s.mid) * 1.3f
            val my = CY + sin(mAng) * (175f + 35f * s.mid) * 0.85f
            val band = s.bands[8 + m * 2]
            val burstR = 36f + 44f * band + 18f * s.beat
            val col = p.ink(baseHue + 120f + m * 30f, clamp01(0.45f + 0.55f * band), 0.9f)
            for (sp in 0 until 6) {
                val sa = (sp.toFloat() / 6f) * TAU + t * 2.1f
                p.line(mx, my, mx + cos(sa) * burstR, my + sin(sa) * burstR, col, 1.5f + band)
            }
            p.circle(mx, my, 5f + 6f * band, col, 0f)
        }

        // Outer sweeping Roman-candle arcs
        val outerArcs = 10
        for (o in 0 until outerArcs) {
            val band = s.bands[22 + o]
            val startAng = (o.toFloat() / outerArcs.toFloat()) * TAU + t * 0.45f
            val rOut = 240f + 85f * band + 35f * s.treble
            val col = p.ink(baseHue + 220f + o * 24f, clamp01(0.38f + 0.55f * band), 0.92f)
            p.begin(CX + cos(startAng) * 195f * 1.32f, CY + sin(startAng) * 195f * 0.85f)
            for (k in 1..8) {
                val u = k.toFloat() / 8f
                val ang = startAng + u * 0.42f
                val r = 195f + u * (rOut - 195f)
                p.to(CX + cos(ang) * r * 1.32f, CY + sin(ang) * r * 0.85f)
            }
            p.stroke(col, 1.7f + 2.0f * band)
        }
    }
}
