package io.github.seancheung.airplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.seancheung.airplayer.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ViewerBg = Color(0xFF0B1015)
private val ViewerPanel = Color(0xFF10161D)
private val ViewerDivider = Color(0x16FFFFFF)
private val ViewerBorder = Color(0x24FFFFFF)
private val ViewerFocusBorder = Color(0xFF8CF5CA)
private val ViewerText = Color(0xFFE6EDF3)
private val ViewerMuted = Color(0xFF9EABB8)

private sealed interface DocumentState {
    data object Loading : DocumentState
    data class Loaded(val chunks: List<String>) : DocumentState
    data object Error : DocumentState
}

/**
 * Full-screen, D-pad-scrollable offline reader for bundled text assets such as
 * the privacy policy, third-party notices, and open-source licenses.
 */
@Composable
fun OfflineTextViewer(
    title: String,
    assetPath: String,
    onClose: () -> Unit,
    subtitle: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val backFocus = remember { FocusRequester() }
    val scrollFocus = remember { FocusRequester() }
    var scrollFocused by remember { mutableStateOf(false) }
    var state by remember(assetPath) { mutableStateOf<DocumentState>(DocumentState.Loading) }
    val scrollStepPx = with(LocalDensity.current) { 260.dp.toPx() }

    BackHandler(onBack = onClose)

    LaunchedEffect(assetPath) {
        state = DocumentState.Loading
        val result = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open(assetPath)
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                    .let(::splitIntoReadableChunks)
            }
        }
        state = result.fold(
            onSuccess = { DocumentState.Loaded(it) },
            onFailure = { DocumentState.Error }
        )
    }

    LaunchedEffect(assetPath) {
        runCatching { scrollFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ViewerBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvIconButton(
                onClick = onClose,
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.cd_back),
                modifier = Modifier
                    .focusRequester(backFocus)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                            runCatching { scrollFocus.requestFocus() }
                            true
                        } else {
                            false
                        }
                    },
                tint = ViewerText
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = ViewerText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = ViewerMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = stringResource(R.string.viewer_scroll_hint),
                style = MaterialTheme.typography.labelMedium,
                color = ViewerMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        HorizontalDivider(thickness = 1.dp, color = ViewerDivider)

        val panelShape = RoundedCornerShape(12.dp)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 18.dp)
                .clip(panelShape)
                .background(ViewerPanel)
                .border(
                    width = if (scrollFocused) 2.dp else 1.dp,
                    color = if (scrollFocused) ViewerFocusBorder else ViewerBorder,
                    shape = panelShape
                )
                .focusRequester(scrollFocus)
                .onFocusChanged { scrollFocused = it.isFocused }
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionDown -> {
                            scope.launch { listState.scrollBy(scrollStepPx) }
                            true
                        }
                        Key.DirectionUp -> {
                            if (listState.canScrollBackward) {
                                scope.launch { listState.scrollBy(-scrollStepPx) }
                                true
                            } else {
                                runCatching { backFocus.requestFocus() }
                                true
                            }
                        }
                        Key.PageDown -> {
                            scope.launch { listState.scrollBy(scrollStepPx * 2f) }
                            true
                        }
                        Key.PageUp -> {
                            scope.launch { listState.scrollBy(-scrollStepPx * 2f) }
                            true
                        }
                        else -> false
                    }
                }
        ) {
            when (val current = state) {
                DocumentState.Loading -> {
                    Text(
                        text = stringResource(R.string.viewer_loading),
                        style = MaterialTheme.typography.bodyLarge,
                        color = ViewerMuted,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                }
                DocumentState.Error -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.viewer_load_error),
                            style = MaterialTheme.typography.bodyLarge,
                            color = ViewerText
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = assetPath,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            color = ViewerMuted
                        )
                    }
                }
                is DocumentState.Loaded -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(current.chunks) { _, chunk ->
                            Text(
                                text = chunk,
                                color = ViewerText,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 22.sp
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun splitIntoReadableChunks(raw: String): List<String> {
    val normalized = raw
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace("\u000C", "\n\n")
        .trim()
    if (normalized.isEmpty()) return emptyList()

    val chunks = mutableListOf<String>()
    val paragraphs = normalized.split(Regex("\n{2,}"))
    for (paragraph in paragraphs) {
        val trimmed = paragraph.trimEnd()
        if (trimmed.isBlank()) continue
        val lines = trimmed.lines()
        if (lines.size <= 24) {
            chunks += trimmed
        } else {
            lines.chunked(24).forEach { block ->
                chunks += block.joinToString("\n")
            }
        }
    }
    return chunks
}
