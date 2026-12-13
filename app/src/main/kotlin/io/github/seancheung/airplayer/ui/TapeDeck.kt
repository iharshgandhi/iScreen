package io.github.seancheung.airplayer.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.seancheung.airplayer.audio.TrackInfo
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val REF_W = 840f
private const val REF_H = 255f

private const val DECK_W = 390f
private const val DECK_H = 210f
private const val DECK_X = (REF_W - DECK_W) * 0.5f // 225f
private const val DECK_Y = 26f

private const val WELL_X = DECK_X + 111f // 336f
private const val WELL_Y = DECK_Y + 42f  // 68f
private const val WELL_W = 168f
private const val WELL_H = 108f

private const val CASSETTE_W = 148f
private const val CASSETTE_H = 92f
private const val CASSETTE_REST_X = WELL_X + (WELL_W - CASSETTE_W) * 0.5f // 346f
private const val CASSETTE_REST_Y = WELL_Y + (WELL_H - CASSETTE_H) * 0.5f // 76f

private const val BASELINE_Y = DECK_Y + DECK_H // 236f grounded tabletop baseline
private const val CASE_STACK_COUNT = 4
private const val CASE_W = 148f
private const val CASE_SPINE_H = 14f
private const val CASE_TOP_DEPTH_Y = 54f
private const val LEFT_STACK_X = 46f
private const val RIGHT_STACK_X = REF_W - LEFT_STACK_X - CASE_W // 672f
private const val FRAME_INTERVAL_24FPS_NANOS = 41_666_667L

@Composable
internal fun TapeDeck(
    track: TrackInfo,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    val activeArt = track.coverArt
    val lastPlayedArt = track.previousArt
    var activeKey by remember { mutableStateOf(track.sequence) }
    var prevCaseArt by remember { mutableStateOf(lastPlayedArt) }
    val pendingCaseArt = lastPlayedArt
    val swapProgress = remember { Animatable(1f) }

    // Restoring the room should show history without replaying the last swap.
    LaunchedEffect(track.sequence) {
        if (activeKey == track.sequence) return@LaunchedEffect
        activeKey = track.sequence
        if (activeKey != 0L) {
            swapProgress.snapTo(0f)
            swapProgress.animateTo(1f, tween(durationMillis = 650, easing = LinearEasing))
        } else swapProgress.snapTo(1f)
        prevCaseArt = lastPlayedArt
    }

    val isSwapping = swapProgress.value < 0.999f

    // Reel rotation and VU needles advance only while actively playing and seated, capped at 24fps.
    // Pausing freezes the exact reel angle.
    var reelAngle by remember { mutableFloatStateOf(0f) }
    var vuPhase by remember { mutableFloatStateOf(0f) }
    var vuLevelL by remember { mutableFloatStateOf(0f) }
    var vuLevelR by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(playing, isSwapping) {
        if (!playing || isSwapping) {
            vuLevelL = 0f
            vuLevelR = 0f
            return@LaunchedEffect
        }
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { now ->
                if (lastNanos == 0L) {
                    lastNanos = now
                } else {
                    val elapsedNanos = now - lastNanos
                    if (elapsedNanos >= FRAME_INTERVAL_24FPS_NANOS) {
                        val dt = (elapsedNanos / 1_000_000_000f).coerceIn(0f, 0.1f)
                        reelAngle = (reelAngle + dt * 112f) % 360f
                        vuPhase += dt
                        val targetL = (0.48f + 0.24f * sin(vuPhase * 5.3f) +
                            0.16f * sin(vuPhase * 11.7f) + 0.08f * cos(vuPhase * 19.1f)).coerceIn(0.12f, 0.94f)
                        val targetR = (0.45f + 0.22f * cos(vuPhase * 4.9f + 0.7f) +
                            0.17f * sin(vuPhase * 13.1f) + 0.09f * sin(vuPhase * 21.3f)).coerceIn(0.12f, 0.94f)
                        val lerpRate = (dt * 14f).coerceIn(0f, 1f)
                        vuLevelL += (targetL - vuLevelL) * lerpRate
                        vuLevelR += (targetR - vuLevelR) * lerpRate
                        lastNanos = now
                    }
                }
            }
        }
    }

    // Only one previous small cover reference plus current (for active/pending).
    val currentCover = remember(activeArt) { activeArt?.takeUnless { it.isRecycled }?.asImageBitmap() }
    val leftBaseBitmap = remember(lastPlayedArt, prevCaseArt, isSwapping) {
        val bmp = if (isSwapping) prevCaseArt else lastPlayedArt
        bmp?.takeIf { !it.isRecycled }?.asImageBitmap()
    }
    val leftIncomingBitmap = remember(pendingCaseArt, isSwapping) {
        if (!isSwapping) null else pendingCaseArt?.takeIf { !it.isRecycled }?.asImageBitmap()
    }

    Canvas(modifier = modifier) {
        val scale = minOf(size.width / REF_W, size.height / REF_H)
        if (scale <= 0f) return@Canvas
        val originX = (size.width - REF_W * scale) * 0.5f
        val originY = (size.height - REF_H * scale) * 0.5f

        withTransform({
            translate(originX, originY)
            scale(scale, scale, Offset.Zero)
        }) {
            val p = swapProgress.value
            val doorOpen = when {
                p >= 0.999f -> 0f
                p < 0.18f -> easeOutCubic(p / 0.18f)
                p < 0.82f -> 1f
                else -> 1f - easeInOutCubic((p - 0.82f) / 0.18f)
            }

            val landingCrossfade = when {
                !isSwapping -> 0f
                p < 0.44f -> 0f
                p < 0.64f -> easeInOutCubic((p - 0.44f) / 0.20f)
                else -> 1f
            }

            // 1. Permanent left fixed stack of 4 solid 3D clear tinted plastic cases (last played art on top case)
            drawCassetteCaseStack(
                frontLeftX = LEFT_STACK_X,
                baselineY = BASELINE_Y,
                isLeftSide = true,
                topArt = leftBaseBitmap,
                crossfadeToArt = leftIncomingBitmap,
                crossfadeAlpha = landingCrossfade,
            )

            // 2. Permanent right fixed stack of 4 solid 3D clear tinted plastic cases (current sleeve, no fake queue)
            drawCassetteCaseStack(
                frontLeftX = RIGHT_STACK_X,
                baselineY = BASELINE_Y,
                isLeftSide = false,
                topArt = currentCover,
                crossfadeToArt = null,
                crossfadeAlpha = 0f,
            )

            // 3. Main 2008 dark graphite tape deck chassis & rear of open cassette well
            drawDeckBody(
                playing = playing && !isSwapping,
                vuLevelL = vuLevelL,
                vuLevelR = vuLevelR,
            )

            // 4. Cassette inside well or sliding between fixed stacks and deck
            if (!isSwapping) {
                drawCassette(
                    x = CASSETTE_REST_X,
                    y = CASSETTE_REST_Y,
                    scale = 1f,
                    rotationDeg = 0f,
                    reelAngle = reelAngle,
                )
            } else {
                when {
                    // Door opening: seated old cassette visible inside well
                    p < 0.18f -> {
                        drawCassette(
                            x = CASSETTE_REST_X,
                            y = CASSETTE_REST_Y,
                            scale = 1f,
                            rotationDeg = 0f,
                            reelAngle = reelAngle,
                        )
                    }
                    // Old cassette slides from deck well -> lands onto left fixed stack
                    p in 0.18f..0.48f -> {
                        val t = easeInOutCubic((p - 0.18f) / 0.30f)
                        val cx = lerp(CASSETTE_REST_X, LEFT_STACK_X + 26f, t)
                        val arcLift = sin(t * PI.toFloat()) * 24f
                        val cy = lerp(CASSETTE_REST_Y, 124f, t) - arcLift
                        val sc = lerp(1f, 0.62f, t)
                        val rot = lerp(0f, -6f, t)
                        drawCassette(
                            x = cx,
                            y = cy,
                            scale = sc,
                            rotationDeg = rot,
                            reelAngle = reelAngle,
                        )
                    }
                    // New cassette slides from right fixed stack -> enters open well
                    p in 0.50f..0.82f -> {
                        val t = easeInOutCubic((p - 0.50f) / 0.32f)
                        val cx = lerp(RIGHT_STACK_X + 28f, CASSETTE_REST_X, t)
                        val arcLift = sin(t * PI.toFloat()) * 24f
                        val cy = lerp(124f, CASSETTE_REST_Y, t) - arcLift
                        val sc = lerp(0.62f, 1f, t)
                        val rot = lerp(6f, 0f, t)
                        drawCassette(
                            x = cx,
                            y = cy,
                            scale = sc,
                            rotationDeg = rot,
                            reelAngle = reelAngle,
                        )
                    }
                    // Door closing over seated new cassette
                    else -> {
                        drawCassette(
                            x = CASSETTE_REST_X,
                            y = CASSETTE_REST_Y,
                            scale = 1f,
                            rotationDeg = 0f,
                            reelAngle = reelAngle,
                        )
                    }
                }
            }

            // 5. Hinged glass window door over the cassette well
            drawHingedDoor(openFraction = doorOpen)
        }
    }
}

private fun DrawScope.drawDeckBody(
    playing: Boolean,
    vuLevelL: Float,
    vuLevelR: Float,
) {
    // Tabletop shadow under deck
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0x88000000), Color(0x00000000)),
            startY = DECK_Y + DECK_H - 12f,
            endY = DECK_Y + DECK_H + 16f,
        ),
        topLeft = Offset(DECK_X + 8f, DECK_Y + DECK_H - 8f),
        size = Size(DECK_W - 16f, 22f),
        cornerRadius = CornerRadius(10f, 10f),
    )

    // Two machined rubber-ringed hi-fi feet
    drawFoot(x = DECK_X + 26f, y = DECK_Y + DECK_H - 10f, w = 44f, h = 10f)
    drawFoot(x = DECK_X + DECK_W - 70f, y = DECK_Y + DECK_H - 10f, w = 44f, h = 10f)

    val bodyH = DECK_H - 8f // 202f chassis height

    // Outer dark graphite anodized aluminum chassis
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF3E4248),
                Color(0xFF282B30),
                Color(0xFF1A1C20),
            ),
            startY = DECK_Y,
            endY = DECK_Y + bodyH,
        ),
        topLeft = Offset(DECK_X, DECK_Y),
        size = Size(DECK_W, bodyH),
        cornerRadius = CornerRadius(8f, 8f),
    )

    // Subtle horizontal brushed-metal lines
    val brushTop = DECK_Y + 4f
    val brushBottom = DECK_Y + bodyH - 4f
    var lineY = brushTop
    while (lineY < brushBottom) {
        drawLine(
            color = Color(0x09FFFFFF),
            start = Offset(DECK_X + 4f, lineY),
            end = Offset(DECK_X + DECK_W - 4f, lineY),
            strokeWidth = 0.7f,
        )
        lineY += 2.8f
    }

    // Top-left specular chamfer & bottom-right shadow bevel
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(Color(0x55FFFFFF), Color(0x11FFFFFF), Color(0x66000000)),
            start = Offset(DECK_X, DECK_Y),
            end = Offset(DECK_X + DECK_W, DECK_Y + bodyH),
        ),
        topLeft = Offset(DECK_X + 0.8f, DECK_Y + 0.8f),
        size = Size(DECK_W - 1.6f, bodyH - 1.6f),
        cornerRadius = CornerRadius(7.5f, 7.5f),
        style = Stroke(width = 1.5f),
    )

    // Recessed inner fascia panel
    val fasciaX = DECK_X + 12f
    val fasciaY = DECK_Y + 12f
    val fasciaW = DECK_W - 24f
    val fasciaH = bodyH - 24f
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF17191C), Color(0xFF212429), Color(0xFF191B1F)),
            startY = fasciaY,
            endY = fasciaY + fasciaH,
        ),
        topLeft = Offset(fasciaX, fasciaY),
        size = Size(fasciaW, fasciaH),
        cornerRadius = CornerRadius(5f, 5f),
    )
    drawRoundRect(
        color = Color(0x33FFFFFF),
        topLeft = Offset(fasciaX, fasciaY),
        size = Size(fasciaW, fasciaH),
        cornerRadius = CornerRadius(5f, 5f),
        style = Stroke(width = 0.8f),
    )

    // Corner faceplate screws
    val screwOffsets = listOf(
        Offset(DECK_X + 7f, DECK_Y + 7f),
        Offset(DECK_X + DECK_W - 7f, DECK_Y + 7f),
        Offset(DECK_X + 7f, DECK_Y + bodyH - 7f),
        Offset(DECK_X + DECK_W - 7f, DECK_Y + bodyH - 7f),
    )
    for (c in screwOffsets) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF666C75), Color(0xFF25282D)),
                center = Offset(c.x - 0.8f, c.y - 0.8f),
                radius = 3.2f,
            ),
            radius = 2.6f,
            center = c,
        )
        drawLine(
            color = Color(0xAA0C0D0F),
            start = Offset(c.x - 1.5f, c.y - 0.5f),
            end = Offset(c.x + 1.5f, c.y + 0.5f),
            strokeWidth = 0.7f,
        )
    }

    // Left faceplate: Power indicator LED, transport bar (non-interactive skeuomorphic keys),
    // headphone socket, and machined bias/level knob
    val leftPanelX = fasciaX + 10f
    // Status LED (static: bright warm amber-green when playing, dim amber when paused)
    val ledCenter = Offset(leftPanelX + 6f, fasciaY + 14f)
    drawCircle(color = Color(0xFF0A0B0D), radius = 4.2f, center = ledCenter)
    drawCircle(
        color = if (playing) Color(0xFFFFB648) else Color(0xFF5A3E18),
        radius = 2.7f,
        center = ledCenter,
    )
    if (playing) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x88FFBE55), Color(0x00FFBE55)),
                center = ledCenter,
                radius = 8f,
            ),
            radius = 8f,
            center = ledCenter,
        )
    }

    // Chrome accent bar
    drawLine(
        brush = Brush.horizontalGradient(
            colors = listOf(Color(0x44FFFFFF), Color(0x88CFD6E0), Color(0x22FFFFFF)),
            startX = leftPanelX + 16f,
            endX = leftPanelX + 76f,
        ),
        start = Offset(leftPanelX + 16f, fasciaY + 14f),
        end = Offset(leftPanelX + 76f, fasciaY + 14f),
        strokeWidth = 1.2f,
    )

    // Knurled metallic rotary knob
    val knobCenter = Offset(leftPanelX + 38f, fasciaY + 56f)
    drawCircle(color = Color(0x99000000), radius = 19f, center = Offset(knobCenter.x + 1.5f, knobCenter.y + 2.5f))
    drawCircle(
        brush = Brush.sweepGradient(
            colors = listOf(
                Color(0xFF5C626B),
                Color(0xFF2A2E34),
                Color(0xFF6B727C),
                Color(0xFF202328),
                Color(0xFF5C626B),
            ),
            center = knobCenter,
        ),
        radius = 17f,
        center = knobCenter,
    )
    drawCircle(
        color = Color(0x44FFFFFF),
        radius = 16.5f,
        center = knobCenter,
        style = Stroke(width = 0.8f),
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFF3E434A), Color(0xFF23262B)),
            center = Offset(knobCenter.x - 3f, knobCenter.y - 3f),
            radius = 13f,
        ),
        radius = 12.5f,
        center = knobCenter,
    )
    drawLine(
        color = Color(0xFFFFB24A),
        start = Offset(knobCenter.x + 5f, knobCenter.y - 5f),
        end = Offset(knobCenter.x + 9.5f, knobCenter.y - 9.5f),
        strokeWidth = 1.5f,
        cap = StrokeCap.Round,
    )

    // 1/4" gold-rimmed headphone jack
    val jackCenter = Offset(leftPanelX + 12f, fasciaY + 104f)
    drawCircle(color = Color(0xFFC59B43), radius = 6.2f, center = jackCenter)
    drawCircle(color = Color(0xFF15171A), radius = 4.4f, center = jackCenter)
    drawCircle(color = Color(0xFF060708), radius = 2.6f, center = jackCenter)

    // Skeuomorphic metallic transport keys (5 brushed keys, no text)
    val keysY = fasciaY + 132f
    val keyW = 14f
    val keyH = 22f
    for (i in 0 until 5) {
        val kx = leftPanelX + i * (keyW + 2.5f)
        val isPlayKey = (i == 2 && playing)
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = if (isPlayKey) {
                    listOf(Color(0xFF42474F), Color(0xFF2D3138))
                } else {
                    listOf(Color(0xFF5A606A), Color(0xFF34383F), Color(0xFF22252A))
                },
                startY = keysY + if (isPlayKey) 1.5f else 0f,
                endY = keysY + keyH,
            ),
            topLeft = Offset(kx, keysY + if (isPlayKey) 1.5f else 0f),
            size = Size(keyW, keyH - if (isPlayKey) 1.5f else 0f),
            cornerRadius = CornerRadius(2f, 2f),
        )
        drawLine(
            color = if (isPlayKey) Color(0xFFFFB24A) else Color(0x55FFFFFF),
            start = Offset(kx + 2f, keysY + 2.5f),
            end = Offset(kx + keyW - 2f, keysY + 2.5f),
            strokeWidth = 1.1f,
        )
    }

    // Center cassette well recess & mechanical transport interior
    drawRoundRect(
        color = Color(0xFF0A0B0D),
        topLeft = Offset(WELL_X - 2f, WELL_Y - 2f),
        size = Size(WELL_W + 4f, WELL_H + 4f),
        cornerRadius = CornerRadius(5f, 5f),
    )
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF121417), Color(0xFF1D2025), Color(0xFF0F1114)),
            startY = WELL_Y,
            endY = WELL_Y + WELL_H,
        ),
        topLeft = Offset(WELL_X, WELL_Y),
        size = Size(WELL_W, WELL_H),
        cornerRadius = CornerRadius(4f, 4f),
    )
    // Interior metallic head block & capstans
    drawRect(
        brush = Brush.horizontalGradient(
            colors = listOf(Color(0xFF2D3138), Color(0xFF4F5560), Color(0xFF2D3138)),
            startX = WELL_X + 54f,
            endX = WELL_X + 114f,
        ),
        topLeft = Offset(WELL_X + 54f, WELL_Y + WELL_H - 12f),
        size = Size(60f, 10f),
    )
    drawCircle(color = Color(0xFF7B828E), radius = 2.6f, center = Offset(WELL_X + 34f, WELL_Y + WELL_H - 9f))
    drawCircle(color = Color(0xFF7B828E), radius = 2.6f, center = Offset(WELL_X + WELL_W - 34f, WELL_Y + WELL_H - 9f))

    // Right faceplate: Dual warm amber VU meters
    val vuX = WELL_X + WELL_W + 12f
    val vuW = (fasciaX + fasciaW - 8f) - vuX
    val vuH = 62f
    drawVuMeter(x = vuX, y = fasciaY + 14f, w = vuW, h = vuH, level = vuLevelL)
    drawVuMeter(x = vuX, y = fasciaY + 86f, w = vuW, h = vuH, level = vuLevelR)
}

private fun DrawScope.drawFoot(x: Float, y: Float, w: Float, h: Float) {
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(Color(0xFF1C1E22), Color(0xFF4F555E), Color(0xFF22252A)),
            startX = x,
            endX = x + w,
        ),
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(2.5f, 2.5f),
    )
    drawLine(
        color = Color(0xFF0A0B0D),
        start = Offset(x + 2f, y + h - 2f),
        end = Offset(x + w - 2f, y + h - 2f),
        strokeWidth = 2f,
    )
}

private fun DrawScope.drawVuMeter(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    level: Float,
) {
    // Bezel frame
    drawRoundRect(
        color = Color(0xFF090A0C),
        topLeft = Offset(x - 1.5f, y - 1.5f),
        size = Size(w + 3f, h + 3f),
        cornerRadius = CornerRadius(4f, 4f),
    )

    // Warm amber backlit dial
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFFFCA68),
                Color(0xFFEB8F24),
                Color(0xFF9C4B0C),
                Color(0xFF471E04),
            ),
            center = Offset(x + w * 0.5f, y + h * 0.72f),
            radius = w * 0.75f,
        ),
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(3f, 3f),
    )

    val pivot = Offset(x + w * 0.5f, y + h * 1.05f)
    val arcR = h * 0.80f

    // Scale tick marks along arc (-130° to -50°)
    val startDeg = -132f
    val endDeg = -48f
    val steps = 12
    for (i in 0..steps) {
        val frac = i / steps.toFloat()
        val deg = startDeg + (endDeg - startDeg) * frac
        val rad = deg * (PI / 180.0).toFloat()
        val innerR = arcR - if (i % 3 == 0) 6f else 3.5f
        val tickColor = if (frac >= 0.75f) Color(0xFFA81D13) else Color(0xFF2B1606)
        drawLine(
            color = tickColor,
            start = Offset(pivot.x + cos(rad) * innerR, pivot.y + sin(rad) * innerR),
            end = Offset(pivot.x + cos(rad) * arcR, pivot.y + sin(rad) * arcR),
            strokeWidth = if (i % 3 == 0) 1.3f else 0.8f,
            cap = StrokeCap.Round,
        )
    }

    // Needle clipped inside meter window
    val meterClip = Path().apply {
        addRoundRect(RoundRect(x, y, x + w, y + h, CornerRadius(3f, 3f)))
    }
    clipPath(meterClip) {
        val needleDeg = startDeg + (endDeg - startDeg) * level.coerceIn(0f, 1f)
        val needleRad = needleDeg * (PI / 180.0).toFloat()
        val tipLen = arcR + 4f
        val tip = Offset(pivot.x + cos(needleRad) * tipLen, pivot.y + sin(needleRad) * tipLen)

        // Needle shadow
        drawLine(
            color = Color(0x44000000),
            start = Offset(pivot.x + 1.5f, pivot.y + 1.5f),
            end = Offset(tip.x + 1.5f, tip.y + 1.5f),
            strokeWidth = 1.6f,
        )
        // Needle body
        drawLine(
            color = Color(0xFF1B120C),
            start = pivot,
            end = tip,
            strokeWidth = 1.3f,
            cap = StrokeCap.Round,
        )
        // Pivot cap
        drawCircle(color = Color(0xFF1F1D1B), radius = 6f, center = Offset(x + w * 0.5f, y + h - 2f))

        // Top glass highlight
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0x36FFFFFF), Color(0x00FFFFFF)),
                startY = y,
                endY = y + h * 0.35f,
            ),
            topLeft = Offset(x, y),
            size = Size(w, h * 0.35f),
        )
    }

    drawRoundRect(
        color = Color(0x44FFFFFF),
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(3f, 3f),
        style = Stroke(width = 0.7f),
    )
}

private fun DrawScope.drawCassette(
    x: Float,
    y: Float,
    scale: Float,
    rotationDeg: Float,
    reelAngle: Float,
) {
    withTransform({
        translate(x, y)
        rotate(degrees = rotationDeg, pivot = Offset(CASSETTE_W * scale * 0.5f, CASSETTE_H * scale * 0.5f))
        scale(scale, scale, Offset.Zero)
    }) {
        // Subtle drop shadow under cassette
        drawRoundRect(
            color = Color(0x55000000),
            topLeft = Offset(2f, 3f),
            size = Size(CASSETTE_W, CASSETTE_H),
            cornerRadius = CornerRadius(5f, 5f),
        )

        // Cream cassette shell
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFF6EFE0), Color(0xFFE7DEC9), Color(0xFFD6CCB4)),
                startY = 0f,
                endY = CASSETTE_H,
            ),
            topLeft = Offset.Zero,
            size = Size(CASSETTE_W, CASSETTE_H),
            cornerRadius = CornerRadius(5f, 5f),
        )
        drawRoundRect(
            color = Color(0x55FFFFFF),
            topLeft = Offset(0.6f, 0.6f),
            size = Size(CASSETTE_W - 1.2f, CASSETTE_H - 1.2f),
            cornerRadius = CornerRadius(4.8f, 4.8f),
            style = Stroke(width = 1f),
        )

        // Cream label inset with retro red horizontal stripes
        val labelX = 11f
        val labelY = 9f
        val labelW = CASSETTE_W - 22f
        val labelH = 54f
        drawRoundRect(
            color = Color(0xFFFDF8EC),
            topLeft = Offset(labelX, labelY),
            size = Size(labelW, labelH),
            cornerRadius = CornerRadius(3f, 3f),
        )
        // Two bold red stripes + thin accent stripe
        drawRect(
            color = Color(0xFFC93026),
            topLeft = Offset(labelX, labelY + 7f),
            size = Size(labelW, 6.5f),
        )
        drawRect(
            color = Color(0xFFA8231B),
            topLeft = Offset(labelX, labelY + 15.5f),
            size = Size(labelW, 2.5f),
        )
        drawRect(
            color = Color(0xFFC93026),
            topLeft = Offset(labelX, labelY + labelH - 9f),
            size = Size(labelW, 4.5f),
        )

        // Smoked acrylic center tape window
        val winX = 25f
        val winY = 27f
        val winW = CASSETTE_W - 50f
        val winH = 26f
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF1A1B1E), Color(0xFF282A2E), Color(0xFF151619)),
                startY = winY,
                endY = winY + winH,
            ),
            topLeft = Offset(winX, winY),
            size = Size(winW, winH),
            cornerRadius = CornerRadius(4f, 4f),
        )

        // Two rotating reels inside the window
        val leftReelCenter = Offset(winX + 20f, winY + winH * 0.5f)
        val rightReelCenter = Offset(winX + winW - 20f, winY + winH * 0.5f)
        val winClip = Path().apply {
            addRoundRect(RoundRect(winX, winY, winX + winW, winY + winH, CornerRadius(4f, 4f)))
        }
        clipPath(winClip) {
            // Magnetic tape pack rings around hubs
            drawCircle(color = Color(0xFF3A271C), radius = 16.5f, center = leftReelCenter)
            drawCircle(color = Color(0xFF3A271C), radius = 14.5f, center = rightReelCenter)
            drawTapeReel(center = leftReelCenter, angleDeg = reelAngle)
            drawTapeReel(center = rightReelCenter, angleDeg = reelAngle)

            // Center dark tape bridge between hubs
            drawRect(
                color = Color(0xFF161719),
                topLeft = Offset(leftReelCenter.x + 12f, winY + 5f),
                size = Size((rightReelCenter.x - leftReelCenter.x) - 24f, winH - 10f),
            )
            // Subtle glass sheen across tape window
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0x28FFFFFF), Color(0x00FFFFFF)),
                    start = Offset(winX, winY),
                    end = Offset(winX + winW * 0.6f, winY + winH),
                ),
                topLeft = Offset(winX, winY),
                size = Size(winW, winH),
            )
        }

        // Bottom trapezoidal cassette bridge
        val bridge = Path().apply {
            moveTo(24f, CASSETTE_H)
            lineTo(32f, CASSETTE_H - 18f)
            lineTo(CASSETTE_W - 32f, CASSETTE_H - 18f)
            lineTo(CASSETTE_W - 24f, CASSETTE_H)
            close()
        }
        drawPath(
            path = bridge,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFEAE1CD), Color(0xFFCFC4AA)),
                startY = CASSETTE_H - 18f,
                endY = CASSETTE_H,
            ),
        )
        drawPath(path = bridge, color = Color(0x33000000), style = Stroke(width = 0.8f))

        // Alignment holes & corner screws
        drawCircle(color = Color(0xFF232529), radius = 3.2f, center = Offset(44f, CASSETTE_H - 8f))
        drawCircle(color = Color(0xFF232529), radius = 3.2f, center = Offset(CASSETTE_W - 44f, CASSETTE_H - 8f))
        drawCircle(color = Color(0xFF232529), radius = 2.2f, center = Offset(CASSETTE_W * 0.5f, CASSETTE_H - 10f))
        val screws = listOf(
            Offset(7f, 7f),
            Offset(CASSETTE_W - 7f, 7f),
            Offset(7f, CASSETTE_H - 7f),
            Offset(CASSETTE_W - 7f, CASSETTE_H - 7f),
        )
        for (s in screws) {
            drawCircle(color = Color(0xFF8C8474), radius = 1.8f, center = s)
        }
    }
}

private fun DrawScope.drawTapeReel(center: Offset, angleDeg: Float) {
    rotate(degrees = angleDeg, pivot = center) {
        drawCircle(color = Color(0xFFF5EFE2), radius = 9.5f, center = center)
        drawCircle(color = Color(0xFF1E2024), radius = 5.5f, center = center)
        // 6 inner drive teeth
        for (i in 0 until 6) {
            val rad = (i * 60f) * (PI / 180.0).toFloat()
            val p1 = Offset(center.x + cos(rad) * 3.5f, center.y + sin(rad) * 3.5f)
            val p2 = Offset(center.x + cos(rad) * 6.5f, center.y + sin(rad) * 6.5f)
            drawLine(
                color = Color(0xFFF5EFE2),
                start = p1,
                end = p2,
                strokeWidth = 1.6f,
                cap = StrokeCap.Square,
            )
        }
        // 3 radial spoke cutouts on hub flange for unmistakable rotation feedback
        for (i in 0 until 3) {
            val rad = (i * 120f + 20f) * (PI / 180.0).toFloat()
            val p1 = Offset(center.x + cos(rad) * 6.5f, center.y + sin(rad) * 6.5f)
            val p2 = Offset(center.x + cos(rad) * 9.2f, center.y + sin(rad) * 9.2f)
            drawLine(
                color = Color(0xFFB52B22),
                start = p1,
                end = p2,
                strokeWidth = 1.4f,
            )
        }
    }
}

private fun DrawScope.drawHingedDoor(openFraction: Float) {
    // Hinged at the bottom edge of the cassette well; foreshortens vertically & tilts outward as it opens
    val hingeY = WELL_Y + WELL_H
    val doorH = WELL_H * (1f - 0.56f * openFraction)
    val doorTop = hingeY - doorH
    val topInset = 7f * openFraction

    val doorPath = Path().apply {
        moveTo(WELL_X + topInset, doorTop)
        lineTo(WELL_X + WELL_W - topInset, doorTop)
        lineTo(WELL_X + WELL_W, hingeY)
        lineTo(WELL_X, hingeY)
        close()
    }

    // Smoked glass interior
    drawPath(
        path = doorPath,
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0x28D4E2F0),
                Color(0x1614181E),
                Color(0x320B0D10),
            ),
            startY = doorTop,
            endY = hingeY,
        ),
    )

    // Diagonal specular glass streak
    clipPath(doorPath) {
        val streak = Path().apply {
            moveTo(WELL_X + 18f, doorTop)
            lineTo(WELL_X + 54f, doorTop)
            lineTo(WELL_X + 26f, hingeY)
            lineTo(WELL_X - 4f, hingeY)
            close()
        }
        drawPath(
            path = streak,
            brush = Brush.linearGradient(
                colors = listOf(Color(0x2EFFFFFF), Color(0x04FFFFFF)),
                start = Offset(WELL_X, doorTop),
                end = Offset(WELL_X + 50f, hingeY),
            ),
        )
    }

    // Graphite door frame & chrome top lip
    drawPath(
        path = doorPath,
        color = Color(0xFF424750),
        style = Stroke(width = 2.2f, join = StrokeJoin.Round),
    )
    drawLine(
        color = Color(0x88E0E6EE),
        start = Offset(WELL_X + topInset + 2f, doorTop + 1f),
        end = Offset(WELL_X + WELL_W - topInset - 2f, doorTop + 1f),
        strokeWidth = 1.1f,
    )
}

private val CASE_STRIPE_COLORS = listOf(
    Color(0xFFD15A24), // bottom: burnt orange
    Color(0xFF2B7A78), // 2nd: vintage teal
    Color(0xFFC99228), // 3rd: mustard gold
    Color(0xFFC93026), // top: classic crimson
)

private fun DrawScope.drawCassetteCaseStack(
    frontLeftX: Float,
    baselineY: Float,
    isLeftSide: Boolean,
    topArt: ImageBitmap?,
    crossfadeToArt: ImageBitmap?,
    crossfadeAlpha: Float,
) {
    val perspLeftDx = if (isLeftSide) 22f else -16f
    val perspRightDx = if (isLeftSide) 16f else -22f
    val stackOffsets = if (isLeftSide) {
        listOf(0f, -1.2f, 0.8f, -0.4f)
    } else {
        listOf(0f, 1.2f, -0.8f, 0.4f)
    }

    // Table contact shadow grounded on baselineY = 236f
    val baseFl = Offset(frontLeftX, baselineY)
    val baseFr = Offset(frontLeftX + CASE_W, baselineY)
    val baseBl = Offset(frontLeftX + perspLeftDx, baselineY - CASE_TOP_DEPTH_Y)
    val baseBr = Offset(frontLeftX + CASE_W + perspRightDx, baselineY - CASE_TOP_DEPTH_Y)
    val shadowPad = 6f
    val shadowPath = Path().apply {
        moveTo(baseFl.x - shadowPad, baselineY + 5f)
        lineTo(baseFr.x + shadowPad, baselineY + 5f)
        lineTo(baseBr.x + shadowPad * 0.8f, baseBr.y + 8f)
        lineTo(baseBl.x - shadowPad * 0.8f, baseBl.y + 8f)
        close()
    }
    drawPath(
        path = shadowPath,
        brush = Brush.verticalGradient(
            colors = listOf(Color(0x38000000), Color(0x88000000), Color(0x00000000)),
            startY = baselineY - 18f,
            endY = baselineY + 10f,
        ),
    )
    // Sharp contact line directly beneath bottom case
    drawLine(
        color = Color(0xAA000000),
        start = Offset(frontLeftX + 1f, baselineY + 0.5f),
        end = Offset(frontLeftX + CASE_W - 1f, baselineY + 0.5f),
        strokeWidth = 2.2f,
        cap = StrokeCap.Round,
    )

    // Draw 4 solid 3D rectangular clear tinted plastic cases from bottom (0) to top (3)
    for (i in 0 until CASE_STACK_COUNT) {
        val dx = stackOffsets[i]
        val caseBotY = baselineY - i * CASE_SPINE_H
        val caseTopY = caseBotY - CASE_SPINE_H
        val flX = frontLeftX + dx
        val frX = flX + CASE_W
        val blX = flX + perspLeftDx
        val brX = frX + perspRightDx

        drawCassetteCase3D(
            flX = flX,
            frX = frX,
            blX = blX,
            brX = brX,
            frontTopY = caseTopY,
            frontBotY = caseBotY,
            backTopY = caseTopY - CASE_TOP_DEPTH_Y,
            backBotY = caseBotY - CASE_TOP_DEPTH_Y,
            isLeftSide = isLeftSide,
            isTopCase = (i == CASE_STACK_COUNT - 1),
            hasInterCaseShadow = (i > 0),
            stripeColor = CASE_STRIPE_COLORS[i],
            topArt = if (i == CASE_STACK_COUNT - 1) topArt else null,
            crossfadeToArt = if (i == CASE_STACK_COUNT - 1) crossfadeToArt else null,
            crossfadeAlpha = if (i == CASE_STACK_COUNT - 1) crossfadeAlpha else 0f,
        )
    }
}

private fun DrawScope.drawCassetteCase3D(
    flX: Float,
    frX: Float,
    blX: Float,
    brX: Float,
    frontTopY: Float,
    frontBotY: Float,
    backTopY: Float,
    backBotY: Float,
    isLeftSide: Boolean,
    isTopCase: Boolean,
    hasInterCaseShadow: Boolean,
    stripeColor: Color,
    topArt: ImageBitmap?,
    crossfadeToArt: ImageBitmap?,
    crossfadeAlpha: Float,
) {
    // 1. Inter-case contact shadow along seam with case below
    if (hasInterCaseShadow) {
        drawLine(
            color = Color(0x88000000),
            start = Offset(flX + 1f, frontBotY),
            end = Offset(frX - 1f, frontBotY),
            strokeWidth = 1.6f,
        )
    }

    // 2. Inner side face (facing the center deck)
    drawCaseSideFace(
        frontTop = Offset(if (isLeftSide) frX else flX, frontTopY),
        frontBot = Offset(if (isLeftSide) frX else flX, frontBotY),
        backTop = Offset(if (isLeftSide) brX else blX, backTopY),
        backBot = Offset(if (isLeftSide) brX else blX, backBotY),
        isLeftSide = isLeftSide,
    )

    // 3. Full visible top face on top case (with integrated paper J-card & album art)
    if (isTopCase) {
        drawCaseTopFace(
            fl = Offset(flX, frontTopY),
            fr = Offset(frX, frontTopY),
            br = Offset(brX, backTopY),
            bl = Offset(blX, backTopY),
            isLeftSide = isLeftSide,
            stripeColor = stripeColor,
            topArt = topArt,
            crossfadeToArt = crossfadeToArt,
            crossfadeAlpha = crossfadeAlpha,
        )
    }

    // 4. Heavy chunky front spine with ivory label & colored stripe
    drawCaseFrontSpine(
        x = flX,
        y = frontTopY,
        w = CASE_W,
        h = CASE_SPINE_H,
        stripeColor = stripeColor,
    )
}

private fun DrawScope.drawCaseSideFace(
    frontTop: Offset,
    frontBot: Offset,
    backTop: Offset,
    backBot: Offset,
    isLeftSide: Boolean,
) {
    val sidePath = Path().apply {
        moveTo(frontTop.x, frontTop.y)
        lineTo(backTop.x, backTop.y)
        lineTo(backBot.x, backBot.y)
        lineTo(frontBot.x, frontBot.y)
        close()
    }

    // Clear tinted smoky plastic side wall
    drawPath(
        path = sidePath,
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xD6363A42), Color(0xE021242A), Color(0xEA17191D)),
            startY = backTop.y,
            endY = frontBot.y,
        ),
    )

    // Faint internal cassette/paper insert edge visible through clear tinted plastic
    val innerTopFront = lerpOffset(frontTop, frontBot, 0.25f)
    val innerTopBack = lerpOffset(backTop, backBot, 0.25f)
    val innerBotFront = lerpOffset(frontTop, frontBot, 0.72f)
    val innerBotBack = lerpOffset(backTop, backBot, 0.72f)
    val innerPath = Path().apply {
        val startFrac = 0.10f
        val endFrac = 0.88f
        val p1 = lerpOffset(innerTopFront, innerTopBack, startFrac)
        val p2 = lerpOffset(innerTopFront, innerTopBack, endFrac)
        val p3 = lerpOffset(innerBotFront, innerBotBack, endFrac)
        val p4 = lerpOffset(innerBotFront, innerBotBack, startFrac)
        moveTo(p1.x, p1.y)
        lineTo(p2.x, p2.y)
        lineTo(p3.x, p3.y)
        lineTo(p4.x, p4.y)
        close()
    }
    drawPath(path = innerPath, color = Color(0x2AEBE2CF))

    // Two-piece Norelco lid/base horizontal seam along the side wall
    val seamF = lerpOffset(frontTop, frontBot, 0.42f)
    val seamB = lerpOffset(backTop, backBot, 0.42f)
    drawLine(
        color = Color(0x66000000),
        start = seamF,
        end = seamB,
        strokeWidth = 1.0f,
    )
    drawLine(
        color = Color(0x38FFFFFF),
        start = Offset(seamF.x, seamF.y + 0.9f),
        end = Offset(seamB.x, seamB.y + 0.9f),
        strokeWidth = 0.6f,
    )

    // Molded clear plastic hinge knuckles near the rear/side corner
    val hingePositions = listOf(0.76f, 0.88f)
    for (t in hingePositions) {
        val ht = lerpOffset(frontTop, backTop, t)
        val hb = lerpOffset(frontBot, backBot, t)
        val hMidTop = lerpOffset(ht, hb, 0.16f)
        val hMidBot = lerpOffset(ht, hb, 0.78f)
        val knuckleOffset = if (isLeftSide) 1.5f else -1.5f
        drawLine(
            color = Color(0xFF4F5560),
            start = Offset(hMidTop.x + knuckleOffset, hMidTop.y),
            end = Offset(hMidBot.x + knuckleOffset, hMidBot.y),
            strokeWidth = 2.6f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color(0x66FFFFFF),
            start = Offset(hMidTop.x + knuckleOffset * 0.5f, hMidTop.y),
            end = Offset(hMidBot.x + knuckleOffset * 0.5f, hMidBot.y),
            strokeWidth = 0.8f,
        )
    }

    // Side face plastic edge highlights
    drawPath(
        path = sidePath,
        color = Color(0x40A8B4C4),
        style = Stroke(width = 0.9f, join = StrokeJoin.Round),
    )
    drawLine(
        color = Color(0x55FFFFFF),
        start = frontTop,
        end = backTop,
        strokeWidth = 1.0f,
    )
}

private fun DrawScope.drawCaseFrontSpine(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    stripeColor: Color,
) {
    // Clear tinted plastic outer spine shell
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xE03A3F48), Color(0xEC24282E), Color(0xF2191B20)),
            startY = y,
            endY = y + h,
        ),
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(1.8f, 1.8f),
    )

    // Recessed ivory J-card spine paper label inside clear plastic shell
    val padX = 3.5f
    val padY = 2.2f
    val lx = x + padX
    val ly = y + padY
    val lw = w - padX * 2f
    val lh = h - padY * 2f

    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFFF6EFE0), Color(0xFFE7DEC9)),
            startY = ly,
            endY = ly + lh,
        ),
        topLeft = Offset(lx, ly),
        size = Size(lw, lh),
        cornerRadius = CornerRadius(1f, 1f),
    )

    // Colored retro stripe(s) along the ivory spine label
    drawRect(
        color = stripeColor,
        topLeft = Offset(lx, ly + 1.4f),
        size = Size(lw, 2.6f),
    )
    drawRect(
        color = stripeColor.copy(alpha = 0.72f),
        topLeft = Offset(lx, ly + 4.6f),
        size = Size(lw, 1.0f),
    )
    // Subtle ruled index line on ivory label (blank label, no fake text)
    drawLine(
        color = Color(0x336E6555),
        start = Offset(lx + 6f, ly + lh - 2.2f),
        end = Offset(lx + lw - 6f, ly + lh - 2.2f),
        strokeWidth = 0.6f,
    )

    // Glossy clear-plastic specular highlight & rim over spine
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0x38FFFFFF), Color(0x00FFFFFF)),
            startY = y,
            endY = y + h * 0.45f,
        ),
        topLeft = Offset(x + 1f, y + 0.5f),
        size = Size(w - 2f, h * 0.45f),
    )
    drawLine(
        color = Color(0x70FFFFFF),
        start = Offset(x + 1.5f, y + 0.6f),
        end = Offset(x + w - 1.5f, y + 0.6f),
        strokeWidth = 0.9f,
    )
    drawRoundRect(
        color = Color(0x489AA6B6),
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(1.8f, 1.8f),
        style = Stroke(width = 0.8f),
    )
}

private fun DrawScope.drawCaseTopFace(
    fl: Offset,
    fr: Offset,
    br: Offset,
    bl: Offset,
    isLeftSide: Boolean,
    stripeColor: Color,
    topArt: ImageBitmap?,
    crossfadeToArt: ImageBitmap?,
    crossfadeAlpha: Float,
) {
    val topPath = Path().apply {
        moveTo(fl.x, fl.y)
        lineTo(fr.x, fr.y)
        lineTo(br.x, br.y)
        lineTo(bl.x, bl.y)
        close()
    }

    // Smoky clear tinted plastic base & inner tray rim
    drawPath(
        path = topPath,
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xCC22252B), Color(0xD82F333B)),
            startY = bl.y,
            endY = fl.y,
        ),
    )

    // Integrated paper J-card insert inside the clear plastic case
    val insFl = quadPoint(fl, fr, br, bl, 0.035f, 0.05f)
    val insFr = quadPoint(fl, fr, br, bl, 0.965f, 0.05f)
    val insBr = quadPoint(fl, fr, br, bl, 0.965f, 0.94f)
    val insBl = quadPoint(fl, fr, br, bl, 0.035f, 0.94f)
    val insertPath = Path().apply {
        moveTo(insFl.x, insFl.y)
        lineTo(insFr.x, insFr.y)
        lineTo(insBr.x, insBr.y)
        lineTo(insBl.x, insBl.y)
        close()
    }

    // Ivory paper insert backing
    drawPath(
        path = insertPath,
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFFE8DEC9), Color(0xFFF6EFE0)),
            startY = insBl.y,
            endY = insFl.y,
        ),
    )

    // J-card front fold crease & colored accent stripe on the paper insert
    val foldL = quadPoint(insFl, insFr, insBr, insBl, 0f, 0.14f)
    val foldR = quadPoint(insFl, insFr, insBr, insBl, 1f, 0.14f)
    val stripeTopL = quadPoint(insFl, insFr, insBr, insBl, 0f, 0.12f)
    val stripeTopR = quadPoint(insFl, insFr, insBr, insBl, 1f, 0.12f)
    val stripePath = Path().apply {
        moveTo(insFl.x, insFl.y)
        lineTo(insFr.x, insFr.y)
        lineTo(stripeTopR.x, stripeTopR.y)
        lineTo(stripeTopL.x, stripeTopL.y)
        close()
    }
    drawPath(path = stripePath, color = stripeColor)
    drawLine(
        color = Color(0x38000000),
        start = foldL,
        end = foldR,
        strokeWidth = 0.7f,
    )

    // Album artwork integrated into the paper insert (left stack) or blank ruled insert (right stack)
    val artFl = quadPoint(insFl, insFr, insBr, insBl, 0.04f, 0.18f)
    val artFr = quadPoint(insFl, insFr, insBr, insBl, 0.60f, 0.18f)
    val artBr = quadPoint(insFl, insFr, insBr, insBl, 0.60f, 0.95f)
    val artBl = quadPoint(insFl, insFr, insBr, insBl, 0.04f, 0.95f)
    val artQuad = Path().apply {
        moveTo(artFl.x, artFl.y)
        lineTo(artFr.x, artFr.y)
        lineTo(artBr.x, artBr.y)
        lineTo(artBl.x, artBl.y)
        close()
    }

    val hasArtToDraw = (topArt != null) || (crossfadeToArt != null && crossfadeAlpha > 0f)
    if (hasArtToDraw) {
        val minX = minOf(artFl.x, artBl.x)
        val maxX = maxOf(artFr.x, artBr.x)
        val minY = minOf(artBl.y, artBr.y)
        val maxY = maxOf(artFl.y, artFr.y)
        val dstOffset = IntOffset(minX.roundToInt(), minY.roundToInt())
        val dstSize = IntSize((maxX - minX).roundToInt().coerceAtLeast(1), (maxY - minY).roundToInt().coerceAtLeast(1))

        clipPath(artQuad) {
            // Subtle warm paper under-layer in case crossfading from blank to art
            drawPath(path = artQuad, color = Color(0xFFEDE4D0))
            if (topArt != null && crossfadeAlpha < 0.999f) {
                drawImage(
                    image = topArt,
                    dstOffset = dstOffset,
                    dstSize = dstSize,
                    alpha = (1f - crossfadeAlpha).coerceIn(0f, 1f),
                )
            }
            if (crossfadeToArt != null && crossfadeAlpha > 0.001f) {
                drawImage(
                    image = crossfadeToArt,
                    dstOffset = dstOffset,
                    dstSize = dstSize,
                    alpha = crossfadeAlpha.coerceIn(0f, 1f),
                )
            }
        }
        drawPath(path = artQuad, color = Color(0x28000000), style = Stroke(width = 0.6f))
    } else {
        // Blank ivory J-card ruled lines (no fake queue / no fake track titles)
        for (lineIdx in 1..4) {
            val v = 0.28f + lineIdx * 0.16f
            val pL = quadPoint(insFl, insFr, insBr, insBl, 0.08f, v)
            val pR = quadPoint(insFl, insFr, insBr, insBl, 0.92f, v)
            drawLine(
                color = Color(0x36736958),
                start = pL,
                end = pR,
                strokeWidth = 0.7f,
            )
        }
    }

    // Clear tinted plastic lid overlay ON TOP of paper insert & album artwork
    clipPath(topPath) {
        // Subtle smoky plastic tint
        drawPath(path = topPath, color = Color(0x1E1B1F26))

        // Diagonal glossy plastic reflection across lid
        val sheen = Path().apply {
            val s1 = quadPoint(fl, fr, br, bl, 0.08f, 0f)
            val s2 = quadPoint(fl, fr, br, bl, 0.42f, 0f)
            val s3 = quadPoint(fl, fr, br, bl, 0.22f, 1f)
            val s4 = quadPoint(fl, fr, br, bl, -0.05f, 1f)
            moveTo(s1.x, s1.y)
            lineTo(s2.x, s2.y)
            lineTo(s3.x, s3.y)
            lineTo(s4.x, s4.y)
            close()
        }
        drawPath(
            path = sheen,
            brush = Brush.linearGradient(
                colors = listOf(Color(0x34FFFFFF), Color(0x06FFFFFF)),
                start = bl,
                end = fr,
            ),
        )

        // Molded clear plastic side rails & rear hinge notches on top lid
        val railL1 = quadPoint(fl, fr, br, bl, 0.015f, 0.02f)
        val railL2 = quadPoint(fl, fr, br, bl, 0.015f, 0.98f)
        val railR1 = quadPoint(fl, fr, br, bl, 0.985f, 0.02f)
        val railR2 = quadPoint(fl, fr, br, bl, 0.985f, 0.98f)
        drawLine(color = Color(0x44FFFFFF), start = railL1, end = railL2, strokeWidth = 0.8f)
        drawLine(color = Color(0x44FFFFFF), start = railR1, end = railR2, strokeWidth = 0.8f)

        // Rear hinge notches
        for (u in listOf(0.16f, 0.84f)) {
            val h1 = quadPoint(fl, fr, br, bl, u - 0.03f, 0.96f)
            val h2 = quadPoint(fl, fr, br, bl, u + 0.03f, 0.96f)
            drawLine(color = Color(0x66FFFFFF), start = h1, end = h2, strokeWidth = 1.6f, cap = StrokeCap.Round)
        }
    }

    // Crisp clear plastic perimeter bevel highlight
    drawPath(
        path = topPath,
        color = Color(0x52B6C2D2),
        style = Stroke(width = 0.9f, join = StrokeJoin.Round),
    )
    drawLine(
        color = Color(0x78FFFFFF),
        start = fl,
        end = fr,
        strokeWidth = 1.1f,
    )
}

private fun lerpOffset(a: Offset, b: Offset, t: Float): Offset =
    Offset(lerp(a.x, b.x, t), lerp(a.y, b.y, t))

private fun quadPoint(
    fl: Offset,
    fr: Offset,
    br: Offset,
    bl: Offset,
    u: Float,
    v: Float,
): Offset = lerpOffset(lerpOffset(fl, fr, u), lerpOffset(bl, br, u), v)

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun easeOutCubic(t: Float): Float {
    val inv = 1f - t.coerceIn(0f, 1f)
    return 1f - inv * inv * inv
}

private fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
}
