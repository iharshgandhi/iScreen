package io.github.seancheung.airplayer.visualizer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal object Orbit {
    val names: List<String> = listOf(
        // 0..4: Spirographs
        "Hypotrochoid Lattice",
        "Epicycloid Crown",
        "Torsion Lissajous",
        "Gearwork Guilloche",
        "Pendulum Harmonograph",
        // 5..9: Fractal Flowers
        "Phyllotaxis Lotus",
        "Recursive Rose",
        "Koch Frost Bloom",
        "Bifurcating Lily",
        "Cardioid Orchid",
        // 10..14: Kaleidoscope Mandalas
        "Hexagonal Prism",
        "Octagonal Sacred Wheel",
        "Dodecagon Mirror",
        "Spiro-Mandala Lattice",
        "Triadic Stained Glass",
        // 15..19: Orbital Star Constellations
        "Keplerian Orrery",
        "Binary Pulsar Web",
        "Zodiac Astrolabe",
        "Vortex Galaxy",
        "Hyperbolic Starfield",
        // 20..24: Radial Spectrum Coronas
        "Solar Prominence",
        "Aurora Ribbons",
        "Chromatic Turbine",
        "Waveform Eclipse",
        "Supernova Shockwave"
    )

    private const val CX = 480f
    private const val CY = 270f
    private const val PI_F = PI.toFloat()
    private const val TAU = (PI * 2.0).toFloat()
    private const val GOLDEN_ANGLE = 2.3999632f

    fun draw(p: Plot, index: Int, t: Float, s: Signal) {
        when (index.coerceIn(0, 24)) {
            0 -> drawHypotrochoidLattice(p, t, s)
            1 -> drawEpicycloidCrown(p, t, s)
            2 -> drawTorsionLissajous(p, t, s)
            3 -> drawGearworkGuilloche(p, t, s)
            4 -> drawPendulumHarmonograph(p, t, s)
            5 -> drawPhyllotaxisLotus(p, t, s)
            6 -> drawRecursiveRose(p, t, s)
            7 -> drawKochFrostBloom(p, t, s)
            8 -> drawBifurcatingLily(p, t, s)
            9 -> drawCardioidOrchid(p, t, s)
            10 -> drawHexagonalPrism(p, t, s)
            11 -> drawOctagonalSacredWheel(p, t, s)
            12 -> drawDodecagonMirror(p, t, s)
            13 -> drawSpiroMandalaLattice(p, t, s)
            14 -> drawTriadicStainedGlass(p, t, s)
            15 -> drawKeplerianOrrery(p, t, s)
            16 -> drawBinaryPulsarWeb(p, t, s)
            17 -> drawZodiacAstrolabe(p, t, s)
            18 -> drawVortexGalaxy(p, t, s)
            19 -> drawHyperbolicStarfield(p, t, s)
            20 -> drawSolarProminence(p, t, s)
            21 -> drawAuroraRibbons(p, t, s)
            22 -> drawChromaticTurbine(p, t, s)
            23 -> drawWaveformEclipse(p, t, s)
            else -> drawSupernovaShockwave(p, t, s)
        }
    }

    // -------------------------------------------------------------------------
    // Shared zero-allocation math & geometry helpers
    // -------------------------------------------------------------------------

    private fun clamp01(v: Float): Float = min(1f, max(0f, v))

    private fun band(s: Signal, idx: Int): Float = clamp01(s.bands[idx and 31])

    private fun bandSmooth(s: Signal, fIdx: Float): Float {
        val wrapped = ((fIdx % 32f) + 32f) % 32f
        val i0 = wrapped.toInt() and 31
        val i1 = (i0 + 1) and 31
        val frac = wrapped - wrapped.toInt()
        val b0 = clamp01(s.bands[i0])
        val b1 = clamp01(s.bands[i1])
        return b0 + (b1 - b0) * frac
    }

    private fun wave(s: Signal, idx: Int): Float = min(1f, max(-1f, s.wave[idx and 255]))

    private fun drawPolygon(
        p: Plot,
        cx: Float,
        cy: Float,
        r: Float,
        sides: Int,
        rot: Float,
        color: Int,
        width: Float
    ) {
        val step = TAU / sides.toFloat()
        for (i in 0..sides) {
            val a = rot + i * step
            val x = cx + cos(a) * r
            val y = cy + sin(a) * r
            if (i == 0) p.begin(x, y) else p.to(x, y)
        }
        p.stroke(color, width)
    }

    // =========================================================================
    // FAMILY 1: SPIROGRAPHS (0..4)
    // =========================================================================

    // 0: Hypotrochoid Lattice - 3 nested inner-rolling spirograph ribbons
    private fun drawHypotrochoidLattice(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        for (layer in 0 until 3) {
            val lf = layer.toFloat()
            val bigR = 165f + lf * 36f + bass * (24f - lf * 4f)
            val r = 45f + lf * 18f + sin(t * (0.25f + lf * 0.07f)) * 8f
            val d = 62f + lf * 16f + mid * 35f + beat * 18f
            val ratio = (bigR - r) / r
            val steps = 160
            val phase = t * (0.35f - lf * 0.14f) * (if (layer % 2 == 0) 1f else -1f)
            val xStretch = 1.48f - lf * 0.08f
            val yStretch = 0.92f + lf * 0.04f

            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val theta = u * TAU * 3f + phase
                val b = bandSmooth(s, u * 32f + lf * 8f)
                val w = wave(s, (i * 256 / steps) + layer * 43) * (6f + treble * 14f)
                val dr = d + b * 24f + w
                val x = CX + ((bigR - r) * cos(theta) + dr * cos(ratio * theta)) * xStretch * 0.78f
                val y = CY + ((bigR - r) * sin(theta) - dr * sin(ratio * theta)) * yStretch * 0.78f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            val hue = t * 22f + lf * 95f + bass * 40f
            p.stroke(p.ink(hue, 0.78f + beat * 0.18f, 0.88f), 2.2f + (2 - layer) * 0.6f)
        }

        // Orbital nodes along outer ring
        val nodeCount = 12
        for (i in 0 until nodeCount) {
            val a = t * 0.45f + i.toFloat() * (TAU / nodeCount)
            val b = band(s, i * 2)
            val rad = 185f + b * 55f
            val nx = CX + cos(a) * rad * 1.38f
            val ny = CY + sin(a) * rad * 0.88f
            p.circle(nx, ny, 3.5f + b * 7f, p.ink(t * 22f + i * 30f, 0.85f, 0.9f), 0f)
        }
    }

    // 1: Epicycloid Crown - outer-rolling epitrochoids with radial frequency spokes
    private fun drawEpicycloidCrown(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        for (layer in 0 until 2) {
            val lf = layer.toFloat()
            val bigR = 110f + lf * 42f + bass * 22f
            val r = 22f + lf * 5.5f
            val d = 34f + lf * 16f + mid * 28f + treble * 14f
            val ratio = (bigR + r) / r
            val steps = 160
            val rot = t * (0.28f * (if (layer == 0) 1f else -0.7f))

            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val theta = u * TAU * 2f
                val b = bandSmooth(s, u * 32f)
                val dd = d + b * 26f
                val rx = (bigR + r) * cos(theta) - dd * cos(ratio * theta)
                val ry = (bigR + r) * sin(theta) - dd * sin(ratio * theta)
                val cr = cos(rot)
                val sr = sin(rot)
                val x = CX + (rx * cr - ry * sr) * 1.25f
                val y = CY + (rx * sr + ry * cr) * 0.92f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(190f + t * 18f + lf * 110f, 0.86f, 0.9f), 2.5f + lf * 0.6f)
        }

        // 24 radial frequency spokes
        for (i in 0 until 24) {
            val b = band(s, i)
            val a = i.toFloat() * (TAU / 24f) + t * 0.18f
            val r0 = 42f + bass * 18f
            val r1 = 80f + b * 145f + sin(t * 1.5f + i * 0.5f) * 12f
            p.line(
                CX + cos(a) * r0 * 1.25f,
                CY + sin(a) * r0 * 0.92f,
                CX + cos(a) * r1 * 1.25f,
                CY + sin(a) * r1 * 0.92f,
                p.ink(40f + i * 12f + t * 25f, 0.55f + b * 0.4f, 0.85f),
                2f + b * 1.5f
            )
        }

        p.circle(CX, CY, 18f + beat * 16f + bass * 10f, p.ink(t * 30f, 0.8f, 0.75f), 2.5f)
    }

    // 2: Torsion Lissajous - 3D-projected twisted Lissajous knot with flowing hue segments
    private fun drawTorsionLissajous(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val segments = 12
        val ptsPerSeg = 24
        val totalPts = segments * ptsPerSeg
        val freqX = 3f
        val freqY = 4f
        val freqZ = 5f
        val phaseX = t * 0.55f
        val phaseY = t * 0.38f + mid * 0.8f
        val phaseZ = t * 0.71f
        val yaw = t * 0.25f
        val cy = cos(yaw)
        val sy = sin(yaw)

        for (seg in 0 until segments) {
            val startIdx = seg * ptsPerSeg
            for (k in 0..ptsPerSeg) {
                val idx = startIdx + k
                val u = idx.toFloat() / totalPts.toFloat()
                val th = u * TAU
                val b = bandSmooth(s, u * 32f)
                val w = wave(s, (idx * 256 / totalPts)) * (12f + treble * 20f)
                val ax = 285f + bass * 45f + b * 32f
                val ay = 195f + mid * 30f + w
                val az = 140f + treble * 30f

                val x3 = ax * sin(freqX * th + phaseX) + 55f * cos(2f * th - t)
                val y3 = ay * sin(freqY * th + phaseY)
                val z3 = az * sin(freqZ * th + phaseZ)

                val rx = x3 * cy - z3 * sy
                val rz = x3 * sy + z3 * cy
                val persp = 520f / (520f + rz)
                val sx = CX + rx * persp
                val sy2 = CY + y3 * persp
                if (k == 0) p.begin(sx, sy2) else p.to(sx, sy2)
            }
            val hue = seg * 30f + t * 35f
            p.stroke(p.ink(hue, 0.82f + beat * 0.15f, 0.9f), 2.4f + bass * 1.4f)
        }

        // 8 orbital tracer beads along the knot
        for (i in 0 until 8) {
            val th = (i.toFloat() / 8f) * TAU + t * 0.4f
            val b = band(s, i * 4)
            val x3 = (285f + bass * 45f) * sin(freqX * th + phaseX)
            val y3 = (195f + mid * 30f) * sin(freqY * th + phaseY)
            val z3 = (140f + treble * 30f) * sin(freqZ * th + phaseZ)
            val rx = x3 * cy - z3 * sy
            val rz = x3 * sy + z3 * cy
            val persp = 520f / (520f + rz)
            p.circle(
                CX + rx * persp,
                CY + y3 * persp,
                4f + b * 9f,
                p.ink(i * 45f + t * 40f, 0.9f, 0.95f),
                0f
            )
        }
    }

    // 3: Gearwork Guilloche - 4 interlocking eccentric spirograph rings creating moire waves
    private fun drawGearworkGuilloche(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)

        val steps = 140
        for (ring in 0 until 4) {
            val rf = ring.toFloat()
            val dir = if (ring % 2 == 0) 1f else -1f
            val rot = t * (0.22f + rf * 0.09f) * dir
            val cr = cos(rot)
            val sr = sin(rot)
            val baseR = 95f + rf * 38f + bass * 18f
            val lobes = 7f + rf * 2f
            val amp = 18f + rf * 6f + mid * 24f

            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val th = u * TAU
                val b = bandSmooth(s, ring * 8f + u * 8f)
                val r = baseR + sin(lobes * th + t * dir * 1.4f) * (amp + b * 36f) +
                    cos((lobes - 3f) * th - t * 0.8f) * (10f + treble * 14f)
                val px = cos(th) * r * 1.38f
                val py = sin(th) * r * 0.88f
                val x = CX + (px * cr - py * sr) * 0.95f
                val y = CY + (px * sr + py * cr) * 0.95f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(280f + rf * 52f + t * 20f, 0.82f, 0.86f), 2.2f)
        }

        // 16 outer vernier tick marks
        for (i in 0 until 16) {
            val a = i.toFloat() * (TAU / 16f) - t * 0.15f
            val b = band(s, i * 2)
            val rIn = 210f
            val rOut = 228f + b * 36f
            p.line(
                CX + cos(a) * rIn * 1.42f,
                CY + sin(a) * rIn * 0.92f,
                CX + cos(a) * rOut * 1.42f,
                CY + sin(a) * rOut * 0.92f,
                p.ink(160f + i * 14f + t * 20f, 0.7f + b * 0.3f, 0.85f),
                2.5f
            )
        }
    }

    // 4: Pendulum Harmonograph - damped/driven dual-pendulum sweep
    private fun drawPendulumHarmonograph(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val segs = 16
        val ptsPerSeg = 30
        val total = segs * ptsPerSeg
        val damp = max(0.015f, 0.055f - beat * 0.025f - bass * 0.015f)
        val f1 = 2.0f + sin(t * 0.13f) * 0.06f
        val f2 = 3.0f + cos(t * 0.17f) * 0.06f
        val f3 = 3.0f - sin(t * 0.11f) * 0.05f
        val p1 = t * 0.7f
        val p2 = t * 0.45f + mid * 0.6f
        val p3 = t * 0.55f

        for (seg in 0 until segs) {
            val baseIdx = seg * ptsPerSeg
            for (k in 0..ptsPerSeg) {
                val idx = baseIdx + k
                val th = idx.toFloat() * 0.085f
                val env = 1f / (1f + damp * th)
                val b = bandSmooth(s, (idx.toFloat() / total) * 32f)
                val w = wave(s, idx and 255) * (5f + treble * 12f)
                val ax = (240f + bass * 45f) * env
                val ay = (175f + mid * 30f) * env
                val x = CX + ax * sin(f1 * th + p1) + (115f + b * 35f) * env * cos(f3 * th + p3)
                val y = CY + ay * sin(f2 * th + p2) + (60f + w) * env * sin(f1 * th - p1)
                if (k == 0) p.begin(x, y) else p.to(x, y)
            }
            val u = seg.toFloat() / segs.toFloat()
            p.stroke(p.ink(35f + u * 240f + t * 24f, 0.85f - u * 0.25f, 0.88f), 2.6f - u * 0.8f)
        }

        for (i in 0 until 6) {
            val a = t * 0.5f + i.toFloat() * (TAU / 6f)
            val b = band(s, i * 5)
            p.circle(
                CX + cos(a) * (160f + b * 90f),
                CY + sin(a) * (110f + b * 60f),
                3f + b * 6f,
                p.ink(i * 60f + t * 30f, 0.8f, 0.9f),
                0f
            )
        }
    }

    // =========================================================================
    // FAMILY 2: FRACTAL FLOWERS (5..9)
    // =========================================================================

    // 5: Phyllotaxis Lotus - golden-angle Fibonacci spiral of florets and outer petal arcs
    private fun drawPhyllotaxisLotus(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val floretCount = 72
        val spin = t * 0.22f
        for (i in 0 until floretCount) {
            val fi = i.toFloat()
            val b = band(s, i and 31)
            val a = fi * GOLDEN_ANGLE + spin + sin(t * 0.6f + fi * 0.08f) * 0.06f
            val r = (14f + bass * 4f) * sqrt(fi + 1f) * (1.75f + mid * 0.25f)
            val x = CX + cos(a) * r * 1.32f
            val y = CY + sin(a) * r * 0.92f
            val rad = 3.5f + (fi / floretCount) * 6f + b * 11f
            val hue = fi * 4.5f + t * 28f
            val width = if (i % 3 == 0) 2.2f else 0f
            p.circle(x, y, rad, p.ink(hue, 0.72f + b * 0.25f, 0.88f), width)
        }

        // 18 outer lotus petal loops
        val petals = 18
        for (i in 0 until petals) {
            val b = band(s, i * 2)
            val a = i.toFloat() * (TAU / petals) - t * 0.14f
            val rBase = 145f + bass * 25f
            val rTip = 225f + b * 55f + treble * 18f + beat * 12f
            val spread = 0.16f + mid * 0.06f
            val x0 = CX + cos(a) * rBase * 1.38f
            val y0 = CY + sin(a) * rBase * 0.92f
            val xL = CX + cos(a - spread) * (rBase + rTip) * 0.52f * 1.38f
            val yL = CY + sin(a - spread) * (rBase + rTip) * 0.52f * 0.92f
            val xT = CX + cos(a) * rTip * 1.38f
            val yT = CY + sin(a) * rTip * 0.92f
            val xR = CX + cos(a + spread) * (rBase + rTip) * 0.52f * 1.38f
            val yR = CY + sin(a + spread) * (rBase + rTip) * 0.52f * 0.92f

            p.begin(x0, y0)
            p.to(xL, yL)
            p.to(xT, yT)
            p.to(xR, yR)
            p.to(x0, y0)
            p.stroke(p.ink(310f + i * 12f + t * 20f, 0.78f, 0.85f), 2.2f)
        }
    }

    // 6: Recursive Rose - nested polar roses with orbiting satellite mini-roses
    private fun drawRecursiveRose(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        // Primary 5-petal rose + secondary 10-petal rose
        for (tier in 0 until 2) {
            val tf = tier.toFloat()
            val petals = if (tier == 0) 5f else 10f
            val maxR = (210f - tf * 85f) + (if (tier == 0) bass else mid) * 45f
            val rot = t * (0.28f - tf * 0.55f)
            val steps = 160
            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val th = u * TAU
                val b = bandSmooth(s, u * 32f)
                val r = maxR * (0.32f + 0.68f * abs(cos(petals * th * 0.5f))) + b * 24f
                val a = th + rot
                val x = CX + cos(a) * r * 1.36f
                val y = CY + sin(a) * r * 0.92f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(330f + tf * 130f + t * 25f, 0.88f, 0.9f), 2.8f - tf * 0.6f)
        }

        // 5 satellite mini-roses orbiting primary petal tips
        for (sat in 0 until 5) {
            val b = band(s, sat * 6)
            val satA = sat.toFloat() * (TAU / 5f) + t * 0.28f
            val dist = 175f + bass * 38f + b * 24f
            val sx = CX + cos(satA) * dist * 1.36f
            val sy = CY + sin(satA) * dist * 0.92f
            val miniR = 36f + b * 24f + treble * 14f + beat * 8f
            val steps = 48
            for (i in 0..steps) {
                val th = (i.toFloat() / steps.toFloat()) * TAU
                val r = miniR * (0.35f + 0.65f * abs(cos(2.5f * th)))
                val a = th - t * 0.9f + sat
                val px = sx + cos(a) * r
                val py = sy + sin(a) * r
                if (i == 0) p.begin(px, py) else p.to(px, py)
            }
            p.stroke(p.ink(45f + sat * 35f + t * 30f, 0.85f, 0.9f), 2.2f)
            p.circle(sx, sy, 4f + b * 7f, p.ink(60f + sat * 35f + t * 30f, 0.95f, 0.9f), 0f)
        }
    }

    // 7: Koch Frost Bloom - 3 nested tiers of 6-fold crystal fractal petals
    private fun drawKochFrostBloom(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        for (tier in 0 until 3) {
            val tf = tier.toFloat()
            val baseR = 82f + tf * 62f + bass * (18f + tf * 8f)
            val rot = t * (0.2f * (if (tier % 2 == 0) 1f else -1.2f)) + tf * 0.26f
            val steps = 180
            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val th = u * TAU
                val b = bandSmooth(s, u * 32f + tf * 5f)
                val koch1 = cos(6f * th) * (18f + tf * 10f + mid * 20f)
                val koch2 = cos(18f * th) * (7f + tf * 4f + treble * 14f)
                val koch3 = cos(36f * th) * (3f + b * 14f)
                val r = baseR + koch1 + koch2 + koch3
                val a = th + rot
                val x = CX + cos(a) * r * 1.38f
                val y = CY + sin(a) * r * 0.9f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(185f + tf * 38f + t * 18f, 0.86f, 0.82f), 2.6f - tf * 0.3f)
        }

        for (i in 0 until 12) {
            val a = i.toFloat() * (TAU / 12f) + t * 0.2f
            val b = band(s, i * 2)
            val rEnd = 225f + b * 45f + beat * 15f
            p.line(
                CX,
                CY,
                CX + cos(a) * rEnd * 1.38f,
                CY + sin(a) * rEnd * 0.9f,
                p.ink(200f + i * 10f + t * 18f, 0.45f + b * 0.4f, 0.75f),
                2f
            )
            if (i % 2 == 0) {
                p.circle(
                    CX + cos(a) * rEnd * 1.38f,
                    CY + sin(a) * rEnd * 0.9f,
                    4f + b * 7f,
                    p.ink(190f + t * 20f, 0.9f, 0.95f),
                    0f
                )
            }
        }
    }

    // 8: Bifurcating Lily - 8-stem recursive-style branching blossom
    private fun drawBifurcatingLily(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)

        val stems = 8
        val sway = sin(t * 0.9f) * 0.14f + bass * 0.12f
        val forkAngle1 = 0.42f + mid * 0.25f + sin(t * 0.7f) * 0.08f
        val forkAngle2 = 0.32f + treble * 0.24f + cos(t * 0.85f) * 0.07f

        for (i in 0 until stems) {
            val baseA = i.toFloat() * (TAU / stems) + t * 0.16f
            val bRoot = band(s, i * 4)
            val l0 = 72f + bass * 24f + bRoot * 16f
            val x1 = CX + cos(baseA) * l0 * 1.38f
            val y1 = CY + sin(baseA) * l0 * 0.92f
            val hue0 = 95f + i * 24f + t * 22f
            p.line(CX, CY, x1, y1, p.ink(hue0, 0.82f, 0.85f), 3.4f)
            p.circle(x1, y1, 4f + bRoot * 5f, p.ink(hue0 + 20f, 0.85f, 0.9f), 0f)

            for (side1 in -1..1 step 2) {
                val a1 = baseA + side1 * forkAngle1 + sway
                val l1 = 68f + mid * 22f
                val x2 = x1 + cos(a1) * l1 * 1.32f
                val y2 = y1 + sin(a1) * l1 * 0.92f
                p.line(x1, y1, x2, y2, p.ink(hue0 + 35f, 0.8f, 0.88f), 2.6f)

                for (side2 in -1..1 step 2) {
                    val bIdx = (i * 4 + (if (side1 > 0) 2 else 0) + (if (side2 > 0) 1 else 0)) and 31
                    val bt = band(s, bIdx)
                    val a2 = a1 + side2 * forkAngle2 - sway * 0.6f
                    val l2 = 46f + bt * 52f + treble * 16f
                    val x3 = x2 + cos(a2) * l2 * 1.28f
                    val y3 = y2 + sin(a2) * l2 * 0.92f
                    val tipHue = hue0 + 70f + bt * 45f
                    p.line(x2, y2, x3, y3, p.ink(tipHue, 0.78f + bt * 0.2f, 0.9f), 2f)
                    p.circle(x3, y3, 4.5f + bt * 9f, p.ink(tipHue + 20f, 0.9f, 0.95f), 0f)
                }
            }
        }
    }

    // 9: Cardioid Orchid - 4 rotated limacon/cardioid lobes with sweeping stamen filaments
    private fun drawCardioidOrchid(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val steps = 120
        for (lobe in 0 until 4) {
            val lf = lobe.toFloat()
            val rot = lf * (PI_F * 0.5f) + t * (0.2f + lf * 0.04f)
            val aCoeff = 92f + bass * 28f
            val bCoeff = 78f + mid * 42f + sin(t * 0.8f + lf) * 18f
            val cr = cos(rot)
            val sr = sin(rot)

            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val th = u * TAU
                val b = bandSmooth(s, u * 32f)
                val w = wave(s, (i * 256 / steps) + lobe * 64) * (8f + treble * 14f)
                val r = aCoeff + bCoeff * cos(th) + b * 24f + w
                val lx = cos(th) * r * 1.25f
                val ly = sin(th) * r * 0.82f
                val x = CX + (lx * cr - ly * sr)
                val y = CY + (lx * sr + ly * cr)
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(290f + lf * 36f + t * 24f, 0.85f, 0.9f), 2.5f + beat * 0.8f)
        }

        // 12 stamen filaments
        for (i in 0 until 12) {
            val b = band(s, i * 2 + 4)
            val a = i.toFloat() * (TAU / 12f) - t * 0.3f
            val len = 65f + b * 95f
            val sx = CX + cos(a) * len * 1.2f
            val sy = CY + sin(a) * len * 0.85f
            p.line(CX, CY, sx, sy, p.ink(50f + i * 10f + t * 24f, 0.7f, 0.85f), 2f)
            p.circle(sx, sy, 3.5f + b * 6f, p.ink(55f + i * 10f + t * 24f, 0.92f, 0.95f), 0f)
        }
    }

    // =========================================================================
    // FAMILY 3: KALEIDOSCOPE MANDALAS (10..14)
    // =========================================================================

    // 10: Hexagonal Prism - 6-fold mirrored kaleidoscope ribbons + hexagonal frames
    private fun drawHexagonalPrism(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val motifPts = 18
        val globalRot = t * 0.18f

        for (fold in 0 until 6) {
            val baseAngle = fold.toFloat() * (TAU / 6f) + globalRot
            for (mirror in 0 until 2) {
                val sign = if (mirror == 0) 1f else -1f
                for (i in 0 until motifPts) {
                    val u = i.toFloat() / (motifPts - 1).toFloat()
                    val b = band(s, i)
                    val r = 24f + u * (195f + bass * 40f) + b * 32f
                    val localA = sign * (0.28f * sin(u * PI_F * 2f + t * 0.9f) + mid * 0.25f * cos(u * 5f - t))
                    val a = baseAngle + localA
                    val x = CX + cos(a) * r * 1.42f
                    val y = CY + sin(a) * r * 0.94f
                    if (i == 0) p.begin(x, y) else p.to(x, y)
                }
                val hue = fold * 60f + mirror * 28f + t * 26f
                p.stroke(p.ink(hue, 0.84f, 0.88f), 2.2f + treble * 1.1f)
            }

            val bNode = band(s, fold * 5)
            val nodeR = 165f + bNode * 55f
            p.circle(
                CX + cos(baseAngle) * nodeR * 1.42f,
                CY + sin(baseAngle) * nodeR * 0.94f,
                4.5f + bNode * 8f,
                p.ink(fold * 60f + t * 26f, 0.9f, 0.95f),
                0f
            )
        }

        drawPolygon(p, CX, CY, 90f + bass * 22f, 6, globalRot, p.ink(t * 26f, 0.75f, 0.85f), 2.5f)
        drawPolygon(p, CX, CY, 220f + beat * 24f, 6, -globalRot * 0.5f, p.ink(t * 26f + 180f, 0.65f, 0.85f), 2.5f)
    }

    // 11: Octagonal Sacred Wheel - 8-fold counter-rotating mandala rings + outer halo
    private fun drawOctagonalSacredWheel(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val steps = 64
        for (ring in 0 until 4) {
            val rf = ring.toFloat()
            val dir = if (ring % 2 == 0) 1f else -1f
            val rot = t * (0.2f + rf * 0.06f) * dir
            val baseR = 52f + rf * 48f + bass * (14f + rf * 4f)
            val depth = 12f + rf * 8f + mid * 20f

            for (i in 0..steps) {
                val u = i.toFloat() / steps.toFloat()
                val th = u * TAU
                val b = bandSmooth(s, u * 32f + rf * 4f)
                val mod = if (ring % 2 == 0) abs(cos(4f * th)) else cos(8f * th)
                val r = baseR + mod * depth + b * 22f
                val a = th + rot
                val x = CX + cos(a) * r * 1.38f
                val y = CY + sin(a) * r * 0.92f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(25f + rf * 75f + t * 22f, 0.86f, 0.9f), 2.4f + (if (ring == 0) beat else 0f))
        }

        // 32 outer spectrum halo ticks
        for (i in 0 until 32) {
            val b = band(s, i)
            val a = i.toFloat() * (TAU / 32f) - t * 0.18f
            val r0 = 212f
            val r1 = 224f + b * 48f + treble * 14f
            p.line(
                CX + cos(a) * r0 * 1.38f,
                CY + sin(a) * r0 * 0.92f,
                CX + cos(a) * r1 * 1.38f,
                CY + sin(a) * r1 * 0.92f,
                p.ink(i * 11.25f + t * 30f, 0.72f + b * 0.28f, 0.9f),
                2.4f
            )
            if (i % 2 == 0) {
                p.circle(
                    CX + cos(a) * (r1 + 8f) * 1.38f,
                    CY + sin(a) * (r1 + 8f) * 0.92f,
                    2.5f + b * 4.5f,
                    p.ink(i * 11.25f + t * 30f, 0.88f, 0.95f),
                    0f
                )
            }
        }
    }

    // 12: Dodecagon Mirror - 12-fold receding star tunnel with mirrored ribs
    private fun drawDodecagonMirror(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val shells = 5
        val points = 12
        val travel = t * 0.28f + s.beatTime * 0.12f

        for (sh in 0 until shells) {
            val z = ((travel + sh.toFloat() / shells.toFloat()) % 1f)
            val scale = 0.18f + z * 1.05f
            val alpha = sin(z * PI_F).coerceIn(0.15f, 0.95f)
            val rot = t * 0.22f + z * 0.65f
            val verts = points * 2
            val rOuter = (210f + bass * 38f) * scale
            val rInner = (128f + mid * 28f) * scale

            for (v in 0..verts) {
                val a = rot + v.toFloat() * (TAU / verts.toFloat())
                val b = band(s, (v + sh * 3) and 31)
                val r = (if (v % 2 == 0) rOuter else rInner) + b * 24f * scale
                val x = CX + cos(a) * r * 1.44f
                val y = CY + sin(a) * r * 0.94f
                if (v == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(140f + z * 180f + t * 20f, alpha, 0.88f), 2f + z * 1.6f)
        }

        // 24 radial mirror ribs
        for (i in 0 until 24) {
            val b = band(s, i)
            val a = i.toFloat() * (TAU / 24f) + t * 0.22f
            val r0 = 36f + bass * 12f
            val r1 = 220f + b * 48f + treble * 14f
            p.line(
                CX + cos(a) * r0 * 1.44f,
                CY + sin(a) * r0 * 0.94f,
                CX + cos(a) * r1 * 1.44f,
                CY + sin(a) * r1 * 0.94f,
                p.ink(180f + i * 15f + t * 20f, 0.35f + b * 0.45f, 0.85f),
                2f
            )
            if (i % 2 == 0) {
                p.circle(
                    CX + cos(a) * r1 * 1.44f,
                    CY + sin(a) * r1 * 0.94f,
                    3.5f + b * 6f,
                    p.ink(i * 30f + t * 25f, 0.9f, 0.95f),
                    0f
                )
            }
        }
    }

    // 13: Spiro-Mandala Lattice - 10-fold interwoven ribbon petals + central rosette
    private fun drawSpiroMandalaLattice(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val petals = 10
        val pts = 28
        for (k in 0 until petals) {
            val b = band(s, k * 3)
            val baseA = k.toFloat() * (TAU / petals) + t * 0.16f
            val reach = 215f + bass * 35f + b * 42f
            val twist = 0.55f + mid * 0.45f + sin(t * 0.7f) * 0.18f

            for (i in 0..pts) {
                val u = i.toFloat() / pts.toFloat()
                val arch = sin(u * PI_F)
                val r = 28f + arch * reach
                val w = wave(s, (i * 8 + k * 23) and 255) * (0.04f + treble * 0.05f)
                val a = baseA + (u - 0.5f) * twist + w
                val x = CX + cos(a) * r * 1.38f
                val y = CY + sin(a) * r * 0.92f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(k * 36f + t * 24f, 0.82f, 0.88f), 2.3f + beat * 0.8f)

            val tipR = 28f + reach
            p.circle(
                CX + cos(baseA) * tipR * 1.38f,
                CY + sin(baseA) * tipR * 0.92f,
                4f + b * 7f,
                p.ink(k * 36f + t * 24f + 30f, 0.9f, 0.95f),
                0f
            )
            p.circle(
                CX + cos(baseA + PI_F / petals) * (95f + b * 35f) * 1.38f,
                CY + sin(baseA + PI_F / petals) * (95f + b * 35f) * 0.92f,
                3f + b * 5f,
                p.ink(k * 36f + t * 24f + 180f, 0.75f, 0.9f),
                2f
            )
        }

        // Central 10-pointed rosette
        for (i in 0..20) {
            val a = i.toFloat() * (TAU / 20f) - t * 0.32f
            val r = if (i % 2 == 0) 68f + bass * 22f else 34f + mid * 14f
            val x = CX + cos(a) * r * 1.38f
            val y = CY + sin(a) * r * 0.92f
            if (i == 0) p.begin(x, y) else p.to(x, y)
        }
        p.stroke(p.ink(t * 32f, 0.92f, 0.85f), 2.6f)
    }

    // 14: Triadic Stained Glass - concentric triangular tessellations with chord webs
    private fun drawTriadicStainedGlass(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)

        val tiers = 3
        for (tier in 0 until tiers) {
            val tf = tier.toFloat()
            val dir = if (tier % 2 == 0) 1f else -1f
            val rot = t * (0.22f + tf * 0.08f) * dir
            val r = 68f + tf * 68f + bass * (16f + tf * 6f)
            val hueBase = 210f + tf * 55f + t * 20f

            for (sub in 0 until 6) {
                val b = band(s, tier * 10 + sub * 2)
                val a0 = rot + sub.toFloat() * (TAU / 6f)
                val a1 = a0 + (TAU / 6f)
                val rMid = r + b * 34f + mid * 16f
                val x0 = CX + cos(a0) * r * 1.42f
                val y0 = CY + sin(a0) * r * 0.94f
                val x1 = CX + cos(a1) * r * 1.42f
                val y1 = CY + sin(a1) * r * 0.94f
                val x2 = CX + cos((a0 + a1) * 0.5f) * rMid * 1.42f
                val y2 = CY + sin((a0 + a1) * 0.5f) * rMid * 0.94f

                p.begin(x0, y0)
                p.to(x1, y1)
                p.to(x2, y2)
                p.to(x0, y0)
                p.stroke(p.ink(hueBase + sub * 18f, 0.78f + b * 0.2f, 0.88f), 2.2f + treble * 0.8f)

                p.circle(x2, y2, 3.5f + b * 6f, p.ink(hueBase + sub * 18f + 40f, 0.9f, 0.95f), 0f)
            }
        }

        // 12 radial stained-glass leading lines
        for (i in 0 until 12) {
            val b = band(s, i * 2)
            val a = i.toFloat() * (TAU / 12f) + t * 0.14f
            val rEnd = 225f + b * 36f
            p.line(
                CX + cos(a) * 24f * 1.42f,
                CY + sin(a) * 24f * 0.94f,
                CX + cos(a) * rEnd * 1.42f,
                CY + sin(a) * rEnd * 0.94f,
                p.ink(i * 30f + t * 20f, 0.55f + b * 0.35f, 0.8f),
                2f
            )
        }
    }

    // =========================================================================
    // FAMILY 4: ORBITAL STAR CONSTELLATIONS (15..19)
    // =========================================================================

    // 15: Keplerian Orrery - tilted elliptical planetary orbits, moons, and alignment tethers
    private fun drawKeplerianOrrery(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        // Central star
        p.circle(CX, CY, 18f + bass * 14f + beat * 8f, p.ink(42f + t * 10f, 0.95f, 0.85f), 0f)
        p.circle(CX, CY, 30f + bass * 18f, p.ink(35f, 0.45f, 0.9f), 2f)

        val planets = 7
        for (i in 0 until planets) {
            val fi = i.toFloat()
            val b = band(s, i * 4 + 2)
            val rx = 68f + fi * 48f + bass * 12f
            val ry = (42f + fi * 28f) * (0.85f + mid * 0.15f)
            val tilt = sin(t * 0.08f + fi * 0.4f) * 0.22f
            val ct = cos(tilt)
            val st = sin(tilt)

            // Draw elliptical orbit
            val orbitSteps = 48
            for (k in 0..orbitSteps) {
                val th = (k.toFloat() / orbitSteps.toFloat()) * TAU
                val ox = cos(th) * rx
                val oy = sin(th) * ry
                val sx = CX + (ox * ct - oy * st)
                val sy = CY + (ox * st + oy * ct)
                if (k == 0) p.begin(sx, sy) else p.to(sx, sy)
            }
            p.stroke(p.ink(200f + fi * 28f + t * 12f, 0.32f + b * 0.35f, 0.75f), 1.8f)

            // Planet position (Keplerian speed ~ 1 / r^1.2)
            val omega = 1.6f / (1f + fi * 0.55f)
            val pa = t * omega + fi * 1.15f
            val ox = cos(pa) * rx
            val oy = sin(pa) * ry
            val px = CX + (ox * ct - oy * st)
            val py = CY + (ox * st + oy * ct)
            val pRad = 5.5f + b * 9f + (if (i == 4) 3f else 0f)
            val pHue = 190f + fi * 38f + t * 18f
            p.circle(px, py, pRad, p.ink(pHue, 0.92f, 0.9f), 0f)

            // Moon orbiting each planet
            val moonA = t * (2.6f + fi * 0.4f)
            val moonD = pRad + 9f + treble * 6f
            p.circle(
                px + cos(moonA) * moonD,
                py + sin(moonA) * moonD,
                2.5f + b * 2.5f,
                p.ink(pHue + 50f, 0.85f, 0.8f),
                0f
            )

            // Tether to next planet
            if (i < planets - 1) {
                val nfi = (i + 1).toFloat()
                val nrx = 68f + nfi * 48f + bass * 12f
                val nry = (42f + nfi * 28f) * (0.85f + mid * 0.15f)
                val ntilt = sin(t * 0.08f + nfi * 0.4f) * 0.22f
                val nomega = 1.6f / (1f + nfi * 0.55f)
                val npa = t * nomega + nfi * 1.15f
                val nox = cos(npa) * nrx
                val noy = sin(npa) * nry
                val npx = CX + (nox * cos(ntilt) - noy * sin(ntilt))
                val npy = CY + (nox * sin(ntilt) + noy * cos(ntilt))
                p.line(px, py, npx, npy, p.ink(pHue + 20f, 0.25f + b * 0.4f, 0.7f), 1.6f)
            }
        }
    }

    // 16: Binary Pulsar Web - twin orbiting stars with sweeping jets + 28-star web
    private fun drawBinaryPulsarWeb(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val spin = t * (1.25f + beat * 0.35f)
        val sep = 58f + bass * 38f
        val ax = CX + cos(spin) * sep * 1.25f
        val ay = CY + sin(spin) * sep * 0.85f
        val bx = CX - cos(spin) * sep * 1.25f
        val by = CY - sin(spin) * sep * 0.85f

        p.circle(ax, ay, 11f + bass * 10f, p.ink(195f, 0.95f, 0.9f), 0f)
        p.circle(bx, by, 11f + mid * 10f, p.ink(320f, 0.95f, 0.9f), 0f)

        // 4 sweeping magnetic jet arcs
        for (jet in 0 until 4) {
            val fromA = jet < 2
            val ox = if (fromA) ax else bx
            val oy = if (fromA) ay else by
            val baseA = spin + (if (fromA) 0f else PI_F) + (if (jet % 2 == 0) 0.35f else -0.35f)
            val steps = 24
            for (k in 0..steps) {
                val u = k.toFloat() / steps.toFloat()
                val r = 14f + u * (190f + bass * 45f + treble * 25f)
                val a = baseA + u * 1.15f * (if (jet % 2 == 0) 1f else -1f)
                val px = ox + cos(a) * r * 1.3f
                val py = oy + sin(a) * r * 0.88f
                if (k == 0) p.begin(px, py) else p.to(px, py)
            }
            p.stroke(p.ink(if (fromA) 195f else 320f, 0.65f + beat * 0.25f, 0.9f), 2.2f)
        }

        // 28 surrounding constellation stars with harmonic links
        val stars = 28
        for (i in 0 until stars) {
            val fi = i.toFloat()
            val b = band(s, i)
            val a = fi * GOLDEN_ANGLE + t * 0.12f
            val r = 115f + (fi / stars) * 145f + sin(t * 0.8f + fi) * 16f
            val sx = CX + cos(a) * r * 1.48f
            val sy = CY + sin(a) * r * 0.92f
            p.circle(sx, sy, 3f + b * 7f, p.ink(180f + fi * 7f + t * 20f, 0.85f, 0.9f), 0f)

            // Connect to next star in ring
            val na = (fi + 1f) * GOLDEN_ANGLE + t * 0.12f
            val nr = 115f + (((i + 1) % stars).toFloat() / stars) * 145f + sin(t * 0.8f + fi + 1f) * 16f
            val nx = CX + cos(na) * nr * 1.48f
            val ny = CY + sin(na) * nr * 0.92f
            p.line(sx, sy, nx, ny, p.ink(210f + fi * 5f + t * 20f, 0.28f + b * 0.42f, 0.8f), 1.6f)
        }
    }

    // 17: Zodiac Astrolabe - 3 tilted 3D gimbal rings + 12 ecliptic star triplets
    private fun drawZodiacAstrolabe(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)

        // 3 precessing 3D gimbal rings
        for (g in 0 until 3) {
            val gf = g.toFloat()
            val r = 115f + gf * 52f + bass * 14f
            val tiltX = t * (0.25f + gf * 0.11f) + gf * 1.1f
            val tiltY = t * (0.19f - gf * 0.08f) + gf * 0.7f
            val cxT = cos(tiltX)
            val sxT = sin(tiltX)
            val cyT = cos(tiltY)
            val syT = sin(tiltY)
            val steps = 64
            for (k in 0..steps) {
                val th = (k.toFloat() / steps.toFloat()) * TAU
                val x0 = cos(th) * r * 1.35f
                val y0 = sin(th) * r * 0.92f
                val y1 = y0 * cxT
                val z1 = y0 * sxT
                val x2 = x0 * cyT + z1 * syT
                val z2 = -x0 * syT + z1 * cyT
                val persp = 640f / (640f + z2)
                val sx = CX + x2 * persp
                val sy = CY + y1 * persp
                if (k == 0) p.begin(sx, sy) else p.to(sx, sy)
            }
            p.stroke(p.ink(42f + gf * 85f + t * 15f, 0.65f + mid * 0.25f, 0.85f), 2.2f)
        }

        // 12 zodiacal 3-star constellations around the ecliptic
        for (z in 0 until 12) {
            val b = band(s, (z * 2) and 31)
            val baseA = z.toFloat() * (TAU / 12f) + t * 0.1f
            val rBase = 195f + b * 40f
            val cX = CX + cos(baseA) * rBase * 1.44f
            val cY = CY + sin(baseA) * rBase * 0.92f

            val a1 = baseA + 0.16f + sin(t + z) * 0.04f
            val a2 = baseA - 0.14f + cos(t + z) * 0.04f
            val x1 = CX + cos(a1) * (rBase + 28f + treble * 18f) * 1.44f
            val y1 = CY + sin(a1) * (rBase + 28f + treble * 18f) * 0.92f
            val x2 = CX + cos(a2) * (rBase - 24f) * 1.44f
            val y2 = CY + sin(a2) * (rBase - 24f) * 0.92f

            val hue = 35f + z * 28f + t * 18f
            val edgeColor = p.ink(hue, 0.45f + b * 0.45f, 0.82f)
            p.line(cX, cY, x1, y1, edgeColor, 1.8f)
            p.line(cX, cY, x2, y2, edgeColor, 1.8f)

            val starColor = p.ink(hue + 15f, 0.92f, 0.92f)
            p.circle(cX, cY, 3.5f + b * 5f, starColor, 0f)
            p.circle(x1, y1, 2.5f + b * 4f, starColor, 0f)
            p.circle(x2, y2, 2.5f + b * 4f, starColor, 0f)
        }
    }

    // 18: Vortex Galaxy - 3-arm logarithmic spiral galaxy of 90 stars + arm filaments
    private fun drawVortexGalaxy(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)

        // Galactic core
        p.circle(CX, CY, 20f + bass * 16f, p.ink(45f + t * 12f, 0.92f, 0.75f), 0f)
        p.circle(CX, CY, 38f + bass * 24f, p.ink(260f + t * 12f, 0.42f, 0.85f), 2.5f)

        val arms = 3
        val starsPerArm = 30
        for (arm in 0 until arms) {
            val armOffset = arm.toFloat() * (TAU / arms.toFloat())
            var prevX = CX
            var prevY = CY
            for (i in 0 until starsPerArm) {
                val u = (i + 1).toFloat() / starsPerArm.toFloat()
                val b = band(s, i and 31)
                val r = 24f + u * (225f + bass * 28f) + b * 18f
                val swirl = u * 3.4f - t * (0.42f - u * 0.14f)
                val a = armOffset + swirl
                val x = CX + cos(a) * r * 1.48f
                val y = CY + sin(a) * r * 0.88f
                val hue = 200f + u * 130f + arm * 24f + t * 18f

                if (i > 0) {
                    p.line(prevX, prevY, x, y, p.ink(hue, 0.28f + b * 0.45f, 0.82f), 1.8f)
                }
                val starSize = (2.5f + (1f - u) * 3.5f + b * 6.5f) * (1f + treble * 0.2f)
                p.circle(x, y, starSize, p.ink(hue + 15f, 0.86f + mid * 0.12f, 0.9f), 0f)
                prevX = x
                prevY = y
            }
        }
    }

    // 19: Hyperbolic Starfield - 3D perspective warp flight with constellation links
    private fun drawHyperbolicStarfield(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val starCount = 60
        val warpSpeed = 0.35f + bass * 0.25f + beat * 0.15f
        var prevX = CX
        var prevY = CY

        for (i in 0 until starCount) {
            val fi = i.toFloat()
            val b = band(s, i and 31)
            val z = 1f - ((t * warpSpeed + fi / starCount.toFloat()) % 1f)
            val zPrev = min(1f, z + 0.08f + bass * 0.06f)

            val angle = fi * GOLDEN_ANGLE + sin(t * 0.18f) * 0.35f
            val spread = 140f + (i % 5) * 42f + mid * 30f
            val wx = cos(angle) * spread * 1.45f
            val wy = sin(angle) * spread * 0.92f

            val invZ = 1f / (z + 0.08f)
            val invZPrev = 1f / (zPrev + 0.08f)

            val sx = CX + wx * invZ * 0.32f
            val sy = CY + wy * invZ * 0.32f
            val tx = CX + wx * invZPrev * 0.32f
            val ty = CY + wy * invZPrev * 0.32f

            val alpha = sin((1f - z) * PI_F).coerceIn(0.15f, 0.95f)
            val hue = 185f + fi * 5f + t * 22f
            p.line(tx, ty, sx, sy, p.ink(hue, alpha * (0.55f + b * 0.4f), 0.88f), 1.8f + (1f - z) * 1.8f)
            p.circle(sx, sy, 2f + (1f - z) * 4.5f + b * 4f + treble * 2f, p.ink(hue + 25f, alpha, 0.95f), 0f)

            if (i > 0 && i % 3 == 0) {
                p.line(prevX, prevY, sx, sy, p.ink(hue + 60f, alpha * 0.35f, 0.8f), 1.5f)
            }
            if (i % 3 == 0) {
                prevX = sx
                prevY = sy
            }
        }
    }

    // =========================================================================
    // FAMILY 5: RADIAL SPECTRUM CORONAS (20..24)
    // =========================================================================

    // 20: Solar Prominence - 64-ray radial spectrum + 16 plasma arcs + inner wave ring
    private fun drawSolarProminence(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        // Inner wave oscillograph ring
        val wavePts = 64
        val coreR = 72f + bass * 26f + beat * 12f
        for (i in 0..wavePts) {
            val u = i.toFloat() / wavePts.toFloat()
            val a = u * TAU + t * 0.25f
            val w = wave(s, (i * 4) and 255) * (18f + mid * 24f)
            val r = coreR + w
            val x = CX + cos(a) * r * 1.25f
            val y = CY + sin(a) * r * 0.92f
            if (i == 0) p.begin(x, y) else p.to(x, y)
        }
        p.stroke(p.ink(42f + t * 15f, 0.95f, 0.9f), 2.8f)

        // 64 radial spectrum rays (mirrored 0..31)
        for (i in 0 until 64) {
            val bIdx = if (i < 32) i else 63 - i
            val b = band(s, bIdx)
            val a = i.toFloat() * (TAU / 64f) + t * 0.12f
            val r0 = coreR + 10f
            val r1 = r0 + 28f + b * 145f + sin(t * 2f + i * 0.4f) * 8f
            p.line(
                CX + cos(a) * r0 * 1.25f,
                CY + sin(a) * r0 * 0.92f,
                CX + cos(a) * r1 * 1.25f,
                CY + sin(a) * r1 * 0.92f,
                p.ink(12f + b * 48f + t * 18f, 0.72f + b * 0.28f, 0.92f),
                2.4f
            )
        }

        // 16 looping plasma prominence arcs
        for (arc in 0 until 16) {
            val b = band(s, arc * 2)
            val a0 = arc.toFloat() * (TAU / 16f) - t * 0.15f
            val span = TAU / 18f
            val height = 38f + b * 95f + treble * 25f
            val steps = 12
            for (k in 0..steps) {
                val u = k.toFloat() / steps.toFloat()
                val a = a0 + u * span
                val r = coreR + 8f + sin(u * PI_F) * height
                val x = CX + cos(a) * r * 1.25f
                val y = CY + sin(a) * r * 0.92f
                if (k == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(350f + arc * 6f + t * 15f, 0.82f, 0.92f), 2.4f)
        }
    }

    // 21: Aurora Ribbons - 4 undulating polar aurora curtains + radial shimmer streaks
    private fun drawAuroraRibbons(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)

        val ribbons = 4
        val pts = 64
        for (rb in 0 until ribbons) {
            val rf = rb.toFloat()
            val baseR = 88f + rf * 36f + bass * 22f
            val phase = t * (0.24f - rf * 0.05f)
            for (i in 0..pts) {
                val u = i.toFloat() / pts.toFloat()
                val th = u * TAU
                val b = bandSmooth(s, u * 32f + rf * 6f)
                val w = wave(s, (i * 4 + rb * 32) and 255) * (10f + treble * 16f)
                val undulate = sin(3f * th + t * 0.9f + rf) * (22f + mid * 24f) +
                    cos(5f * th - t * 0.6f) * 12f
                val r = baseR + undulate + b * 48f + w
                val a = th + phase
                val x = CX + cos(a) * r * 1.42f
                val y = CY + sin(a) * r * 0.88f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(135f + rf * 34f + sin(t * 0.3f) * 20f, 0.78f, 0.86f), 3.0f - rf * 0.3f)
        }

        // 32 vertical-radial aurora curtain shimmer streaks
        for (i in 0 until 32) {
            val b = band(s, i)
            val a = i.toFloat() * (TAU / 32f) + t * 0.1f
            val r0 = 85f + sin(a * 3f + t) * 18f
            val r1 = 165f + b * 95f + mid * 20f
            p.line(
                CX + cos(a) * r0 * 1.42f,
                CY + sin(a) * r0 * 0.88f,
                CX + cos(a) * r1 * 1.42f,
                CY + sin(a) * r1 * 0.88f,
                p.ink(145f + i * 4f + t * 18f, 0.35f + b * 0.45f, 0.85f),
                2.2f
            )
        }
    }

    // 22: Chromatic Turbine - 32 curved swept spectrum blades + counter-rotating sparks
    private fun drawChromaticTurbine(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val blades = 32
        val spin = t * (0.35f + mid * 0.15f)
        val curl = 0.65f + bass * 0.45f + sin(t * 0.6f) * 0.2f

        for (i in 0 until blades) {
            val b = band(s, i)
            val baseA = i.toFloat() * (TAU / blades.toFloat()) + spin
            val rStart = 32f + bass * 12f
            val rEnd = 105f + b * 145f + treble * 20f
            val steps = 8
            for (k in 0 until steps) {
                val u = k.toFloat() / (steps - 1).toFloat()
                val r = rStart + (rEnd - rStart) * u
                val a = baseA + u * u * curl
                val x = CX + cos(a) * r * 1.42f
                val y = CY + sin(a) * r * 0.92f
                if (k == 0) p.begin(x, y) else p.to(x, y)
            }
            val hue = i * 11.25f + t * 32f
            p.stroke(p.ink(hue, 0.82f + b * 0.18f, 0.9f), 2.4f + b * 1.2f)

            val sparkA = baseA - t * 0.65f
            val sparkR = 195f + b * 55f
            p.circle(
                CX + cos(sparkA) * sparkR * 1.42f,
                CY + sin(sparkA) * sparkR * 0.92f,
                3f + b * 5.5f,
                p.ink(hue + 40f, 0.9f, 0.95f),
                0f
            )
        }

        p.circle(CX, CY, 26f + bass * 14f + beat * 8f, p.ink(t * 32f, 0.9f, 0.85f), 2.6f)
    }

    // 23: Waveform Eclipse - dark occulting core + 3 wave rings + 48 diamond corona spikes
    private fun drawWaveformEclipse(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val coreR = 76f + bass * 22f + beat * 8f

        // 3 concentric waveform rings
        for (ring in 0 until 3) {
            val rf = ring.toFloat()
            val baseR = coreR + 12f + rf * 34f
            val pts = 80
            val rot = t * (0.28f * (if (ring % 2 == 0) 1f else -1f))
            for (i in 0..pts) {
                val u = i.toFloat() / pts.toFloat()
                val th = u * TAU + rot
                val w = wave(s, (i * 3 + ring * 55) and 255) * (16f + rf * 8f + mid * 22f)
                val b = bandSmooth(s, u * 32f) * (14f + rf * 12f)
                val r = baseR + w + b
                val x = CX + cos(th) * r * 1.28f
                val y = CY + sin(th) * r * 0.92f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(220f + rf * 45f + t * 20f, 0.85f, 0.88f), 2.4f)
        }

        // 48 corona spikes + outer beads
        for (i in 0 until 48) {
            val b = band(s, (i * 32 / 48) and 31)
            val a = i.toFloat() * (TAU / 48f) + t * 0.08f
            val r0 = coreR + 6f
            val r1 = coreR + 48f + b * 135f + treble * 24f
            val hue = 200f + b * 120f + t * 18f
            p.line(
                CX + cos(a) * r0 * 1.28f,
                CY + sin(a) * r0 * 0.92f,
                CX + cos(a) * r1 * 1.28f,
                CY + sin(a) * r1 * 0.92f,
                p.ink(hue, 0.65f + b * 0.35f, 0.9f),
                2f
            )
            p.circle(
                CX + cos(a) * (r1 + 8f) * 1.28f,
                CY + sin(a) * (r1 + 8f) * 0.92f,
                2.5f + b * 4.5f,
                p.ink(hue + 20f, 0.9f, 0.95f),
                0f
            )
        }

        // Eclipse rim
        p.circle(CX, CY, coreR, p.ink(250f + t * 15f, 0.95f, 0.7f), 3f)
    }

    // 24: Supernova Shockwave - 3 expanding spectrum shock shells + debris vectors
    private fun drawSupernovaShockwave(p: Plot, t: Float, s: Signal) {
        val bass = clamp01(s.bass)
        val mid = clamp01(s.mid)
        val treble = clamp01(s.treble)
        val beat = clamp01(s.beat)

        val shells = 3
        val travel = t * 0.24f + s.beatTime * 0.08f
        for (sh in 0 until shells) {
            val phase = (travel + sh.toFloat() / shells.toFloat()) % 1f
            val alpha = sin(phase * PI_F).coerceIn(0.12f, 0.95f)
            val baseR = 32f + phase * 215f
            val pts = 64
            for (i in 0..pts) {
                val u = i.toFloat() / pts.toFloat()
                val th = u * TAU + sh * 0.4f
                val b = bandSmooth(s, u * 32f)
                val r = baseR + b * (35f + phase * 35f) + sin(th * 8f + t * 2f) * (6f + mid * 10f)
                val x = CX + cos(th) * r * 1.42f
                val y = CY + sin(th) * r * 0.92f
                if (i == 0) p.begin(x, y) else p.to(x, y)
            }
            p.stroke(p.ink(15f + phase * 220f + t * 20f, alpha, 0.92f), 2.2f + (1f - phase) * 1.6f)
        }

        // 32 radial debris vectors + trailing beads
        for (i in 0 until 32) {
            val b = band(s, i)
            val a = i.toFloat() * (TAU / 32f) + t * 0.14f
            val r0 = 38f + bass * 20f
            val r1 = 95f + b * 155f + treble * 20f
            val hue = 25f + i * 9f + t * 28f
            p.line(
                CX + cos(a) * r0 * 1.42f,
                CY + sin(a) * r0 * 0.92f,
                CX + cos(a) * r1 * 1.42f,
                CY + sin(a) * r1 * 0.92f,
                p.ink(hue, 0.58f + b * 0.4f, 0.9f),
                2f
            )
            p.circle(
                CX + cos(a) * r1 * 1.42f,
                CY + sin(a) * r1 * 0.92f,
                3.5f + b * 6.5f,
                p.ink(hue + 20f, 0.92f, 0.95f),
                0f
            )
        }

        // 6-pointed central diffraction spikes
        for (i in 0 until 6) {
            val a = i.toFloat() * (TAU / 6f) + t * 0.18f
            val len = 62f + bass * 48f + beat * 24f
            p.line(
                CX,
                CY,
                CX + cos(a) * len * 1.35f,
                CY + sin(a) * len * 0.92f,
                p.ink(45f + t * 20f, 0.9f, 0.85f),
                2.8f
            )
        }
    }
}
