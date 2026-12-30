package io.github.seancheung.airplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.seancheung.airplayer.R

/**
 * Full-screen first-launch local network consent shown before binding [AirPlayService].
 * Back and Exit both close without binding or persisting consent.
 */
@Composable
fun FirstRunConsentOverlay(
    onEnableReceiver: () -> Unit,
    onExit: () -> Unit,
) {
    val exitFocus = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme

    BackHandler(onBack = onExit)

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { exitFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 40.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = colors.surface,
            contentColor = colors.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .border(1.dp, colors.outline, RoundedCornerShape(18.dp))
                    .padding(horizontal = 28.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(colors.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = null,
                            tint = colors.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.receiver_consent_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.receiver_consent_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ConsentInfoRow(
                        icon = Icons.Filled.Wifi,
                        title = stringResource(R.string.receiver_consent_discoverability_title),
                        body = stringResource(R.string.receiver_consent_discoverability_body),
                    )
                    ConsentInfoRow(
                        icon = Icons.Filled.Cast,
                        title = stringResource(R.string.receiver_consent_direct_fetch_title),
                        body = stringResource(R.string.receiver_consent_direct_fetch_body),
                    )
                    ConsentInfoRow(
                        icon = Icons.Filled.Lock,
                        title = stringResource(R.string.receiver_consent_privacy_title),
                        body = stringResource(R.string.receiver_consent_privacy_body),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceVariant)
                        .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(colors.primary),
                    )
                    Text(
                        text = stringResource(R.string.receiver_consent_approval_mode),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DialogActionButton(
                        label = stringResource(R.string.receiver_consent_exit),
                        onClick = onExit,
                        modifier = Modifier.focusRequester(exitFocus),
                    )
                    DialogActionButton(
                        label = stringResource(R.string.receiver_consent_enable),
                        onClick = onEnableReceiver,
                    )
                }
            }
        }
    }
}

/**
 * Window-level per-session access approval overlay rendered above all visible screens
 * (including Settings, Logs, fullscreen playback, and other dialogs).
 *
 * Defaults D-pad focus to Decline, declines on Back dismissal, and guards against duplicate
 * responses or stale prompt IDs across timeouts and replacements.
 */
@Composable
fun AccessApprovalOverlay(
    promptId: Long,
    peer: String,
    onAllowOnce: (Long) -> Unit,
    onDecline: (Long) -> Unit,
) {
    val declineFocus = remember(promptId) { FocusRequester() }
    var responded by remember(promptId) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val displayPeer = peer.trim().ifEmpty { stringResource(R.string.receiver_approval_unknown_peer) }

    val safeRespond: (Boolean) -> Unit = { allow ->
        if (!responded) {
            responded = true
            if (allow) onAllowOnce(promptId) else onDecline(promptId)
        }
    }

    LaunchedEffect(promptId) {
        withFrameNanos { }
        runCatching { declineFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = { safeRespond(false) },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 40.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.surface,
                contentColor = colors.onSurface,
            ) {
                Column(
                    modifier = Modifier
                        .border(1.dp, colors.outline, RoundedCornerShape(18.dp))
                        .padding(horizontal = 28.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(colors.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Security,
                                contentDescription = null,
                                tint = colors.onPrimaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Text(
                            text = stringResource(R.string.receiver_approval_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                    }

                    Text(
                        text = stringResource(R.string.receiver_approval_peer_message, displayPeer),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Text(
                        text = stringResource(R.string.receiver_approval_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(2.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DialogActionButton(
                            label = stringResource(R.string.receiver_approval_decline),
                            onClick = { safeRespond(false) },
                            modifier = Modifier.focusRequester(declineFocus),
                        )
                        DialogActionButton(
                            label = stringResource(R.string.receiver_approval_allow_once),
                            onClick = { safeRespond(true) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsentInfoRow(
    icon: ImageVector,
    title: String,
    body: String,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DialogActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 140.dp, minHeight = 48.dp)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) colors.primary else colors.surfaceVariant, shape)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) colors.primary else colors.outline,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (focused) colors.onPrimary else colors.onSurface
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
