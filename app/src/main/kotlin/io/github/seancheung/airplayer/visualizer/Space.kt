package io.github.seancheung.airplayer.visualizer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal object Space {
    val names: List<String> = listOf(
        // 0..4: Wireframe landscape flythroughs
        "Vector Canyon",
        "Synthwave Ridge",
        "Voxel Mesa",
        "Tidal Wire",
        "Orbital Grid",
        // 5..9: Laser tunnels
        "Neon Aperture",
        "Helix Conduit",
        "Prism Corridor",
        "Warp Gate",
        "Waveform Bore",
        // 10..14: Perspective star fields
        "Hyperdrive Streaks",
        "Spiral Galaxy",
        "Constellation Drift",
        "Vortex Nebula",
        "Meteor Shower",
        // 15..19: Twisting polygon wormholes
        "Torsion Hex",
        "Pentagram Vortex",
        "Kinked Tesseract",
        "Petal Singularity",
        "Hyperbolic Braid",
        // 20..24: 3D torus point clouds
        "Donut Nebula",
        "Mobius Knot",
        "Shell Harmonics",
        "Saturnian Ring",
        "Vortex Torus"
    )

    private const val W = 960f
    private const val H = 540f
    private const val CX = 480f
    private const val CY = 270f
    private const val TWO_PI = (PI * 2.0).toFloat()
    private const val HALF_PI = (PI * 0.5).toFloat()

    // Pre-allocated scratch buffers (no per-frame allocations)
    private const val MAX_GRID_X = 28
    private const val MAX_GRID_Z = 20
    private val gridPx = FloatArray(MAX_GRID_X * MAX_GRID_Z)
    private val gridPy = FloatArray(MAX_GRID_X * MAX_GRID_Z)
    private val gridValid = BooleanArray(MAX_GRID_X * MAX_GRID_Z)

    private const val MAX_RING_VERTS = 32
    private const val MAX_RINGS = 32
    private val ringPx = FloatArray(MAX_RINGS * MAX_RING_VERTS)
    private val ringPy = FloatArray(MAX_RINGS * MAX_RING_VERTS)

    private const val MAX_STARS = 180
    private val starX = FloatArray(MAX_STARS)
    private val starY = FloatArray(MAX_STARS)
    private val starZ = FloatArray(MAX_STARS)

    fun draw(p: Plot, index: Int, t: Float, s: Signal) {
        val idx = ((index % 25) + 25) % 25
        when (idx) {
            0 -> drawVectorCanyon(p, t, s)
            1 -> drawSynthwaveRidge(p, t, s)
            2 -> drawVoxelMesa(p, t, s)
            3 -> drawTidalWire(p, t, s)
            4 -> drawOrbitalGrid(p, t, s)
            5 -> drawNeonAperture(p, t, s)
            6 -> drawHelixConduit(p, t, s)
            7 -> drawPrismCorridor(p, t, s)
            8 -> drawWarpGate(p, t, s)
            9 -> drawWaveformBore(p, t, s)
            10 -> drawHyperdriveStreaks(p, t, s)
            11 -> drawSpiralGalaxy(p, t, s)
            12 -> drawConstellationDrift(p, t, s)
            13 -> drawVortexNebula(p, t, s)
            14 -> drawMeteorShower(p, t, s)
            15 -> drawTorsionHex(p, t, s)
            16 -> drawPentagramVortex(p, t, s)
            17 -> drawKinkedTesseract(p, t, s)
            18 -> drawPetalSingularity(p, t, s)
            19 -> drawHyperbolicBraid(p, t, s)
            20 -> drawDonutNebula(p, t, s)
            21 -> drawMobiusKnot(p, t, s)
            22 -> drawShellHarmonics(p, t, s)
            23 -> drawSaturnianRing(p, t, s)
            24 -> drawVortexTorus(p, t, s)
        }
    }

    private fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v

    private fun hash01(seed: Int): Float {
        var x = seed * 747796405 + 289133645
        x = ((x ushr ((x ushr 28) + 4)) xor x) * 277803737
        x = (x ushr 22) xor x
        return (x and 0x7fffffff).toFloat() / 2147483647f
    }

    private fun bandSample(s: Signal, norm: Float): Float {
        val f = clamp01(norm) * 31f
        val i0 = f.toInt()
        val i1 = if (i0 < 31) i0 + 1 else 31
        val frac = f - i0
        return s.bands[i0] + (s.bands[i1] - s.bands[i0]) * frac
    }

    private fun waveSample(s: Signal, norm: Float): Float {
        val wrapped = norm - norm.toInt().toFloat()
        val u = if (wrapped < 0f) wrapped + 1f else wrapped
        val f = u * 255f
        val i0 = f.toInt()
        val i1 = if (i0 < 255) i0 + 1 else 0
        val frac = f - i0
        return s.wave[i0] + (s.wave[i1] - s.wave[i0]) * frac
    }

    private fun renderProjectedGrid(
        p: Plot,
        nx: Int,
        nz: Int,
        rowBaseHue: Float,
        rowHueStep: Float,
        colHue: Float,
        rowWidth: Float,
        colWidth: Float,
        alphaScale: Float
    ) {
        // Draw transverse rows (back to front)
        for (iz in nz - 1 downTo 0) {
            val depthNorm = iz.toFloat() / (nz - 1).toFloat()
            val alpha = clamp01((1f - depthNorm * 0.78f) * alphaScale)
            val color = p.ink(rowBaseHue + iz * rowHueStep, alpha, 0.9f)
            var started = false
            for (ix in 0 until nx) {
                val k = iz * nx + ix
                if (gridValid[k]) {
                    if (!started) {
                        p.begin(gridPx[k], gridPy[k])
                        started = true
                    } else {
                        p.to(gridPx[k], gridPy[k])
                    }
                } else if (started) {
                    p.stroke(color, rowWidth)
                    started = false
                }
            }
            if (started) p.stroke(color, rowWidth)
        }

        // Draw longitudinal columns
        for (ix in 0 until nx) {
            val edgeDist = abs(ix.toFloat() / (nx - 1).toFloat() - 0.5f) * 2f
            val color = p.ink(colHue + edgeDist * 40f, clamp01(0.7f * alphaScale), 0.85f)
            var started = false
            for (iz in 0 until nz) {
                val k = iz * nx + ix
                if (gridValid[k]) {
                    if (!started) {
                        p.begin(gridPx[k], gridPy[k])
                        started = true
                    } else {
                        p.to(gridPx[k], gridPy[k])
                    }
                } else if (started) {
                    p.stroke(color, colWidth)
                    started = false
                }
            }
            if (started) p.stroke(color, colWidth)
        }
    }

    // =========================================================================
    // FAMILY 1: WIREFRAME LANDSCAPE FLYTHROUGHS (0..4)
    // =========================================================================

    private fun drawVectorCanyon(p: Plot, t: Float, s: Signal) {
        val nx = 24
        val nz = 16
        val travel = t * 4.2f + s.bassTime * 3.0f
        val scroll = travel
        val cellZ = 1.15f
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val zStepInt = kotlin.math.floor(scroll.toDouble()).toFloat()
        val roll = sin(t * 0.55f) * (0.09f + s.mid * 0.08f)
        val cosR = cos(roll)
        val sinR = sin(roll)
        val camY = 3.2f + sin(t * 0.8f) * 0.35f + s.beat * 0.35f

        for (iz in 0 until nz) {
            val worldZ = (iz.toFloat() + (1f - zFrac)) * cellZ + 1.4f
            val zSample = iz.toFloat() + zStepInt
            for (ix in 0 until nx) {
                val u = ix.toFloat() / (nx - 1).toFloat() * 2f - 1f
                val worldX = u * 16f
                val canyonShape = abs(u)
                val wallHeight = canyonShape * canyonShape * (5.2f + s.bass * 3.8f)
                val band = bandSample(s, abs(u))
                val ridge = sin(worldX * 0.65f + zSample * 0.45f) * 1.1f +
                    cos(worldX * 1.4f - zSample * 0.7f) * (0.45f + s.treble * 1.2f)
                val riverWave = if (canyonShape < 0.25f) waveSample(s, zSample * 0.08f + u) * 0.9f else 0f
                val worldY = wallHeight + band * 3.4f * canyonShape + ridge * (0.35f + canyonShape) + riverWave

                val relY = camY - worldY
                val rx = worldX * cosR - relY * sinR
                val ry = worldX * sinR + relY * cosR
                val scale = 340f / worldZ
                val k = iz * nx + ix
                gridPx[k] = CX + rx * scale
                gridPy[k] = CY - 24f + ry * scale
                gridValid[k] = worldZ > 0.6f
            }
        }

        // Distant horizon glow rings
        val sunHue = 320f + t * 8f + s.mid * 30f
        p.circle(CX, CY - 75f, 44f + s.bass * 14f, p.ink(sunHue, 0.35f, 0.9f), 2.5f)
        p.circle(CX, CY - 75f, 26f + s.beat * 8f, p.ink(sunHue + 35f, 0.65f, 0.85f), 2f)

        renderProjectedGrid(
            p, nx, nz,
            rowBaseHue = 190f + t * 12f,
            rowHueStep = -5.5f,
            colHue = 285f + s.treble * 40f,
            rowWidth = 2.2f + s.beat * 0.8f,
            colWidth = 1.8f,
            alphaScale = 0.95f
        )
    }

    private fun drawSynthwaveRidge(p: Plot, t: Float, s: Signal) {
        val nx = 26
        val nz = 16
        val scroll = (t * 3.6f + s.bassTime * 2.2f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val zInt = kotlin.math.floor(scroll.toDouble()).toFloat()

        // Retro synth sun with horizontal scanline slices
        val sunX = CX + sin(t * 0.25f) * 35f
        val sunY = CY - 72f
        val sunR = 78f + s.bass * 12f
        for (i in 0 until 7) {
            val yOff = -sunR + (i.toFloat() + 0.5f) * (sunR * 2f / 7f)
            val halfSpan = sqrt(max(0f, sunR * sunR - yOff * yOff))
            val hue = 335f + i * 7f + s.mid * 25f
            p.line(sunX - halfSpan, sunY + yOff, sunX + halfSpan, sunY + yOff, p.ink(hue, 0.72f, 0.92f), 3.2f)
        }

        for (iz in 0 until nz) {
            val worldZ = (iz.toFloat() + (1f - zFrac)) * 1.25f + 1.5f
            val zSample = iz.toFloat() + zInt
            for (ix in 0 until nx) {
                val u = ix.toFloat() / (nx - 1).toFloat() * 2f - 1f
                val worldX = u * 18f
                val centerValley = smoothstep(0.18f, 0.85f, abs(u))
                val band = bandSample(s, abs(u) * 0.9f)
                val peak = (abs(sin(worldX * 0.55f + zSample * 0.33f)) * 3.4f +
                    abs(cos(worldX * 1.15f - zSample * 0.5f)) * 1.6f) * centerValley
                val worldY = peak + band * 4.2f * centerValley + sin(zSample * 0.2f + u * 2f) * 0.25f
                val scale = 330f / worldZ
                val k = iz * nx + ix
                gridPx[k] = CX + worldX * scale
                gridPy[k] = CY - 18f + (2.7f - worldY) * scale
                gridValid[k] = true
            }
        }

        renderProjectedGrid(
            p, nx, nz,
            rowBaseHue = 305f + t * 10f,
            rowHueStep = -7f,
            colHue = 185f + s.treble * 35f,
            rowWidth = 2.3f,
            colWidth = 1.9f,
            alphaScale = 0.95f
        )
    }

    private fun drawVoxelMesa(p: Plot, t: Float, s: Signal) {
        val nx = 22
        val nz = 15
        val scroll = (t * 2.8f + s.midTime * 2.0f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val zInt = kotlin.math.floor(scroll.toDouble()).toFloat()
        val swayX = sin(t * 0.45f) * 2.4f

        for (iz in 0 until nz) {
            val worldZ = (iz.toFloat() + (1f - zFrac)) * 1.35f + 1.6f
            val zSample = iz.toFloat() + zInt
            for (ix in 0 until nx) {
                val u = ix.toFloat() / (nx - 1).toFloat() * 2f - 1f
                val worldX = u * 15.5f + swayX
                val rawH = sin(u * 4.2f + zSample * 0.35f) * 1.6f +
                    cos(u * 2.1f - zSample * 0.25f) * 1.4f +
                    bandSample(s, (ix.toFloat() / nx.toFloat())) * 4.5f
                // Quantize into terraced mesa steps
                val step = 0.85f
                val quantized = kotlin.math.floor((rawH / step).toDouble()).toFloat() * step
                val worldY = quantized + s.bass * 0.9f
                val scale = 320f / worldZ
                val k = iz * nx + ix
                gridPx[k] = CX + worldX * scale
                gridPy[k] = CY - 10f + (3.6f - worldY) * scale
                gridValid[k] = true
            }
        }

        // Hovering orbital scanner ring in the sky
        val ringHue = 155f + t * 15f + s.treble * 45f
        val ringY = CY - 125f + sin(t * 1.1f) * 12f
        p.circle(CX + swayX * 14f, ringY, 34f + s.beat * 12f, p.ink(ringHue, 0.5f, 0.9f), 2.2f)

        renderProjectedGrid(
            p, nx, nz,
            rowBaseHue = 135f + t * 14f,
            rowHueStep = 6f,
            colHue = 45f + s.bass * 35f,
            rowWidth = 2.4f,
            colWidth = 2.0f,
            alphaScale = 0.92f
        )
    }

    private fun drawTidalWire(p: Plot, t: Float, s: Signal) {
        val nx = 24
        val nz = 15
        val scroll = (t * 3.5f + s.bassTime * 2.5f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val zInt = kotlin.math.floor(scroll.toDouble()).toFloat()

        // Lower ocean mesh
        for (iz in 0 until nz) {
            val worldZ = (iz.toFloat() + (1f - zFrac)) * 1.2f + 1.5f
            val zSample = iz.toFloat() + zInt
            for (ix in 0 until nx) {
                val u = ix.toFloat() / (nx - 1).toFloat() * 2f - 1f
                val worldX = u * 16f
                val dist = sqrt(worldX * worldX + worldZ * worldZ)
                val swell = sin(dist * 0.85f - t * 3.8f) * (0.9f + s.bass * 1.5f) +
                    waveSample(s, u * 0.5f + zSample * 0.07f) * 1.6f +
                    bandSample(s, abs(u)) * 1.8f
                val scale = 330f / worldZ
                val k = iz * nx + ix
                gridPx[k] = CX + worldX * scale
                gridPy[k] = CY + 12f + (3.2f - swell) * scale
                gridValid[k] = true
            }
        }
        renderProjectedGrid(
            p, nx, nz,
            rowBaseHue = 195f + t * 10f,
            rowHueStep = -4f,
            colHue = 225f + s.mid * 35f,
            rowWidth = 2.1f,
            colWidth = 1.6f,
            alphaScale = 0.9f
        )

        // Upper mirrored sky-canopy mesh (fewer rows for speed)
        val skyNz = 8
        for (iz in 0 until skyNz) {
            val worldZ = (iz.toFloat() * 1.8f + (1f - zFrac)) * 1.3f + 2.0f
            for (ix in 0 until nx) {
                val u = ix.toFloat() / (nx - 1).toFloat() * 2f - 1f
                val worldX = u * 16f
                val canopy = cos(worldX * 0.5f + t * 1.7f) * (0.8f + s.treble * 1.4f) +
                    bandSample(s, 1f - abs(u)) * 1.5f
                val scale = 330f / worldZ
                val k = iz * nx + ix
                gridPx[k] = CX + worldX * scale
                gridPy[k] = CY - 28f - (3.6f - canopy) * scale
                gridValid[k] = true
            }
        }
        renderProjectedGrid(
            p, nx, skyNz,
            rowBaseHue = 280f + t * 14f,
            rowHueStep = 6f,
            colHue = 315f + s.treble * 30f,
            rowWidth = 1.9f,
            colWidth = 1.5f,
            alphaScale = 0.65f
        )
    }

    private fun drawOrbitalGrid(p: Plot, t: Float, s: Signal) {
        val nx = 24
        val nz = 16
        val scroll = (t * 4.0f + s.bassTime * 2.5f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val zInt = kotlin.math.floor(scroll.toDouble()).toFloat()
        val bank = sin(t * 0.42f) * (0.28f + s.mid * 0.14f)
        val cosB = cos(bank)
        val sinB = sin(bank)
        val planetR = 26f

        for (iz in 0 until nz) {
            val worldZ = (iz.toFloat() + (1f - zFrac)) * 1.25f + 1.5f
            val zSample = iz.toFloat() + zInt
            for (ix in 0 until nx) {
                val u = ix.toFloat() / (nx - 1).toFloat() * 2f - 1f
                val worldX = u * 16f
                val drop = (worldX * worldX + worldZ * worldZ) / (2f * planetR)
                val terrain = sin(worldX * 0.55f + zSample * 0.35f) * 0.85f +
                    bandSample(s, abs(u)) * 2.4f +
                    cos(zSample * 0.5f) * 0.45f
                val relY = 3.2f - terrain + drop
                val rx = worldX * cosB - relY * sinB
                val ry = worldX * sinB + relY * cosB
                val scale = 340f / worldZ
                val k = iz * nx + ix
                gridPx[k] = CX + rx * scale
                gridPy[k] = CY - 20f + ry * scale
                gridValid[k] = true
            }
        }

        // Aurora ribbon arching over the curved planet
        val auroraHue = 130f + t * 18f + s.treble * 50f
        p.begin(80f, 120f + sin(t) * 20f)
        for (i in 1..20) {
            val frac = i.toFloat() / 20f
            val ax = 80f + frac * 800f
            val ay = 95f + sin(frac * 5f + t * 1.6f) * (24f + s.mid * 28f) +
                bandSample(s, frac) * -35f
            p.to(ax, ay)
        }
        p.stroke(p.ink(auroraHue, 0.7f, 0.9f), 2.8f)

        renderProjectedGrid(
            p, nx, nz,
            rowBaseHue = 160f + t * 11f,
            rowHueStep = 4.5f,
            colHue = 210f + s.bass * 45f,
            rowWidth = 2.2f,
            colWidth = 1.8f,
            alphaScale = 0.92f
        )
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = clamp01((x - edge0) / (edge1 - edge0))
        return t * t * (3f - 2f * t)
    }

    // =========================================================================
    // FAMILY 2: LASER TUNNELS (5..9)
    // =========================================================================

    private fun drawNeonAperture(p: Plot, t: Float, s: Signal) {
        val rings = 20
        val sides = 8
        val travel = t * 2.8f + s.bassTime * 2.2f
        val scroll = travel
        val baseHue = t * 24f

        for (ir in 0 until rings) {
            val zRaw = (ir.toFloat() - (scroll - kotlin.math.floor(scroll.toDouble()).toFloat()))
            val z = (if (zRaw < 0.2f) zRaw + rings.toFloat() else zRaw) * 0.55f + 0.6f
            val band = bandSample(s, ir.toFloat() / rings.toFloat())
            val radius = (2.6f + band * 1.4f + s.beat * 0.35f) * (310f / z)
            val rot = t * 0.6f + ir * 0.14f + s.mid * 0.4f
            val cx = CX + sin(t * 0.9f + z * 0.2f) * (35f / z)
            val cy = CY + cos(t * 0.7f + z * 0.25f) * (25f / z)
            val alpha = clamp01(1.1f - z / 12f)
            val hue = baseHue + ir * 14f + band * 40f

            for (iv in 0 until sides) {
                val a = rot + iv.toFloat() * TWO_PI / sides.toFloat()
                val px = cx + cos(a) * radius
                val py = cy + sin(a) * radius
                val k = ir * sides + iv
                ringPx[k] = px
                ringPy[k] = py
                if (iv == 0) p.begin(px, py) else p.to(px, py)
            }
            p.to(ringPx[ir * sides], ringPy[ir * sides])
            p.stroke(p.ink(hue, alpha, 0.92f), 2.4f + s.bass * 1.1f)
        }

        // Radial laser beams from core outward
        for (iv in 0 until sides) {
            val a = t * 0.6f + iv.toFloat() * TWO_PI / sides.toFloat()
            val reach = 420f + s.treble * 90f
            val x1 = CX + cos(a) * (24f + s.beat * 12f)
            val y1 = CY + sin(a) * (24f + s.beat * 12f)
            val x2 = CX + cos(a) * reach
            val y2 = CY + sin(a) * reach
            p.line(x1, y1, x2, y2, p.ink(baseHue + 180f + iv * 15f, 0.55f, 0.95f), 2.0f)
        }

        // Pulsing iris core
        p.circle(CX, CY, 16f + s.bass * 24f, p.ink(baseHue + 90f, 0.85f, 0.9f), 2.5f)
    }

    private fun drawHelixConduit(p: Plot, t: Float, s: Signal) {
        val rings = 24
        val sides = 12
        val travel = t * 3.2f + s.bassTime * 2.0f
        val scroll = travel
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val hueBase = 175f + t * 20f

        for (ir in 0 until rings) {
            val z = (ir.toFloat() + (1f - zFrac)) * 0.48f + 0.7f
            val cx = CX + sin(t * 1.1f + z * 0.35f) * 110f / z
            val cy = CY + cos(t * 0.85f + z * 0.35f) * 75f / z
            val band = bandSample(s, ir.toFloat() / rings.toFloat())
            val r = (2.3f + band * 1.1f) * (290f / z)
            val rot = t * 0.9f + z * (0.45f + s.mid * 0.5f)
            val alpha = clamp01(1.05f - z / 12.5f)

            for (iv in 0 until sides) {
                val a = rot + iv.toFloat() * TWO_PI / sides.toFloat()
                val px = cx + cos(a) * r
                val py = cy + sin(a) * r
                val k = ir * sides + iv
                ringPx[k] = px
                ringPy[k] = py
                if (iv == 0) p.begin(px, py) else p.to(px, py)
            }
            p.to(ringPx[ir * sides], ringPy[ir * sides])
            p.stroke(p.ink(hueBase + ir * 9f, alpha * 0.65f, 0.85f), 2.0f)
        }

        // 4 helical laser rails
        for (h in 0 until 4) {
            val iv = h * 3
            val railHue = hueBase + 140f + h * 35f
            for (ir in 0 until rings) {
                val k = ir * sides + iv
                if (ir == 0) p.begin(ringPx[k], ringPy[k]) else p.to(ringPx[k], ringPy[k])
            }
            p.stroke(p.ink(railHue, 0.9f, 0.95f), 2.8f + s.treble * 1.2f)
        }
    }

    private fun drawPrismCorridor(p: Plot, t: Float, s: Signal) {
        val rings = 22
        val travel = t * 3.5f + s.bassTime * 2.4f
        val scroll = travel
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val hueBase = 40f + t * 18f

        for (ir in 0 until rings) {
            val z = (ir.toFloat() + (1f - zFrac)) * 0.52f + 0.65f
            val isAlt = (ir % 2) == 1
            val pulseWave = sin(z * 1.1f - t * 5f) * (0.35f + s.beat * 0.6f)
            val r = (2.7f + pulseWave + bandSample(s, ir.toFloat() / rings.toFloat()) * 0.9f) * (310f / z)
            val rot = t * 0.45f + (if (isAlt) PI.toFloat() / 4f else 0f) + z * 0.08f
            val cx = CX + cos(t * 0.7f + z * 0.2f) * 50f / z
            val cy = CY + sin(t * 0.9f + z * 0.2f) * 40f / z
            val alpha = clamp01(1.1f - z / 12f)

            for (iv in 0 until 4) {
                val a = rot + iv.toFloat() * HALF_PI
                val px = cx + cos(a) * r
                val py = cy + sin(a) * r
                val k = ir * 4 + iv
                ringPx[k] = px
                ringPy[k] = py
                if (iv == 0) p.begin(px, py) else p.to(px, py)
            }
            p.to(ringPx[ir * 4], ringPy[ir * 4])
            p.stroke(p.ink(hueBase + (if (isAlt) 170f else 0f) + ir * 6f, alpha, 0.92f), 2.5f)
        }

        // Corner laser trusses connecting every second frame
        for (iv in 0 until 4) {
            p.begin(ringPx[iv], ringPy[iv])
            var ir = 2
            while (ir < rings) {
                p.to(ringPx[ir * 4 + iv], ringPy[ir * 4 + iv])
                ir += 2
            }
            p.stroke(p.ink(hueBase + 220f + iv * 15f, 0.6f, 0.9f), 2.0f + s.mid)
        }
    }

    private fun drawWarpGate(p: Plot, t: Float, s: Signal) {
        val rings = 18
        val scroll = (t * 2.6f + s.bassTime * 2.0f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val baseHue = 200f + t * 15f

        // Segmented rotating arc gates
        for (ir in 0 until rings) {
            val z = (ir.toFloat() + (1f - zFrac)) * 0.6f + 0.7f
            val dir = if (ir % 2 == 0) 1f else -1f
            val baseAngle = t * (0.8f + (ir % 3) * 0.35f) * dir + ir * 0.5f
            val band = bandSample(s, ir.toFloat() / rings.toFloat())
            val r = (2.6f + band * 1.2f) * (310f / z)
            val alpha = clamp01(1.1f - z / 11.5f)
            val hue = baseHue + ir * 16f

            // 3 arc segments per gate
            for (seg in 0 until 3) {
                val a0 = baseAngle + seg.toFloat() * TWO_PI / 3f
                val span = 1.15f + s.mid * 0.45f
                for (step in 0..5) {
                    val a = a0 + (step.toFloat() / 5f) * span
                    val px = CX + cos(a) * r
                    val py = CY + sin(a) * r
                    if (step == 0) p.begin(px, py) else p.to(px, py)
                }
                p.stroke(p.ink(hue + seg * 18f, alpha, 0.9f), 2.8f + s.beat * 0.8f)
            }
        }

        // Radial warp speed streaks
        val streakCount = 24
        for (i in 0 until streakCount) {
            val angle = i.toFloat() * TWO_PI / streakCount.toFloat() + sin(t * 0.4f) * 0.2f
            val phase = (t * (1.8f + hash01(i + 10) * 1.5f) + hash01(i + 50)) % 1f
            val r0 = 30f + phase * 360f
            val len = 35f + phase * (95f + s.bass * 110f + s.treble * 60f)
            val x1 = CX + cos(angle) * r0
            val y1 = CY + sin(angle) * r0
            val x2 = CX + cos(angle) * (r0 + len)
            val y2 = CY + sin(angle) * (r0 + len)
            p.line(x1, y1, x2, y2, p.ink(baseHue + 120f + i * 5f, clamp01(1f - phase * 0.5f), 0.9f), 2.0f)
        }
    }

    private fun drawWaveformBore(p: Plot, t: Float, s: Signal) {
        val rings = 18
        val verts = 24
        val scroll = (t * 3.0f + s.bassTime * 2.1f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val hueBase = 265f + t * 22f

        for (ir in 0 until rings) {
            val z = (ir.toFloat() + (1f - zFrac)) * 0.58f + 0.75f
            val alpha = clamp01(1.1f - z / 11.5f)
            val cx = CX + sin(t * 0.7f + z * 0.22f) * 55f / z
            val cy = CY + cos(t * 0.9f + z * 0.22f) * 40f / z
            val baseR = 2.6f + s.bass * 0.7f

            for (iv in 0 until verts) {
                val frac = iv.toFloat() / verts.toFloat()
                val angle = frac * TWO_PI + t * 0.35f + ir * 0.06f
                val w = waveSample(s, frac + ir * 0.05f) * (0.95f + s.mid * 0.7f)
                val b = bandSample(s, abs(frac * 2f - 1f)) * 0.65f
                val r = (baseR + w + b) * (300f / z)
                val px = cx + cos(angle) * r
                val py = cy + sin(angle) * r
                val k = ir * verts + iv
                ringPx[k] = px
                ringPy[k] = py
                if (iv == 0) p.begin(px, py) else p.to(px, py)
            }
            p.to(ringPx[ir * verts], ringPy[ir * verts])
            p.stroke(p.ink(hueBase + ir * 11f, alpha, 0.92f), 2.3f)
        }

        // Longitudinal spline ribs every 4th vertex
        for (iv in 0 until verts step 4) {
            p.begin(ringPx[iv], ringPy[iv])
            for (ir in 1 until rings) {
                p.to(ringPx[ir * verts + iv], ringPy[ir * verts + iv])
            }
            p.stroke(p.ink(hueBase + 160f + iv * 4f, 0.55f, 0.85f), 2.0f)
        }
    }

    // =========================================================================
    // FAMILY 3: PERSPECTIVE STAR FIELDS (10..14)
    // =========================================================================

    private fun drawHyperdriveStreaks(p: Plot, t: Float, s: Signal) {
        val count = 150
        val speed = 1.6f + s.bass * 2.8f + s.beat * 0.8f
        val travel = t * 1.6f + s.bassTime * 2.8f + s.beatTime * 0.8f
        val vanX = CX + sin(t * 0.45f) * 90f
        val vanY = CY + cos(t * 0.37f) * 55f
        val hueBase = 195f + t * 12f

        for (i in 0 until count) {
            val sx = (hash01(i * 3 + 1) - 0.5f) * 28f
            val sy = (hash01(i * 3 + 2) - 0.5f) * 18f
            val zSeed = hash01(i * 3 + 3) * 10f
            val z = 10f - ((zSeed + travel) % 9.5f)
            val prevZ = z + 0.35f + speed * 0.22f

            val x1 = vanX + sx * (340f / prevZ)
            val y1 = vanY + sy * (340f / prevZ)
            val x2 = vanX + sx * (340f / z)
            val y2 = vanY + sy * (340f / z)

            if (x2 < -60f || x2 > W + 60f || y2 < -60f || y2 > H + 60f) continue

            val band = s.bands[i % 32]
            val alpha = clamp01((1f - z / 10.5f) * (0.65f + band * 0.4f))
            val hue = hueBase + (i % 12) * 10f + s.treble * 40f
            val width = 1.8f + (1f - z / 10f) * 1.6f + band * 1.0f
            p.line(x1, y1, x2, y2, p.ink(hue, alpha, 0.82f), width)
            if (z < 3.2f) {
                p.circle(x2, y2, 2.2f + band * 2.5f, p.ink(hue + 20f, alpha, 0.5f), 0f)
            }
        }
    }

    private fun drawSpiralGalaxy(p: Plot, t: Float, s: Signal) {
        val count = 165
        val rot = (t * 0.35f + s.midTime * 0.35f)
        val tilt = 0.65f + sin(t * 0.28f) * 0.22f
        val cosTilt = cos(tilt)
        val sinTilt = sin(tilt)
        val hueBase = 215f + t * 10f

        // Galactic core glow
        p.circle(CX, CY, 22f + s.bass * 18f, p.ink(45f + s.bass * 25f, 0.35f, 0.85f), 0f)
        p.circle(CX, CY, 10f + s.beat * 8f, p.ink(55f, 0.75f, 0.6f), 0f)

        for (i in 0 until count) {
            val arm = (i % 3).toFloat() * TWO_PI / 3f
            val rNorm = hash01(i * 5 + 7)
            val r = 0.8f + rNorm * 9.5f + s.bass * 0.9f
            val angle = arm + r * 0.65f - rot + (hash01(i * 5 + 11) - 0.5f) * 0.45f
            val gx = cos(angle) * r
            val gz = sin(angle) * r
            val gy = (hash01(i * 5 + 13) - 0.5f) * (1.2f * (1f - rNorm * 0.6f))

            // Tilt around X axis and project
            val ry = gy * cosTilt - gz * sinTilt
            val rz = gy * sinTilt + gz * cosTilt + 13.5f
            if (rz <= 1.2f) continue

            val scale = 520f / rz
            val px = CX + gx * scale
            val py = CY + ry * scale
            if (px < -10f || px > W + 10f || py < -10f || py > H + 10f) continue

            val band = bandSample(s, rNorm)
            val rad = (1.6f + (1f - rNorm) * 2.0f + band * 2.8f) * (12f / rz)
            val hue = hueBase + rNorm * 120f + arm * 15f
            val alpha = clamp01(0.45f + (1f - rz / 24f) * 0.55f + band * 0.25f)
            p.circle(px, py, rad, p.ink(hue, alpha, 0.85f), 0f)
        }
    }

    private fun drawConstellationDrift(p: Plot, t: Float, s: Signal) {
        val clusters = 18
        val starsPerCluster = 6
        val travel = t * 1.4f + s.bassTime * 1.6f
        val hueBase = 170f + t * 14f

        for (c in 0 until clusters) {
            val czSeed = hash01(c * 7 + 3) * 10f
            val zBase = 10.5f - ((czSeed + travel) % 9.5f)
            val cx3d = (hash01(c * 7 + 1) - 0.5f) * 16f
            val cy3d = (hash01(c * 7 + 2) - 0.5f) * 10f
            val band = s.bands[c % 32]
            val alpha = clamp01((1f - zBase / 11f) * (0.75f + s.mid * 0.25f))
            val hue = hueBase + c * 18f

            var firstX = 0f
            var firstY = 0f
            for (j in 0 until starsPerCluster) {
                val ox = (hash01(c * 31 + j * 3 + 1) - 0.5f) * (2.6f + band * 1.4f)
                val oy = (hash01(c * 31 + j * 3 + 2) - 0.5f) * (2.6f + band * 1.4f)
                val oz = (hash01(c * 31 + j * 3 + 3) - 0.5f) * 1.8f
                val z = max(0.8f, zBase + oz)
                val scale = 340f / z
                val px = CX + (cx3d + ox) * scale
                val py = CY + (cy3d + oy) * scale
                starX[j] = px
                starY[j] = py
                if (j == 0) {
                    firstX = px
                    firstY = py
                    p.begin(px, py)
                } else {
                    p.to(px, py)
                }
            }
            p.to(firstX, firstY)
            p.stroke(p.ink(hue, alpha * 0.55f, 0.85f), 1.8f)

            for (j in 0 until starsPerCluster) {
                val rad = 2.2f + (1f - zBase / 11f) * 2.4f + band * 2.2f
                p.circle(starX[j], starY[j], rad, p.ink(hue + 30f, alpha, 0.7f), 0f)
            }
        }
    }

    private fun drawVortexNebula(p: Plot, t: Float, s: Signal) {
        val count = 95
        val travel = t * 1.5f + s.bassTime * 1.9f
        val swirlSpeed = 1.4f + s.mid * 1.5f
        val hueBase = 275f + t * 16f

        for (i in 0 until count) {
            val zSeed = hash01(i * 4 + 1) * 9.5f
            val baseR = 1.2f + hash01(i * 4 + 2) * 7.5f
            val baseA = hash01(i * 4 + 3) * TWO_PI
            val zHead = 10f - ((zSeed + travel) % 9.2f)
            val band = s.bands[i % 32]
            val alpha = clamp01((1f - zHead / 10.2f) * (0.7f + band * 0.35f))
            val hue = hueBase + baseR * 16f + s.treble * 35f

            // 4-segment curved vortex arc per star
            for (seg in 0..3) {
                val z = zHead + seg.toFloat() * 0.24f
                val swirl = baseA + t * swirlSpeed + (10f - z) * (0.28f + s.bass * 0.2f)
                val r = baseR * (0.45f + z * 0.08f)
                val scale = 330f / z
                val px = CX + cos(swirl) * r * scale * 0.14f
                val py = CY + sin(swirl) * r * scale * 0.14f
                if (seg == 0) p.begin(px, py) else p.to(px, py)
            }
            p.stroke(p.ink(hue, alpha, 0.9f), 2.0f + band * 1.5f)
        }
    }

    private fun drawMeteorShower(p: Plot, t: Float, s: Signal) {
        val count = 75
        val travel = t * 2.4f + s.bassTime * 2.5f
        val hueBase = 25f + t * 18f

        for (i in 0 until count) {
            val seed = hash01(i * 5 + 2) * 10f
            val prog = (seed + travel * (0.7f + hash01(i * 5 + 4) * 0.6f)) % 10f
            val z = 10.5f - prog
            // Diagonal sweep from upper-right toward lower-left foreground
            val x0 = (hash01(i * 5 + 1) - 0.2f) * 18f - prog * 0.95f
            val y0 = (hash01(i * 5 + 3) - 0.8f) * 11f + prog * 0.65f
            val zTail = z + 0.55f + s.treble * 0.45f
            val xTail = x0 + 0.55f * 0.95f
            val yTail = y0 - 0.55f * 0.65f

            val px = CX + x0 * (340f / z)
            val py = CY + y0 * (340f / z)
            val tx = CX + xTail * (340f / zTail)
            val ty = CY + yTail * (340f / zTail)

            if (px < -80f || px > W + 80f || py < -80f || py > H + 80f) continue

            val band = s.bands[i % 32]
            val alpha = clamp01(1f - z / 11f)
            val hue = hueBase + (i % 10) * 14f
            p.line(tx, ty, px, py, p.ink(hue, alpha, 0.9f), 2.0f + (1f - z / 11f) * 1.8f + band * 1.2f)
            p.circle(px, py, 2.2f + band * 2.8f, p.ink(hue + 35f, alpha, 0.65f), 0f)
        }

        // Beat-reactive atmospheric impact ring
        if (s.beat > 0.15f) {
            val r = 30f + (1f - s.beat) * 180f
            p.circle(CX - 90f, CY + 55f, r, p.ink(hueBase + 160f, s.beat * 0.45f, 0.85f), 2.2f)
        }
    }

    // =========================================================================
    // FAMILY 4: TWISTING POLYGON WORMHOLES (15..19)
    // =========================================================================

    private fun drawTorsionHex(p: Plot, t: Float, s: Signal) {
        val rings = 26
        val sides = 6
        val scroll = (t * 2.8f + s.bassTime * 2.0f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val hueBase = 150f + t * 18f

        for (ir in 0 until rings) {
            val z = (ir.toFloat() + (1f - zFrac)) * 0.45f + 0.7f
            val cx = CX + sin(t * 0.9f + z * 0.32f) * 125f / z
            val cy = CY + cos(t * 0.65f + z * 0.28f) * 85f / z
            val band = bandSample(s, ir.toFloat() / rings.toFloat())
            val r = (2.5f + band * 1.2f + s.beat * 0.3f) * (300f / z)
            val twist = sin(t * 0.7f + z * 0.25f) * (2.2f + s.mid * 1.4f)
            val alpha = clamp01(1.1f - z / 12.5f)

            for (iv in 0 until sides) {
                val a = twist + iv.toFloat() * TWO_PI / sides.toFloat()
                val px = cx + cos(a) * r
                val py = cy + sin(a) * r
                val k = ir * sides + iv
                ringPx[k] = px
                ringPy[k] = py
                if (iv == 0) p.begin(px, py) else p.to(px, py)
            }
            p.to(ringPx[ir * sides], ringPy[ir * sides])
            p.stroke(p.ink(hueBase + ir * 10f, alpha, 0.9f), 2.3f)
        }

        for (iv in 0 until sides) {
            p.begin(ringPx[iv], ringPy[iv])
            for (ir in 1 until rings) {
                p.to(ringPx[ir * sides + iv], ringPy[ir * sides + iv])
            }
            p.stroke(p.ink(hueBase + 165f + iv * 15f, 0.7f, 0.9f), 2.2f)
        }
    }

    private fun drawPentagramVortex(p: Plot, t: Float, s: Signal) {
        val rings = 24
        val verts = 10
        val scroll = (t * 2.6f + s.bassTime * 2.2f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val hueBase = 310f + t * 20f

        for (ir in 0 until rings) {
            val z = (ir.toFloat() + (1f - zFrac)) * 0.48f + 0.75f
            val cx = CX + cos(t * 0.8f + z * 0.3f) * 90f / z
            val cy = CY + sin(t * 1.0f + z * 0.3f) * 70f / z
            val band = bandSample(s, ir.toFloat() / rings.toFloat())
            val outerR = (3.1f + s.bass * 1.1f + band * 0.8f) * (295f / z)
            val innerR = (1.35f + s.treble * 0.6f) * (295f / z)
            val rot = t * 1.1f + z * 0.42f
            val alpha = clamp01(1.1f - z / 12.2f)

            for (iv in 0 until verts) {
                val r = if (iv % 2 == 0) outerR else innerR
                val a = rot + iv.toFloat() * TWO_PI / verts.toFloat()
                val px = cx + cos(a) * r
                val py = cy + sin(a) * r
                val k = ir * verts + iv
                ringPx[k] = px
                ringPy[k] = py
                if (iv == 0) p.begin(px, py) else p.to(px, py)
            }
            p.to(ringPx[ir * verts], ringPy[ir * verts])
            p.stroke(p.ink(hueBase + ir * 12f, alpha, 0.92f), 2.2f)
        }

        // Outer star tip ribbons
        for (iv in 0 until verts step 2) {
            p.begin(ringPx[iv], ringPy[iv])
            for (ir in 1 until rings) {
                p.to(ringPx[ir * verts + iv], ringPy[ir * verts + iv])
            }
            p.stroke(p.ink(hueBase + 150f + iv * 12f, 0.65f, 0.9f), 2.0f)
        }
    }

    private fun drawKinkedTesseract(p: Plot, t: Float, s: Signal) {
        val rings = 20
        val scroll = (t * 2.5f + s.bassTime * 1.8f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val hueBase = 185f + t * 15f

        for (ir in 0 until rings) {
            val z = (ir.toFloat() + (1f - zFrac)) * 0.56f + 0.7f
            val cx = CX + sin(t * 0.75f + z * 0.25f) * 95f / z
            val cy = CY + cos(t * 0.95f + z * 0.25f) * 65f / z
            val band = bandSample(s, ir.toFloat() / rings.toFloat())
            val rOuter = (2.8f + band * 1.0f) * (300f / z)
            val rInner = (1.45f + s.mid * 0.7f) * (300f / z)
            val rotOuter = t * 0.55f + z * 0.35f
            val rotInner = -(t * 0.9f + s.midTime * 0.8f) + z * 0.35f
            val alpha = clamp01(1.1f - z / 12f)

            // Outer square
            for (iv in 0 until 4) {
                val a = rotOuter + iv.toFloat() * HALF_PI
                val px = cx + cos(a) * rOuter
                val py = cy + sin(a) * rOuter
                ringPx[iv] = px
                ringPy[iv] = py
                if (iv == 0) p.begin(px, py) else p.to(px, py)
            }
            p.to(ringPx[0], ringPy[0])
            p.stroke(p.ink(hueBase + ir * 9f, alpha, 0.9f), 2.3f)

            // Inner counter-rotating square
            for (iv in 0 until 4) {
                val a = rotInner + iv.toFloat() * HALF_PI
                val px = cx + cos(a) * rInner
                val py = cy + sin(a) * rInner
                ringPx[4 + iv] = px
                ringPy[4 + iv] = py
                if (iv == 0) p.begin(px, py) else p.to(px, py)
            }
            p.to(ringPx[4], ringPy[4])
            p.stroke(p.ink(hueBase + 150f + ir * 9f, alpha * 0.85f, 0.9f), 2.0f)

            // Diagonal struts every 3rd slice
            if (ir % 3 == 0) {
                val strutColor = p.ink(hueBase + 75f, alpha * 0.55f, 0.85f)
                for (iv in 0 until 4) {
                    p.line(ringPx[iv], ringPy[iv], ringPx[4 + iv], ringPy[4 + iv], strutColor, 1.8f)
                }
            }
        }
    }

    private fun drawPetalSingularity(p: Plot, t: Float, s: Signal) {
        val rings = 22
        val verts = 18
        val scroll = (t * 2.6f + s.bassTime * 2.0f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val hueBase = 25f + t * 18f

        for (ir in 0 until rings) {
            val z = (ir.toFloat() + (1f - zFrac)) * 0.5f + 0.7f
            // Figure-eight Lissajous path
            val cx = CX + sin(t * 0.8f + z * 0.25f) * 120f / z
            val cy = CY + sin(t * 1.6f + z * 0.5f) * 65f / z
            val band = bandSample(s, ir.toFloat() / rings.toFloat())
            val twist = t * 0.65f + z * 0.35f
            val alpha = clamp01(1.1f - z / 12f)

            for (iv in 0 until verts) {
                val frac = iv.toFloat() / verts.toFloat()
                val angle = frac * TWO_PI + twist
                val petal = 2.3f + sin(frac * TWO_PI * 6f + t * 2.2f) * (0.55f + s.mid * 0.6f) +
                    band * 0.75f + waveSample(s, frac) * 0.35f
                val r = petal * (300f / z)
                val px = cx + cos(angle) * r
                val py = cy + sin(angle) * r
                val k = ir * verts + iv
                ringPx[k] = px
                ringPy[k] = py
                if (iv == 0) p.begin(px, py) else p.to(px, py)
            }
            p.to(ringPx[ir * verts], ringPy[ir * verts])
            p.stroke(p.ink(hueBase + ir * 10f, alpha, 0.9f), 2.1f)
        }

        // 6 longitudinal petal crest ribbons
        for (iv in 0 until verts step 3) {
            p.begin(ringPx[iv], ringPy[iv])
            for (ir in 1 until rings) {
                p.to(ringPx[ir * verts + iv], ringPy[ir * verts + iv])
            }
            p.stroke(p.ink(hueBase + 185f + iv * 6f, 0.55f, 0.9f), 1.9f)
        }
    }

    private fun drawHyperbolicBraid(p: Plot, t: Float, s: Signal) {
        val rings = 22
        val scroll = (t * 2.9f + s.bassTime * 2.2f)
        val zFrac = scroll - kotlin.math.floor(scroll.toDouble()).toFloat()
        val hueA = 195f + t * 18f
        val hueB = 335f + t * 18f

        for (tube in 0 until 2) {
            val phaseOffset = tube.toFloat() * PI.toFloat()
            val dir = if (tube == 0) 1f else -1f
            val baseHue = if (tube == 0) hueA else hueB

            for (ir in 0 until rings) {
                val z = (ir.toFloat() + (1f - zFrac)) * 0.5f + 0.75f
                val braidA = t * 1.4f + z * 0.55f + phaseOffset
                val braidR = (1.1f + s.bass * 0.5f) * (290f / z)
                val cx = CX + cos(braidA) * braidR
                val cy = CY + sin(braidA) * braidR * 0.75f
                val band = bandSample(s, ir.toFloat() / rings.toFloat())
                val r = (1.45f + band * 0.75f) * (290f / z)
                val rot = dir * (t * 1.2f + z * 0.5f)
                val alpha = clamp01(1.1f - z / 12f)

                for (iv in 0 until 3) {
                    val a = rot + iv.toFloat() * TWO_PI / 3f
                    val px = cx + cos(a) * r
                    val py = cy + sin(a) * r
                    val k = ir * 3 + iv
                    ringPx[k] = px
                    ringPy[k] = py
                    if (iv == 0) p.begin(px, py) else p.to(px, py)
                }
                p.to(ringPx[ir * 3], ringPy[ir * 3])
                p.stroke(p.ink(baseHue + ir * 8f, alpha, 0.92f), 2.2f)
            }

            for (iv in 0 until 3) {
                p.begin(ringPx[iv], ringPy[iv])
                for (ir in 1 until rings) {
                    p.to(ringPx[ir * 3 + iv], ringPy[ir * 3 + iv])
                }
                p.stroke(p.ink(baseHue + 35f, 0.65f, 0.9f), 2.0f)
            }
        }
    }

    // =========================================================================
    // FAMILY 5: 3D TORUS POINT CLOUDS (20..24)
    // =========================================================================

    private fun drawDonutNebula(p: Plot, t: Float, s: Signal) {
        val nu = 24
        val nv = 12
        val rx = t * 0.55f + sin(t * 0.3f) * 0.3f
        val ry = t * 0.75f + s.mid * 0.4f
        val cosX = cos(rx); val sinX = sin(rx)
        val cosY = cos(ry); val sinY = sin(ry)
        val majorR = 3.2f + s.bass * 0.75f
        val hueBase = 190f + t * 14f

        for (iu in 0 until nu) {
            val uFrac = iu.toFloat() / nu.toFloat()
            val u = uFrac * TWO_PI
            val cosU = cos(u); val sinU = sin(u)
            val band = bandSample(s, uFrac)
            val minorR = 1.15f + band * 0.95f + s.beat * 0.2f

            for (iv in 0 until nv) {
                val v = iv.toFloat() * TWO_PI / nv.toFloat()
                val ring = majorR + minorR * cos(v)
                val x0 = ring * cosU
                val y0 = ring * sinU
                val z0 = minorR * sin(v)

                // Rotate around X then Y
                val y1 = y0 * cosX - z0 * sinX
                val z1 = y0 * sinX + z0 * cosX
                val x2 = x0 * cosY + z1 * sinY
                val z2 = -x0 * sinY + z1 * cosY + 8.5f

                val scale = 460f / z2
                val px = CX + x2 * scale
                val py = CY + y1 * scale
                val depthNorm = clamp01((13.5f - z2) / 9f)
                val rad = 1.8f + depthNorm * 3.0f + band * 1.8f
                val hue = hueBase + uFrac * 180f + iv * 10f
                p.circle(px, py, rad, p.ink(hue, 0.35f + depthNorm * 0.65f, 0.9f), 0f)
            }
        }
    }

    private fun drawMobiusKnot(p: Plot, t: Float, s: Signal) {
        val nu = 44
        val nv = 6
        val rx = t * 0.48f
        val ry = t * 0.68f
        val cosX = cos(rx); val sinX = sin(rx)
        val cosY = cos(ry); val sinY = sin(ry)
        val hueBase = 295f + t * 16f

        // (3, 2) trefoil torus knot spine + tube cloud
        for (iu in 0 until nu) {
            val uFrac = iu.toFloat() / nu.toFloat()
            val u = uFrac * TWO_PI
            val band = bandSample(s, uFrac)
            val rCore = 2.4f + 0.95f * cos(3f * u) + s.bass * 0.45f
            val cx0 = rCore * cos(2f * u)
            val cy0 = rCore * sin(2f * u)
            val cz0 = (0.95f + s.mid * 0.4f) * sin(3f * u)

            // Tangent approximation for tube normal
            val tubeR = 0.42f + band * 0.45f
            for (iv in 0 until nv) {
                val v = iv.toFloat() * TWO_PI / nv.toFloat() + u * 2f + t * 1.5f
                val x0 = cx0 + cos(v) * tubeR * cos(2f * u)
                val y0 = cy0 + cos(v) * tubeR * sin(2f * u)
                val z0 = cz0 + sin(v) * tubeR

                val y1 = y0 * cosX - z0 * sinX
                val z1 = y0 * sinX + z0 * cosX
                val x2 = x0 * cosY + z1 * sinY
                val z2 = -x0 * sinY + z1 * cosY + 8.5f

                val scale = 460f / z2
                val px = CX + x2 * scale
                val py = CY + y1 * scale
                val depthNorm = clamp01((13f - z2) / 9f)
                val rad = 1.8f + depthNorm * 2.8f + band * 1.5f
                p.circle(px, py, rad, p.ink(hueBase + uFrac * 240f, 0.35f + depthNorm * 0.65f, 0.9f), 0f)
            }
        }
    }

    private fun drawShellHarmonics(p: Plot, t: Float, s: Signal) {
        val rx = t * 0.45f
        val ry = t * 0.6f
        val cosX = cos(rx); val sinX = sin(rx)
        val cosY = cos(ry); val sinY = sin(ry)
        val hueBase = 125f + t * 15f

        // Outer harmonic torus
        val nuOut = 20
        val nvOut = 9
        for (iu in 0 until nuOut) {
            val uFrac = iu.toFloat() / nuOut.toFloat()
            val u = uFrac * TWO_PI
            val band = bandSample(s, uFrac)
            for (iv in 0 until nvOut) {
                val v = iv.toFloat() * TWO_PI / nvOut.toFloat()
                val harmonic = sin(4f * u + 3f * v + t * 2.5f) * (0.28f + s.treble * 0.45f) +
                    waveSample(s, uFrac) * 0.35f
                val majorR = 3.4f + s.bass * 0.5f
                val minorR = 1.05f + harmonic + band * 0.5f
                val ring = majorR + minorR * cos(v)
                val x0 = ring * cos(u)
                val y0 = ring * sin(u)
                val z0 = minorR * sin(v)

                val y1 = y0 * cosX - z0 * sinX
                val z1 = y0 * sinX + z0 * cosX
                val x2 = x0 * cosY + z1 * sinY
                val z2 = -x0 * sinY + z1 * cosY + 9.0f

                val scale = 470f / z2
                val depthNorm = clamp01((14f - z2) / 9f)
                p.circle(
                    CX + x2 * scale,
                    CY + y1 * scale,
                    1.6f + depthNorm * 2.6f,
                    p.ink(hueBase + uFrac * 140f, 0.3f + depthNorm * 0.65f, 0.88f),
                    0f
                )
            }
        }

        // Inner counter-tilting torus
        val nuIn = 16
        val nvIn = 6
        val rx2 = -t * 0.85f
        val cosX2 = cos(rx2); val sinX2 = sin(rx2)
        for (iu in 0 until nuIn) {
            val uFrac = iu.toFloat() / nuIn.toFloat()
            val u = uFrac * TWO_PI
            for (iv in 0 until nvIn) {
                val v = iv.toFloat() * TWO_PI / nvIn.toFloat()
                val majorR = 1.65f + s.mid * 0.45f
                val minorR = 0.55f + s.bass * 0.35f
                val ring = majorR + minorR * cos(v)
                val x0 = ring * cos(u)
                val y0 = ring * sin(u)
                val z0 = minorR * sin(v)

                val y1 = y0 * cosX2 - z0 * sinX2
                val z1 = y0 * sinX2 + z0 * cosX2
                val x2 = x0 * cosY + z1 * sinY
                val z2 = -x0 * sinY + z1 * cosY + 9.0f

                val scale = 470f / z2
                val depthNorm = clamp01((14f - z2) / 9f)
                p.circle(
                    CX + x2 * scale,
                    CY + y1 * scale,
                    1.7f + depthNorm * 2.2f,
                    p.ink(hueBase + 185f + uFrac * 90f, 0.45f + depthNorm * 0.55f, 0.92f),
                    0f
                )
            }
        }
    }

    private fun drawSaturnianRing(p: Plot, t: Float, s: Signal) {
        val tilt = 1.15f + sin(t * 0.35f) * 0.2f
        val spin = t * 0.65f
        val cosT = cos(tilt); val sinT = sin(tilt)
        val hueBase = 35f + t * 12f

        // Central pulsing planetoid core
        val coreR = 52f + s.bass * 24f + s.beat * 10f
        p.circle(CX, CY, coreR, p.ink(hueBase + 180f, 0.35f, 0.85f), 0f)
        p.circle(CX, CY, coreR * 0.72f, p.ink(hueBase + 205f, 0.65f, 0.75f), 2.2f)

        // Wide flattened accretion torus cloud
        val nu = 36
        val nv = 7
        for (iu in 0 until nu) {
            val uFrac = iu.toFloat() / nu.toFloat()
            val u = uFrac * TWO_PI + spin
            val band = bandSample(s, uFrac)
            for (iv in 0 until nv) {
                val v = iv.toFloat() * TWO_PI / nv.toFloat()
                val majorR = 3.55f + band * 0.45f
                val minorRx = 1.45f + s.mid * 0.4f
                val minorRz = 0.22f + s.treble * 0.45f
                val ring = majorR + minorRx * cos(v)
                val x0 = ring * cos(u)
                val y0 = ring * sin(u)
                val z0 = minorRz * sin(v)

                val y1 = y0 * cosT - z0 * sinT
                val z1 = y0 * sinT + z0 * cosT + 9.2f
                val scale = 470f / z1
                val depthNorm = clamp01((14f - z1) / 9f)
                val rad = 1.6f + depthNorm * 2.5f + band * 1.4f
                val hue = hueBase + uFrac * 90f + iv * 12f
                p.circle(CX + x0 * scale, CY + y1 * scale, rad, p.ink(hue, 0.35f + depthNorm * 0.65f, 0.9f), 0f)
            }
        }
    }

    private fun drawVortexTorus(p: Plot, t: Float, s: Signal) {
        val nu = 22
        val nv = 10
        val rx = t * 0.5f
        val ry = t * 0.7f
        val cosX = cos(rx); val sinX = sin(rx)
        val cosY = cos(ry); val sinY = sin(ry)
        val poloidalFlow = (t * 2.2f + s.bassTime * 2.4f)
        val hueBase = 240f + t * 18f

        for (iu in 0 until nu) {
            val uFrac = iu.toFloat() / nu.toFloat()
            val u = uFrac * TWO_PI
            val cosU = cos(u); val sinU = sin(u)
            val band = bandSample(s, uFrac)
            val majorR = 3.1f + s.bass * 0.6f
            val minorR = 1.25f + band * 0.75f

            for (iv in 0 until nv) {
                val v = iv.toFloat() * TWO_PI / nv.toFloat() + poloidalFlow
                val vPrev = v - (0.28f + s.mid * 0.25f)

                val ring1 = majorR + minorR * cos(v)
                val x0 = ring1 * cosU; val y0 = ring1 * sinU; val z0 = minorR * sin(v)
                val y1 = y0 * cosX - z0 * sinX; val z1 = y0 * sinX + z0 * cosX
                val x2 = x0 * cosY + z1 * sinY; val z2 = -x0 * sinY + z1 * cosY + 8.6f

                val ring0 = majorR + minorR * cos(vPrev)
                val px0 = ring0 * cosU; val py0 = ring0 * sinU; val pz0 = minorR * sin(vPrev)
                val py1 = py0 * cosX - pz0 * sinX; val pz1 = py0 * sinX + pz0 * cosX
                val px2 = px0 * cosY + pz1 * sinY; val pz2 = -px0 * sinY + pz1 * cosY + 8.6f

                val s2 = 460f / z2
                val s1 = 460f / pz2
                val depthNorm = clamp01((13.5f - z2) / 9f)
                val hue = hueBase + uFrac * 160f + (iv.toFloat() / nv.toFloat()) * 60f
                val alpha = 0.35f + depthNorm * 0.65f
                p.line(
                    CX + px2 * s1,
                    CY + py1 * s1,
                    CX + x2 * s2,
                    CY + y1 * s2,
                    p.ink(hue, alpha, 0.9f),
                    1.8f + depthNorm * 1.8f + band
                )
            }
        }
    }
}
