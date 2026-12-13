package io.github.seancheung.airplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// Minimal 10-foot Fire TV palette: dark matte #0B1015, crisp white text,
// and strong mint #8CF5CA focus fill with dark ink for instant remote visibility.
val TvBackground = Color(0xFF0B1015)
val TvFocusBg = Color(0xFF8CF5CA)
val TvFocusFg = Color(0xFF08110E)
val TvIdleFg = Color(0xFFFFFFFF)
private val TvIdleContainer = Color(0xFF151C23)
private val TvIdleBorder = Color(0xFF28333E)

/** Instant flat focus highlight for icon-only / container elements. Combine with clickable. */
@Composable
fun Modifier.tvFocusHighlight(
    shape: Shape = RoundedCornerShape(10.dp),
    @Suppress("UNUSED_PARAMETER") scaleUp: Boolean = false
): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .onFocusChanged { focused = it.isFocused }
        .clip(shape)
        .background(if (focused) TvFocusBg else Color.Transparent)
}

/** Full-width, D-pad-focusable settings row. Focused = mint fill + dark ink. */
@Composable
fun TvClickableRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 3.dp)
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) TvFocusBg else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides if (focused) TvFocusFg else TvIdleFg) {
            content()
        }
    }
}

/** Circular, D-pad-focusable icon button (top-bar actions) with 48dp target. */
@Composable
fun TvIconButton(
    onClick: () -> Unit,
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = TvIdleFg
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) TvFocusBg else TvIdleContainer)
            .border(
                width = 1.dp,
                color = if (focused) TvFocusBg else TvIdleBorder,
                shape = CircleShape
            )
            .clickable { onClick() }
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = if (focused) TvFocusFg else tint
        )
    }
}

/** Flat matte pill button with crisp mint remote focus and 48dp minimum height. */
@Composable
fun TvButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) TvFocusBg else TvIdleContainer)
            .border(
                width = 1.dp,
                color = if (focused) TvFocusBg else TvIdleBorder,
                shape = shape
            )
            .clickable { onClick() }
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CompositionLocalProvider(LocalContentColor provides if (focused) TvFocusFg else TvIdleFg) {
            content()
        }
    }
}

/** Selectable chip (multi-choice settings). Focused = mint fill; selected = mint border. */
@Composable
fun TvChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 44.dp)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) TvFocusBg else TvIdleContainer)
            .border(
                width = if (selected && !focused) 2.dp else 1.dp,
                color = when {
                    focused -> TvFocusBg
                    selected -> TvFocusBg
                    else -> TvIdleBorder
                },
                shape = shape
            )
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (focused) TvFocusFg else TvIdleFg,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}
