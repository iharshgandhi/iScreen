package io.github.seancheung.airplayer.ui

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.seancheung.airplayer.R
import io.github.seancheung.airplayer.audio.TrackInfo
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val STAGE_WIDTH_DP = 840f
private const val STAGE_HEIGHT_DP = 255f

/**
 * Scales an 840x255dp transparent stage proportionally to fit the parent's bounds.
 */
@Composable
private fun ScaledStage(
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val scale = when {
            constraints.hasBoundedWidth && constraints.hasBoundedHeight ->
                minOf(maxWidth.value / STAGE_WIDTH_DP, maxHeight.value / STAGE_HEIGHT_DP)
            constraints.hasBoundedWidth -> maxWidth.value / STAGE_WIDTH_DP
            constraints.hasBoundedHeight -> maxHeight.value / STAGE_HEIGHT_DP
            else -> 1f
        }.coerceAtLeast(0.01f)

        Box(
            modifier = Modifier
                .requiredSize(STAGE_WIDTH_DP.dp, STAGE_HEIGHT_DP.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        ) {
            content()
        }
    }
}

/**
 * Renders track cover art with aspect ratio preserved, falling back to [R.drawable.sundae].
 */
@Composable
private fun AlbumArtwork(
    bitmap: Bitmap?,
    modifier: Modifier = Modifier,
) {
    val imageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }
    if (imageBitmap != null) {
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
    } else {
        RoomImage(R.drawable.sundae, modifier, sample = 4, scale = ContentScale.Fit)
    }
}

/**
 * Brushed titanium vertical CD player with wide smoked glass window, glowing ice-blue LED,
 * spinning iridescent silver CD (paused in place when [playing] is false), and a standing
 * jewel case of the current artwork beside it on a dark city shelf.
 */
@Composable
internal fun DiscDeck(
    track: TrackInfo,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    // Advance disc angle smoothly while playing; freeze at current angle when paused.
    var discAngle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L && now - lastNanos < 32_000_000L) return@withFrameNanos
                if (lastNanos != 0L) {
                    val dt = (now - lastNanos) / 1_000_000_000f
                    discAngle = (discAngle + dt * 42f) % 360f
                }
                lastNanos = now
            }
        }
    }

    val ledIntensity = if (playing) .89f + .11f * sin(discAngle * .039f) else .28f

    ScaledStage(modifier = modifier) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Centered brushed titanium vertical CD player + shelf shadows
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dp = density
                val shelfY = 236f * dp

                // Contact shadows on the dark city shelf
                drawShelfShadow(
                    centerX = 420f * dp,
                    shelfY = shelfY,
                    width = 276f * dp,
                    height = 24f * dp,
                )
                drawShelfShadow(
                    centerX = 642f * dp,
                    shelfY = shelfY + 1f * dp,
                    width = 166f * dp,
                    height = 20f * dp,
                )

                // Cool ice-blue ambient bounce on shelf under the player
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF4BE3FF).copy(alpha = 0.14f * ledIntensity),
                            Color.Transparent,
                        ),
                        center = Offset(420f * dp, shelfY + 2f * dp),
                        radius = 120f * dp,
                    ),
                    topLeft = Offset(300f * dp, shelfY - 10f * dp),
                    size = Size(240f * dp, 24f * dp),
                )

                // Player dimensions (centered at x = 420dp)
                val playerW = 246f * dp
                val playerH = 212f * dp
                val playerLeft = 420f * dp - playerW / 2f
                val playerTop = 18f * dp

                // Pedestal stand base
                val baseW = 164f * dp
                val baseH = 14f * dp
                val baseLeft = 420f * dp - baseW / 2f
                val baseTop = playerTop + playerH - 2f * dp
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF565E69),
                            Color(0xFF2D333B),
                            Color(0xFF171B20),
                        ),
                        startY = baseTop,
                        endY = baseTop + baseH,
                    ),
                    topLeft = Offset(baseLeft, baseTop),
                    size = Size(baseW, baseH),
                    cornerRadius = CornerRadius(4f * dp, 4f * dp),
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.22f),
                    start = Offset(baseLeft + 6f * dp, baseTop + 1f * dp),
                    end = Offset(baseLeft + baseW - 6f * dp, baseTop + 1f * dp),
                    strokeWidth = 1f * dp,
                )

                // Brushed titanium chassis
                val chassisRect = Rect(playerLeft, playerTop, playerLeft + playerW, playerTop + playerH)
                val chassisCorner = 14f * dp
                val chassisPath = Path().apply {
                    addRoundRect(RoundRect(chassisRect, CornerRadius(chassisCorner, chassisCorner)))
                }

                // Outer titanium gradient
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFFD5DCE4),
                            Color(0xFFA7B1BD),
                            Color(0xFF7D8794),
                            Color(0xFF58616D),
                            Color(0xFF3E4550),
                        ),
                        start = Offset(playerLeft, playerTop),
                        end = Offset(playerLeft + playerW, playerTop + playerH),
                    ),
                    topLeft = Offset(playerLeft, playerTop),
                    size = Size(playerW, playerH),
                    cornerRadius = CornerRadius(chassisCorner, chassisCorner),
                )

                // Horizontal brushed titanium grain
                clipPath(chassisPath) {
                    val step = 2.2f * dp
                    var y = playerTop
                    var i = 0
                    while (y < playerTop + playerH) {
                        val alpha = if (i % 3 == 0) 0.045f else 0.022f
                        val c = if (i % 2 == 0) Color.White else Color.Black
                        drawLine(
                            color = c.copy(alpha = alpha),
                            start = Offset(playerLeft, y),
                            end = Offset(playerLeft + playerW, y),
                            strokeWidth = 0.9f * dp,
                        )
                        y += step
                        i++
                    }
                }

                // 2008 beveled inner rim highlight & shadow
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.55f),
                            Color.White.copy(alpha = 0.12f),
                            Color.Black.copy(alpha = 0.45f),
                        ),
                        start = Offset(playerLeft, playerTop),
                        end = Offset(playerLeft + playerW, playerTop + playerH),
                    ),
                    topLeft = Offset(playerLeft + 1f * dp, playerTop + 1f * dp),
                    size = Size(playerW - 2f * dp, playerH - 2f * dp),
                    cornerRadius = CornerRadius(chassisCorner - 1f * dp, chassisCorner - 1f * dp),
                    style = Stroke(width = 1.6f * dp),
                )

                // Wide smoked glass window bay
                val winMarginX = 16f * dp
                val winLeft = playerLeft + winMarginX
                val winTop = playerTop + 16f * dp
                val winW = playerW - winMarginX * 2f
                val winH = 154f * dp
                val winCorner = 10f * dp

                // Recessed bay outer bevel
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF1A1E24),
                            Color(0xFF404854),
                            Color(0xFF9AA4B0),
                        ),
                        start = Offset(winLeft, winTop),
                        end = Offset(winLeft + winW, winTop + winH),
                    ),
                    topLeft = Offset(winLeft - 2f * dp, winTop - 2f * dp),
                    size = Size(winW + 4f * dp, winH + 4f * dp),
                    cornerRadius = CornerRadius(winCorner + 2f * dp, winCorner + 2f * dp),
                )

                // Dark interior chamber
                val winRect = Rect(winLeft, winTop, winLeft + winW, winTop + winH)
                val winPath = Path().apply {
                    addRoundRect(RoundRect(winRect, CornerRadius(winCorner, winCorner)))
                }
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF1B232E),
                            Color(0xFF0D1118),
                            Color(0xFF07090D),
                        ),
                        center = Offset(winLeft + winW / 2f, winTop + winH / 2f),
                        radius = winW * 0.72f,
                    ),
                    topLeft = Offset(winLeft, winTop),
                    size = Size(winW, winH),
                    cornerRadius = CornerRadius(winCorner, winCorner),
                )

                // Spinning iridescent silver CD inside the smoked glass window
                clipPath(winPath) {
                    val cdCenter = Offset(winLeft + winW / 2f, winTop + winH / 2f + 2f * dp)
                    val cdRadius = 66f * dp
                    drawIridescentCd(
                        center = cdCenter,
                        radius = cdRadius,
                        angleDeg = discAngle,
                        dp = dp,
                    )

                    // Smoked glass tint overlay
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF0F1620).copy(alpha = 0.28f),
                                Color(0xFF0A0F16).copy(alpha = 0.42f),
                            ),
                            startY = winTop,
                            endY = winTop + winH,
                        ),
                        topLeft = Offset(winLeft, winTop),
                        size = Size(winW, winH),
                    )

                    // Stationary 2008 smoked glass diagonal reflection sheen
                    val sheenPath = Path().apply {
                        moveTo(winLeft, winTop)
                        lineTo(winLeft + winW * 0.72f, winTop)
                        lineTo(winLeft + winW * 0.22f, winTop + winH)
                        lineTo(winLeft, winTop + winH)
                        close()
                    }
                    drawPath(
                        path = sheenPath,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.20f),
                                Color.White.copy(alpha = 0.05f),
                                Color.Transparent,
                            ),
                            start = Offset(winLeft, winTop),
                            end = Offset(winLeft + winW * 0.6f, winTop + winH * 0.75f),
                        ),
                    )

                    // Inner glass top-left specular edge
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.16f),
                        topLeft = Offset(winLeft + 0.5f * dp, winTop + 0.5f * dp),
                        size = Size(winW - 1f * dp, winH - 1f * dp),
                        cornerRadius = CornerRadius(winCorner, winCorner),
                        style = Stroke(width = 1f * dp),
                    )
                }

                // Glowing ice-blue LED indicator slit on lower titanium fascia
                val ledCenter = Offset(420f * dp, winTop + winH + 21f * dp)
                val ledW = 46f * dp
                val ledH = 4.5f * dp

                // Outer ice-blue bloom
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF66EEFF).copy(alpha = 0.55f * ledIntensity),
                            Color(0xFF28B8FF).copy(alpha = 0.20f * ledIntensity),
                            Color.Transparent,
                        ),
                        center = ledCenter,
                        radius = 38f * dp,
                    ),
                    topLeft = Offset(ledCenter.x - 38f * dp, ledCenter.y - 16f * dp),
                    size = Size(76f * dp, 32f * dp),
                )

                // Recessed LED bezel
                drawRoundRect(
                    color = Color(0xFF1A2028),
                    topLeft = Offset(ledCenter.x - ledW / 2f - 1.5f * dp, ledCenter.y - ledH / 2f - 1.5f * dp),
                    size = Size(ledW + 3f * dp, ledH + 3f * dp),
                    cornerRadius = CornerRadius(4f * dp, 4f * dp),
                )

                // Bright ice-blue LED core
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xFF33C8FF).copy(alpha = 0.45f + 0.55f * ledIntensity),
                            Color(0xFFD6FAFF).copy(alpha = 0.55f + 0.45f * ledIntensity),
                            Color(0xFF33C8FF).copy(alpha = 0.45f + 0.55f * ledIntensity),
                        ),
                        startX = ledCenter.x - ledW / 2f,
                        endX = ledCenter.x + ledW / 2f,
                    ),
                    topLeft = Offset(ledCenter.x - ledW / 2f, ledCenter.y - ledH / 2f),
                    size = Size(ledW, ledH),
                    cornerRadius = CornerRadius(3f * dp, 3f * dp),
                )

                // Subtle milled hairline seam across lower fascia
                drawLine(
                    color = Color.Black.copy(alpha = 0.25f),
                    start = Offset(playerLeft + 18f * dp, winTop + winH + 10f * dp),
                    end = Offset(playerLeft + playerW - 18f * dp, winTop + winH + 10f * dp),
                    strokeWidth = 0.8f * dp,
                )
            }

            track.previousArt?.let { previous ->
                StandingJewelCase(
                    bitmap = previous,
                    modifier = Modifier.offset(x = 136.dp, y = 102.dp)
                        .size(width = 130.dp, height = 126.dp),
                )
            }
            // Standing CD jewel case beside the player on the right
            StandingJewelCase(
                bitmap = track.coverArt,
                modifier = Modifier
                    .offset(x = 566.dp, y = 80.dp)
                    .size(width = 152.dp, height = 148.dp),
            )
        }
    }
}

private fun DrawScope.drawShelfShadow(
    centerX: Float,
    shelfY: Float,
    width: Float,
    height: Float,
) {
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.Black.copy(alpha = 0.65f),
                Color.Black.copy(alpha = 0.30f),
                Color.Transparent,
            ),
            center = Offset(centerX, shelfY),
            radius = width * 0.55f,
        ),
        topLeft = Offset(centerX - width / 2f, shelfY - height / 2f),
        size = Size(width, height),
    )
}

private fun DrawScope.drawIridescentCd(
    center: Offset,
    radius: Float,
    angleDeg: Float,
    dp: Float,
) {
    rotate(degrees = angleDeg, pivot = center) {
        // Silver metallic disc base
        drawCircle(
            brush = Brush.sweepGradient(
                colors = listOf(
                    Color(0xFFE5EAF0),
                    Color(0xFF9EA7B3),
                    Color(0xFFD9E0E8),
                    Color(0xFF7D8794),
                    Color(0xFFE8EDF3),
                    Color(0xFFA7B1BD),
                    Color(0xFFE5EAF0),
                ),
                center = center,
            ),
            radius = radius,
            center = center,
        )

        // Iridescent prismatic diffraction bands
        drawCircle(
            brush = Brush.sweepGradient(
                colors = listOf(
                    Color(0xFF56E4FF).copy(alpha = 0.28f),
                    Color(0xFFB97CFF).copy(alpha = 0.24f),
                    Color(0xFFFF79B8).copy(alpha = 0.22f),
                    Color(0xFFFFE082).copy(alpha = 0.24f),
                    Color(0xFF69F0AE).copy(alpha = 0.22f),
                    Color(0xFF56E4FF).copy(alpha = 0.28f),
                    Color(0xFFB97CFF).copy(alpha = 0.24f),
                    Color(0xFFFF79B8).copy(alpha = 0.22f),
                    Color(0xFF56E4FF).copy(alpha = 0.28f),
                ),
                center = center,
            ),
            radius = radius * 0.96f,
            center = center,
        )

        // Fine concentric data-track grooves
        val trackRadii = floatArrayOf(0.42f, 0.54f, 0.66f, 0.78f, 0.89f)
        for (factor in trackRadii) {
            drawCircle(
                color = Color.White.copy(alpha = 0.14f),
                radius = radius * factor,
                center = center,
                style = Stroke(width = 0.7f * dp),
            )
        }

        // Specular radial light wedge so rotation is clearly legible
        drawCircle(
            brush = Brush.sweepGradient(
                0.00f to Color.White.copy(alpha = 0.30f),
                0.10f to Color.Transparent,
                0.48f to Color.Transparent,
                0.55f to Color.White.copy(alpha = 0.22f),
                0.68f to Color.Transparent,
                1.00f to Color.White.copy(alpha = 0.30f),
                center = center,
            ),
            radius = radius,
            center = center,
        )
    }

    // Outer polycarbonate rim
    drawCircle(
        color = Color.White.copy(alpha = 0.45f),
        radius = radius - 0.7f * dp,
        center = center,
        style = Stroke(width = 1.4f * dp),
    )

    // Translucent inner clamping ring
    drawCircle(
        color = Color(0xFF202630).copy(alpha = 0.55f),
        radius = radius * 0.31f,
        center = center,
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.35f),
        radius = radius * 0.31f,
        center = center,
        style = Stroke(width = 1f * dp),
    )

    // Metallic spindle clamp hub
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFCFD6DF),
                Color(0xFF6B7480),
                Color(0xFF2B313A),
            ),
            center = Offset(center.x - 2f * dp, center.y - 2f * dp),
            radius = radius * 0.18f,
        ),
        radius = radius * 0.17f,
        center = center,
    )
    drawCircle(
        color = Color(0xFF0A0D12),
        radius = radius * 0.065f,
        center = center,
    )
}

@Composable
private fun StandingJewelCase(
    bitmap: Bitmap?,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        // Dark backing behind artwork inside jewel case
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 13.dp, top = 4.dp, end = 4.dp, bottom = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(0xFF11151B)),
            contentAlignment = Alignment.Center,
        ) {
            AlbumArtwork(
                bitmap = bitmap,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Clear acrylic jewel case spine, hinge notches, and front cover sheen
        Canvas(modifier = Modifier.fillMaxSize()) {
            val dp = density
            val w = size.width
            val h = size.height
            val spineW = 12f * dp

            // Left ribbed plastic spine
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFF7B8592).copy(alpha = 0.80f),
                        Color(0xFF252B33).copy(alpha = 0.90f),
                        Color(0xFF49525E).copy(alpha = 0.78f),
                    ),
                    startX = 0f,
                    endX = spineW,
                ),
                topLeft = Offset(0f, 1f * dp),
                size = Size(spineW, h - 2f * dp),
                cornerRadius = CornerRadius(2f * dp, 2f * dp),
            )

            // Molded spine ridges
            var ry = 6f * dp
            while (ry < h - 6f * dp) {
                drawLine(
                    color = Color.White.copy(alpha = 0.20f),
                    start = Offset(2f * dp, ry),
                    end = Offset(spineW - 2f * dp, ry),
                    strokeWidth = 0.8f * dp,
                )
                ry += 4.5f * dp
            }

            // Diagonal acrylic cover reflection
            val coverSheen = Path().apply {
                moveTo(spineW, 2f * dp)
                lineTo(w * 0.78f, 2f * dp)
                lineTo(w * 0.28f, h - 2f * dp)
                lineTo(spineW, h - 2f * dp)
                close()
            }
            drawPath(
                path = coverSheen,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.24f),
                        Color.White.copy(alpha = 0.06f),
                        Color.Transparent,
                    ),
                    start = Offset(spineW, 0f),
                    end = Offset(w * 0.65f, h * 0.7f),
                ),
            )

            // Outer clear acrylic rim highlight
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.55f),
                        Color.White.copy(alpha = 0.16f),
                        Color.White.copy(alpha = 0.35f),
                    ),
                    start = Offset.Zero,
                    end = Offset(w, h),
                ),
                topLeft = Offset(0.75f * dp, 0.75f * dp),
                size = Size(w - 1.5f * dp, h - 1.5f * dp),
                cornerRadius = CornerRadius(3f * dp, 3f * dp),
                style = Stroke(width = 1.4f * dp),
            )
        }
    }
}

/**
 * Centered thick beveled wooden tabletop frame with linen mat, current album art behind
 * glass highlight (gentle crossfade on track change), slightly angled overlapping previous
 * instant print on left, and petite brass clock on right in warm golden hour light.
 */
@Composable
internal fun FrameDeck(
    track: TrackInfo,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    // Live local time for the petite brass clock
    var clockMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    ScaledStage(modifier = modifier) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Warm golden-hour tabletop shadows & subtle warm ambient bounce
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dp = density
                val tableY = 235f * dp

                // Warm golden-hour cast shadow under frame, print, and clock
                drawWarmTableShadow(
                    centerX = 432f * dp,
                    tableY = tableY,
                    width = 278f * dp,
                    height = 24f * dp,
                )
                drawWarmTableShadow(
                    centerX = 258f * dp,
                    tableY = tableY - 2f * dp,
                    width = 128f * dp,
                    height = 18f * dp,
                )
                drawWarmTableShadow(
                    centerX = 638f * dp,
                    tableY = tableY,
                    width = 96f * dp,
                    height = 18f * dp,
                )
            }

            // Centered thick beveled wooden tabletop frame with linen mat & crossfading art
            WoodenTabletopFrame(
                bitmap = track.coverArt,
                modifier = Modifier
                    .offset(x = 298.dp, y = 20.dp)
                    .size(width = 244.dp, height = 212.dp),
            )

            // Slightly angled overlapping previous instant print on left
            PreviousInstantPrint(
                bitmap = track.previousArt,
                modifier = Modifier
                    .offset(x = 196.dp, y = 84.dp)
                    .size(width = 114.dp, height = 138.dp)
                    .graphicsLayer {
                        rotationZ = -8.5f
                        shadowElevation = 10.dp.toPx()
                    },
            )

            // Elegant petite brass clock on right
            PetiteBrassClock(
                timeMillis = clockMillis,
                playing = playing,
                modifier = Modifier
                    .offset(x = 588.dp, y = 110.dp)
                    .size(width = 100.dp, height = 122.dp),
            )
        }
    }
}

private fun DrawScope.drawWarmTableShadow(
    centerX: Float,
    tableY: Float,
    width: Float,
    height: Float,
) {
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF261306).copy(alpha = 0.62f),
                Color(0xFF3A1F0B).copy(alpha = 0.28f),
                Color.Transparent,
            ),
            center = Offset(centerX, tableY),
            radius = width * 0.56f,
        ),
        topLeft = Offset(centerX - width / 2f, tableY - height / 2f),
        size = Size(width, height),
    )
}

@Composable
private fun WoodenTabletopFrame(
    bitmap: Bitmap?,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        // Wood frame + linen mat
        Canvas(modifier = Modifier.fillMaxSize()) {
            val dp = density
            val w = size.width
            val h = size.height
            val woodThickness = 22f * dp

            // Outer thick beveled walnut/cherry wood frame
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF9C6438),
                        Color(0xFF704220),
                        Color(0xFF4F2B12),
                        Color(0xFF351B0A),
                    ),
                    start = Offset.Zero,
                    end = Offset(w, h),
                ),
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(4f * dp, 4f * dp),
            )

            // Subtle horizontal wood grain striations
            val framePath = Path().apply {
                addRoundRect(RoundRect(Rect(0f, 0f, w, h), CornerRadius(4f * dp, 4f * dp)))
            }
            clipPath(framePath) {
                var gy = 3f * dp
                var idx = 0
                while (gy < h) {
                    drawLine(
                        color = Color(0xFF241105).copy(alpha = if (idx % 3 == 0) 0.14f else 0.06f),
                        start = Offset(0f, gy),
                        end = Offset(w, gy + (if (idx % 2 == 0) 1.5f else -1.5f) * dp),
                        strokeWidth = 1.1f * dp,
                    )
                    gy += 4.2f * dp
                    idx++
                }
            }

            // Warm golden-hour upper-left bevel highlight & lower-right shadow
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFFFDDA1).copy(alpha = 0.52f),
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.50f),
                    ),
                    start = Offset.Zero,
                    end = Offset(w, h),
                ),
                topLeft = Offset(1f * dp, 1f * dp),
                size = Size(w - 2f * dp, h - 2f * dp),
                cornerRadius = CornerRadius(3.5f * dp, 3.5f * dp),
                style = Stroke(width = 2.2f * dp),
            )

            // Mitered corner seams
            val miterColor = Color(0xFF281306).copy(alpha = 0.45f)
            drawLine(miterColor, Offset(0f, 0f), Offset(woodThickness, woodThickness), 1.1f * dp)
            drawLine(miterColor, Offset(w, 0f), Offset(w - woodThickness, woodThickness), 1.1f * dp)
            drawLine(miterColor, Offset(0f, h), Offset(woodThickness, h - woodThickness), 1.1f * dp)
            drawLine(miterColor, Offset(w, h), Offset(w - woodThickness, h - woodThickness), 1.1f * dp)

            // Inner gilded wood fillet
            val matLeft = woodThickness
            val matTop = woodThickness
            val matW = w - woodThickness * 2f
            val matH = h - woodThickness * 2f
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFD8AE62), Color(0xFF8A6228)),
                    start = Offset(matLeft, matTop),
                    end = Offset(matLeft + matW, matTop + matH),
                ),
                topLeft = Offset(matLeft - 2f * dp, matTop - 2f * dp),
                size = Size(matW + 4f * dp, matH + 4f * dp),
                style = Stroke(width = 2.5f * dp),
            )

            // Warm cream linen mat
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFF4ECDB),
                        Color(0xFFE7DBC3),
                        Color(0xFFD9C9AC),
                    ),
                    start = Offset(matLeft, matTop),
                    end = Offset(matLeft + matW, matTop + matH),
                ),
                topLeft = Offset(matLeft, matTop),
                size = Size(matW, matH),
            )

            // Subtle woven linen cross-hatch texture
            val matRect = Rect(matLeft, matTop, matLeft + matW, matTop + matH)
            val matPath = Path().apply { addRect(matRect) }
            clipPath(matPath) {
                val weaveStep = 3f * dp
                var x = matLeft
                while (x < matLeft + matW) {
                    drawLine(
                        color = Color(0xFF8C7756).copy(alpha = 0.055f),
                        start = Offset(x, matTop),
                        end = Offset(x, matTop + matH),
                        strokeWidth = 0.7f * dp,
                    )
                    x += weaveStep
                }
                var y = matTop
                while (y < matTop + matH) {
                    drawLine(
                        color = Color(0xFF8C7756).copy(alpha = 0.055f),
                        start = Offset(matLeft, y),
                        end = Offset(matLeft + matW, y),
                        strokeWidth = 0.7f * dp,
                    )
                    y += weaveStep
                }
            }

            // Beveled inner mat cutout shadow
            val artPad = 18f * dp
            val artLeft = matLeft + artPad
            val artTop = matTop + artPad
            val artW = matW - artPad * 2f
            val artH = matH - artPad * 2f
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF5A4832).copy(alpha = 0.55f),
                        Color(0xFFFFFAF0).copy(alpha = 0.85f),
                    ),
                    start = Offset(artLeft, artTop),
                    end = Offset(artLeft + artW, artTop + artH),
                ),
                topLeft = Offset(artLeft - 1.5f * dp, artTop - 1.5f * dp),
                size = Size(artW + 3f * dp, artH + 3f * dp),
                style = Stroke(width = 2.5f * dp),
            )
        }

        // Current album art with gentle crossfade on track change
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(40.dp)
                .background(Color(0xFF1F160E)),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(
                targetState = bitmap,
                animationSpec = tween(durationMillis = 650),
                label = "frameArtCrossfade",
            ) { currentBitmap ->
                AlbumArtwork(
                    bitmap = currentBitmap,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Warm golden-hour glass highlight across the framed opening
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(22.dp),
        ) {
            val dp = density
            val w = size.width
            val h = size.height
            val glassSheen = Path().apply {
                moveTo(0f, 0f)
                lineTo(w * 0.65f, 0f)
                lineTo(w * 0.18f, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                path = glassSheen,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFFFF2D6).copy(alpha = 0.22f),
                        Color(0xFFFFE3AA).copy(alpha = 0.06f),
                        Color.Transparent,
                    ),
                    start = Offset.Zero,
                    end = Offset(w * 0.6f, h * 0.7f),
                ),
            )
            drawRect(
                color = Color(0xFFFFF3DA).copy(alpha = 0.14f),
                topLeft = Offset(0.5f * dp, 0.5f * dp),
                size = Size(w - 1f * dp, h - 1f * dp),
                style = Stroke(width = 1f * dp),
            )
        }
    }
}

@Composable
private fun PreviousInstantPrint(
    bitmap: Bitmap?,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        // Warm cream instant-film paper border
        Canvas(modifier = Modifier.fillMaxSize()) {
            val dp = density
            val w = size.width
            val h = size.height

            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFFAF4E8),
                        Color(0xFFEBE0CB),
                        Color(0xFFD9CBB1),
                    ),
                    start = Offset.Zero,
                    end = Offset(w, h),
                ),
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(2.5f * dp, 2.5f * dp),
            )
            drawRoundRect(
                color = Color(0xFFFFFBF2).copy(alpha = 0.7f),
                topLeft = Offset(0.5f * dp, 0.5f * dp),
                size = Size(w - 1f * dp, h - 1f * dp),
                cornerRadius = CornerRadius(2.5f * dp, 2.5f * dp),
                style = Stroke(width = 1f * dp),
            )
        }

        // Recessed photo well (wider bottom margin, no fake text)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 28.dp)
                .background(Color(0xFF1B140E)),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(
                targetState = bitmap,
                animationSpec = tween(durationMillis = 550),
                label = "instantPrintCrossfade",
            ) { prevBitmap ->
                AlbumArtwork(
                    bitmap = prevBitmap,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Subtle glossy photo-paper sheen
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val sheen = Path().apply {
                moveTo(0f, 0f)
                lineTo(w * 0.6f, 0f)
                lineTo(w * 0.15f, h * 0.8f)
                lineTo(0f, h * 0.8f)
                close()
            }
            drawPath(
                path = sheen,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.16f),
                        Color.Transparent,
                    ),
                    start = Offset.Zero,
                    end = Offset(w * 0.5f, h * 0.55f),
                ),
            )
        }
    }
}

@Composable
private fun PetiteBrassClock(
    timeMillis: Long,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    val calendar = remember(timeMillis) {
        Calendar.getInstance().apply { timeInMillis = timeMillis }
    }
    val hours = calendar.get(Calendar.HOUR)
    val minutes = calendar.get(Calendar.MINUTE)
    val seconds = calendar.get(Calendar.SECOND)

    Canvas(modifier = modifier) {
        val dp = density
        val w = size.width
        val h = size.height
        val center = Offset(w / 2f, h * 0.50f)
        val outerR = w * 0.44f

        // Stepped brass pedestal foot
        val footW = w * 0.58f
        val footH = 12f * dp
        val footLeft = center.x - footW / 2f
        val footTop = h - footH - 2f * dp
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color(0xFF6B4716),
                    Color(0xFFE7BC68),
                    Color(0xFFFFE59E),
                    Color(0xFFB5802C),
                    Color(0xFF5A390E),
                ),
                startX = footLeft,
                endX = footLeft + footW,
            ),
            topLeft = Offset(footLeft, footTop),
            size = Size(footW, footH),
            cornerRadius = CornerRadius(3f * dp, 3f * dp),
        )

        // Brass neck connecting body to foot
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color(0xFF704A17),
                    Color(0xFFE9BE6B),
                    Color(0xFF7A521B),
                ),
                startX = center.x - 9f * dp,
                endX = center.x + 9f * dp,
            ),
            topLeft = Offset(center.x - 9f * dp, center.y + outerR - 4f * dp),
            size = Size(18f * dp, footTop - (center.y + outerR - 5f * dp)),
        )

        // Top turned brass crown/finial
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFF0B8),
                    Color(0xFFC99439),
                    Color(0xFF664212),
                ),
                center = Offset(center.x - 2f * dp, center.y - outerR - 8f * dp),
                radius = 7f * dp,
            ),
            radius = 5.5f * dp,
            center = Offset(center.x, center.y - outerR - 6f * dp),
        )

        // Outer turned brass bezel
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFFFFE8A6),
                    Color(0xFFD49D3D),
                    Color(0xFF8B5D1B),
                    Color(0xFF54350C),
                ),
                start = Offset(center.x - outerR, center.y - outerR),
                end = Offset(center.x + outerR, center.y + outerR),
            ),
            radius = outerR,
            center = center,
        )

        // Inner recessed brass ring
        val dialR = outerR * 0.80f
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFF5E3C10),
                    Color(0xFFD8A84E),
                ),
                start = Offset(center.x - dialR, center.y - dialR),
                end = Offset(center.x + dialR, center.y + dialR),
            ),
            radius = dialR + 2.5f * dp,
            center = center,
        )

        // Warm ivory enamel dial face
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFF9EC),
                    Color(0xFFF3E7CF),
                    Color(0xFFDCCAAA),
                ),
                center = Offset(center.x - 4f * dp, center.y - 4f * dp),
                radius = dialR,
            ),
            radius = dialR,
            center = center,
        )

        // 12 hour tick marks
        for (i in 0 until 12) {
            val angleRad = (i * 30.0 - 90.0) * PI / 180.0
            val major = i % 3 == 0
            val innerLen = dialR * (if (major) 0.72f else 0.81f)
            val outerLen = dialR * 0.90f
            drawLine(
                color = Color(0xFF3B2814),
                start = Offset(
                    center.x + (cos(angleRad) * innerLen).toFloat(),
                    center.y + (sin(angleRad) * innerLen).toFloat(),
                ),
                end = Offset(
                    center.x + (cos(angleRad) * outerLen).toFloat(),
                    center.y + (sin(angleRad) * outerLen).toFloat(),
                ),
                strokeWidth = (if (major) 1.8f else 1.0f) * dp,
                cap = StrokeCap.Round,
            )
        }

        // Hour hand
        val hourAngle = ((hours % 12) + minutes / 60f) * 30f
        rotate(degrees = hourAngle, pivot = center) {
            drawLine(
                color = Color(0xFF2B1C0E),
                start = center,
                end = Offset(center.x, center.y - dialR * 0.50f),
                strokeWidth = 2.4f * dp,
                cap = StrokeCap.Round,
            )
        }

        // Minute hand
        val minuteAngle = (minutes + seconds / 60f) * 6f
        rotate(degrees = minuteAngle, pivot = center) {
            drawLine(
                color = Color(0xFF2B1C0E),
                start = center,
                end = Offset(center.x, center.y - dialR * 0.72f),
                strokeWidth = 1.7f * dp,
                cap = StrokeCap.Round,
            )
        }

        // Delicate brass second hand
        val secondAngle = seconds * 6f
        rotate(degrees = secondAngle, pivot = center) {
            drawLine(
                color = if (playing) Color(0xFFB54A28) else Color(0xFF7D582A),
                start = Offset(center.x, center.y + dialR * 0.16f),
                end = Offset(center.x, center.y - dialR * 0.78f),
                strokeWidth = 0.9f * dp,
                cap = StrokeCap.Round,
            )
        }

        // Center brass cap
        drawCircle(
            color = Color(0xFFC48E34),
            radius = 2.8f * dp,
            center = center,
        )

        // Domed glass crystal highlight
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.30f),
                    Color.White.copy(alpha = 0.05f),
                    Color.Transparent,
                ),
                center = Offset(center.x - dialR * 0.35f, center.y - dialR * 0.38f),
                radius = dialR * 0.85f,
            ),
            radius = dialR,
            center = center,
        )
    }
}
