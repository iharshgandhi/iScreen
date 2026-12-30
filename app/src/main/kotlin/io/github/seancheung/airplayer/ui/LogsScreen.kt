package io.github.seancheung.airplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.seancheung.airplayer.R
import io.github.seancheung.airplayer.viewmodel.LogNotice
import io.github.seancheung.airplayer.viewmodel.MainViewModel
import kotlinx.coroutines.delay

@Composable
fun LogsScreen(viewModel: MainViewModel, onBack: () -> Unit = {}) {
    val logs by viewModel.logs.collectAsState()
    val showExportConfirm by viewModel.showExportConfirmation.collectAsState()
    val notice by viewModel.logNotice.collectAsState()
    LaunchedEffect(viewModel) { viewModel.refreshLogs() }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(5000)
            viewModel.dismissLogNotice()
        }
    }
    val listState = rememberLazyListState()
    var hasScrolledToBottom by remember { mutableStateOf(false) }

    val isAtBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total == 0) {
                true
            } else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 3
            }
        }
    }

    // Jump directly without animation on initial open or when following the tail,
    // and avoid pulling focus/scroll position back if the user scrolled up.
    LaunchedEffect(logs.lastOrNull()) {
        if (logs.isEmpty()) {
            hasScrolledToBottom = false
        } else if (!hasScrolledToBottom) {
            listState.scrollToItem(logs.lastIndex)
            hasScrolledToBottom = true
        } else if (isAtBottom && !listState.isScrollInProgress) {
            listState.scrollToItem(logs.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvBackground)
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TvIconButton(
                onClick = onBack,
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.btn_ok)
            )
            Text(
                text = stringResource(R.string.tab_logs),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = TvIdleFg,
                modifier = Modifier.weight(1f)
            )
            TvButton(onClick = { viewModel.exportLogs() }) {
                Text(stringResource(R.string.btn_export), fontWeight = FontWeight.Medium)
            }
            TvButton(onClick = { viewModel.clearLogs() }) {
                Text(stringResource(R.string.btn_clear), fontWeight = FontWeight.Medium)
            }
        }

        Text(
            text = stringResource(R.string.logs_privacy_notice),
            color = Color(0xFF9EABB8),
            style = MaterialTheme.typography.bodySmall
        )

        notice?.let { activeNotice ->
            val noticeRes = when (activeNotice) {
                LogNotice.EXPORT_STARTED -> R.string.logs_export_started
                LogNotice.NO_SHARE_APP -> R.string.logs_export_no_app
                LogNotice.EXPORT_EMPTY -> R.string.logs_export_empty
                LogNotice.EXPORT_FAILED -> R.string.logs_export_failed
                LogNotice.CLEARED -> R.string.logs_cleared
            }
            val noticeBorder = when (activeNotice) {
                LogNotice.NO_SHARE_APP, LogNotice.EXPORT_FAILED -> Color(0xFFFF7A7A)
                else -> TvFocusBg.copy(alpha = 0.55f)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF151C23))
                    .border(1.dp, noticeBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = stringResource(noticeRes),
                    color = TvIdleFg,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF10161D))
                .border(1.dp, Color(0xFF212B35), RoundedCornerShape(12.dp))
        ) {
            if (logs.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.logs_empty),
                        color = Color(0xFF9EABB8),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    items(logs) { line ->
                        Text(
                            text = line,
                            color = Color(0xFFE6EDF3),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }

    if (showExportConfirm) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissExportConfirmation() },
            containerColor = Color(0xFF12151A),
            titleContentColor = Color.White,
            textContentColor = Color(0xB8FFFFFF),
            shape = RoundedCornerShape(16.dp),
            title = {
                Text(
                    text = stringResource(R.string.logs_export_confirm_title),
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.logs_export_confirm_message),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TvButton(onClick = { viewModel.confirmExportLogs() }) {
                    Text(stringResource(R.string.logs_export_confirm_btn), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissExportConfirmation() }) {
                    Text(stringResource(R.string.btn_cancel), color = Color(0xB8FFFFFF))
                }
            }
        )
    }
}
