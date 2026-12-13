package io.github.seancheung.airplayer.ui

import android.app.Activity
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.seancheung.airplayer.R
import io.github.seancheung.airplayer.audio.TrackInfo
import io.github.seancheung.airplayer.service.AirPlayService.DiagnosticsStage
import io.github.seancheung.airplayer.service.AirPlayService.ServerState
import io.github.seancheung.airplayer.viewmodel.DebugInfo
import io.github.seancheung.airplayer.viewmodel.MainViewModel
import io.github.seancheung.airplayer.visualizer.Patterns
import io.github.seancheung.airplayer.visualizer.PhosphorView
import kotlinx.coroutines.delay

private enum class Screen { HOME, SETTINGS, LOGS }

private val MintFocus = Color(0xFF8CF5CA)
private val MatteSurface = Color(0xCC0B0D10)
private val MatteBorder = Color(0x26FFFFFF)
private val MatteDialogBg = Color(0xFF12151A)
private val MutedWhite = Color(0xB8FFFFFF)
private val StatusError = Color(0xFFFF7A7A)
private val StatusStopped = Color(0xFF88929E)

@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onSurfaceAvailable: (android.view.Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit,
) {
    var screen by remember { mutableStateOf(Screen.HOME) }
    val pin by viewModel.pinCode.collectAsState()
    val videoAspect by viewModel.videoAspect.collectAsState()
    val connections by viewModel.connectionCount.collectAsState()
    val audioOnly by viewModel.audioOnly.collectAsState()
    val videoCasting by viewModel.videoCasting.collectAsState()
    val hlsPlayer by viewModel.hlsPlayer.collectAsState()
    val photo by viewModel.photo.collectAsState()
    val autoAudioMode by viewModel.autoAudioMode.collectAsState()
    var showModePrompt by remember { mutableStateOf(false) }
    var showStopConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(audioOnly) {
        if (audioOnly && !autoAudioMode) showModePrompt = true
    }

    LaunchedEffect(pin) { if (pin != null) screen = Screen.HOME }

    val pictureReady by viewModel.pictureReady.collectAsState()
    val mirroring = connections > 0 && !audioOnly && photo == null
    val waitingForPicture = (mirroring || videoCasting) && !pictureReady && photo == null
    val immersive = (mirroring || videoCasting || photo != null) && screen == Screen.HOME && pin == null

    val activity = LocalContext.current as? Activity
    LaunchedEffect(immersive) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (immersive) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Single, stable video surface at the bottom of the z-stack.
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = if (immersive) Color.Black else TvBackground,
        contentColor = TvIdleFg
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (connections > 0 && !videoCasting && photo == null) {
                MirroringView(
                    onSurfaceAvailable = onSurfaceAvailable,
                    onSurfaceDestroyed = onSurfaceDestroyed,
                    aspectRatio = videoAspect,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            hlsPlayer?.let { player ->
                if (videoCasting) {
                    HlsVideoView(player = player, modifier = Modifier.align(Alignment.Center))
                }
            }

            if (screen == Screen.HOME) {
                Crossfade(targetState = photo, label = "airplay-photo") { bmp ->
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize().background(Color.Black),
                            contentScale = ContentScale.Fit
                        )
                    }
                }
            }

            when (screen) {
                Screen.SETTINGS -> {
                    BackHandler { screen = Screen.HOME }
                    SettingsScreen(
                        viewModel = viewModel,
                        onBack = { screen = Screen.HOME },
                        onOpenLogs = { screen = Screen.LOGS }
                    )
                }
                Screen.LOGS -> {
                    BackHandler { screen = Screen.SETTINGS }
                    LogsScreen(viewModel = viewModel, onBack = { screen = Screen.SETTINGS })
                }
                Screen.HOME -> {
                    val anyCasting = mirroring || audioOnly || videoCasting || photo != null
                    BackHandler(enabled = anyCasting && pin == null) { showStopConfirm = true }
                    HomeScreen(
                        viewModel = viewModel,
                        mirroring = (mirroring || videoCasting) && !waitingForPicture,
                        waiting = waitingForPicture,
                        audioOnly = audioOnly,
                        photoActive = photo != null,
                        onOpenSettings = { screen = Screen.SETTINGS },
                    )
                }
            }
        }
    }

    if (pin != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissPin() },
            containerColor = MatteDialogBg,
            titleContentColor = Color.White,
            textContentColor = MutedWhite,
            shape = RoundedCornerShape(16.dp),
            title = { Text(stringResource(R.string.dialog_pin_title), fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.dialog_pin_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedWhite
                    )
                    Text(
                        text = pin!!,
                        style = MaterialTheme.typography.displayLarge,
                        fontWeight = FontWeight.Bold,
                        color = MintFocus
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissPin() }) {
                    Text(stringResource(R.string.btn_ok), color = MintFocus)
                }
            }
        )
    }

    if (showStopConfirm) {
        AlertDialog(
            onDismissRequest = { showStopConfirm = false },
            containerColor = MatteDialogBg,
            titleContentColor = Color.White,
            textContentColor = MutedWhite,
            shape = RoundedCornerShape(16.dp),
            title = { Text(stringResource(R.string.dialog_stop_cast_title), fontWeight = FontWeight.SemiBold) },
            text = { Text(stringResource(R.string.dialog_stop_cast_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showStopConfirm = false
                    viewModel.restartServer()
                }) { Text(stringResource(R.string.btn_end), color = MintFocus) }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirm = false }) {
                    Text(stringResource(R.string.btn_cancel), color = MutedWhite)
                }
            }
        )
    }

    if (showModePrompt) {
        AlertDialog(
            onDismissRequest = { showModePrompt = false },
            containerColor = MatteDialogBg,
            titleContentColor = Color.White,
            textContentColor = MutedWhite,
            shape = RoundedCornerShape(16.dp),
            title = { Text(stringResource(R.string.dialog_audio_mode_title), fontWeight = FontWeight.SemiBold) },
            text = { Text(stringResource(R.string.dialog_audio_mode_text)) },
            confirmButton = {
                TextButton(onClick = { showModePrompt = false }) {
                    Text(stringResource(R.string.btn_ok), color = MintFocus)
                }
            }
        )
    }
}

@Composable
private fun HomeScreen(
    viewModel: MainViewModel,
    mirroring: Boolean,
    waiting: Boolean,
    audioOnly: Boolean,
    photoActive: Boolean,
    onOpenSettings: () -> Unit,
) {
    val debugEnabled by viewModel.debugEnabled.collectAsState()
    val debugInfo by viewModel.debugInfo.collectAsState()

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            mirroring || photoActive -> {
                if (debugEnabled) {
                    DebugOverlay(debugInfo, Modifier.align(Alignment.TopStart).padding(16.dp))
                }
            }
            waiting -> {
                val receiverName by viewModel.serverName.collectAsState()
                var delayed by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { delay(6500); delayed = true }
                Column(
                    modifier = Modifier.fillMaxSize().background(Color(0xFF0A0C0F)).padding(horizontal = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (!delayed) {
                        CircularProgressIndicator(
                            color = MintFocus,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.height(18.dp))
                    }
                    Text(
                        text = if (delayed) "Waiting for video" else "Connecting to AirPlay…",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Medium
                    )
                    if (delayed) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Select “$receiverName” in AirPlay or Screen Mirroring.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedWhite
                        )
                        Spacer(Modifier.height(20.dp))
                        TvButton(onClick = { viewModel.restartServer() }) { Text("End session") }
                    }
                }
            }
            else -> ListeningRoom(viewModel, audioOnly, onOpenSettings)
        }
    }
}

@Composable
private fun ListeningRoom(viewModel: MainViewModel, music: Boolean, onSettings: () -> Unit) {
    val theme by viewModel.deckTheme.collectAsState()
    val track by viewModel.trackInfo.collectAsState()
    val playing by viewModel.playing.collectAsState()
    val state by viewModel.serverState.collectAsState()
    val name by viewModel.serverName.collectAsState()
    val stage by viewModel.diagnosticsStage.collectAsState()
    val running = state == ServerState.RUNNING || state == ServerState.STARTING
    val failed = state == ServerState.ERROR || stage == DiagnosticsStage.ERROR_CODEC || stage == DiagnosticsStage.ERROR_NETWORK
    val visual = theme == "phosphor"
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val scene = Patterns.select(if (music) track.sequence else 0, offset)
    val focus = remember { FocusRequester() }
    var activity by remember { mutableIntStateOf(0) }
    var hidden by remember { mutableStateOf(false) }

    LaunchedEffect(visual, music, playing, scene, activity) {
        hidden = false
        if (visual && music && playing) {
            delay(6500)
            runCatching { focus.requestFocus() }
            hidden = true
        }
    }

    LaunchedEffect(music) {
        runCatching { focus.requestFocus() }
    }

    val statusDotColor = when {
        failed -> StatusError
        running -> MintFocus
        else -> StatusStopped
    }
    val statusText = when {
        state == ServerState.STARTING -> "Starting"
        failed -> "Connection error"
        running -> "AirPlay ready"
        else -> "Stopped"
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent {
                if (visual && it.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    activity++
                    hidden = false
                }
                false
            }
    ) {
        if (visual) {
            AndroidView(
                factory = { PhosphorView(it) },
                modifier = Modifier.fillMaxSize(),
                update = { it.show(scene, music, music && playing) }
            )
        } else {
            RoomImage(when (theme) {
                "disc" -> R.drawable.disc
                "frame" -> R.drawable.frame
                else -> R.drawable.tape
            }, Modifier.fillMaxSize())
        }

        val h = maxHeight
        val art = if (music) track else TrackInfo()
        val stageBox = Modifier
            .align(Alignment.TopCenter)
            .padding(top = h * (if (theme == "frame") .266f else .296f))
            .fillMaxWidth(.94f)
            .height(h * .465f)

        when (theme) {
            "phosphor" -> Unit
            "disc" -> DiscDeck(art, music && playing, stageBox)
            "frame" -> FrameDeck(art, music && playing, stageBox)
            else -> TapeDeck(art, music && playing, stageBox)
        }

        // Keep overlay composed when hidden so focus on Play/Pause stays live for D-pad Center.
        Box(modifier = Modifier.fillMaxSize().alpha(if (hidden) 0f else 1f)) {
            if (!hidden) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (music && visual) 148.dp else 112.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                0f to Color(0xB8080A0C),
                                1f to Color.Transparent
                            )
                        )
                )
                if (music && !visual) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    1f to Color(0xB8080A0C)
                                )
                            )
                    )
                }
            }

            if (!music) {
                // Idle: single top rail in safe area.
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp, vertical = 28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = name,
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(statusDotColor)
                            )
                            Text(
                                text = statusText,
                                color = MutedWhite,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MatteSurface)
                            .border(1.dp, MatteBorder, CircleShape)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (visual) {
                            TvIconButton(
                                onClick = { offset = (offset + 1) % 100 },
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Next visualizer pattern",
                                tint = MintFocus
                            )
                        }
                        TvIconButton(
                            onClick = {
                                when {
                                    failed -> viewModel.restartServer()
                                    running -> viewModel.stopServer()
                                    else -> viewModel.startServer()
                                }
                            },
                            imageVector = when {
                                failed -> Icons.Default.Replay
                                running -> Icons.Default.Stop
                                else -> Icons.Default.PlayArrow
                            },
                            contentDescription = stringResource(
                                if (failed) R.string.btn_retry
                                else if (running) R.string.btn_stop
                                else R.string.btn_start
                            ),
                            tint = if (failed) StatusError else MintFocus
                        )
                        TvIconButton(
                            onClick = onSettings,
                            imageVector = Icons.Default.Settings,
                            contentDescription = stringResource(R.string.tab_settings),
                            modifier = Modifier.focusRequester(focus),
                            tint = MintFocus
                        )
                    }
                }
            } else {
                // Playback: compact title/artist top rail; Phosphor keeps controls in top rail so bottom stays unobstructed.
                val title = track.title.ifBlank { name }
                val artistLine = listOf(track.artist, track.album)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")

                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 24.dp)
                        ) {
                            Text(
                                text = title,
                                color = Color.White,
                                fontSize = 22.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (artistLine.isNotBlank()) {
                                Text(
                                    text = artistLine,
                                    color = MutedWhite,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MatteSurface)
                                .border(1.dp, MatteBorder, CircleShape)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (visual) {
                                TvIconButton(
                                    onClick = { viewModel.dacpPrev() },
                                    imageVector = Icons.Default.SkipPrevious,
                                    contentDescription = stringResource(R.string.cd_previous),
                                    tint = Color.White
                                )
                                TvIconButton(
                                    onClick = { viewModel.dacpPlayPause() },
                                    imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (playing) "Pause" else "Play",
                                    modifier = Modifier.focusRequester(focus),
                                    tint = MintFocus
                                )
                                TvIconButton(
                                    onClick = { viewModel.dacpNext() },
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = stringResource(R.string.cd_next),
                                    tint = Color.White
                                )
                                TvIconButton(
                                    onClick = { offset = (offset + 1) % 100 },
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Next visualizer pattern",
                                    tint = MintFocus
                                )
                            }
                            TvIconButton(
                                onClick = onSettings,
                                imageVector = Icons.Default.Settings,
                                contentDescription = stringResource(R.string.tab_settings),
                                tint = MintFocus
                            )
                        }
                    }

                    if (visual) {
                        RoomTimeline(viewModel, Modifier.fillMaxWidth(0.45f))
                    }
                }

                if (!visual) {
                    // Art scenes: compact bottom bar in reserved space below stageBox.
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 48.dp, vertical = 22.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(MatteSurface)
                            .border(1.dp, MatteBorder, RoundedCornerShape(20.dp))
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TvIconButton(
                                onClick = { viewModel.dacpPrev() },
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = stringResource(R.string.cd_previous),
                                tint = Color.White
                            )
                            TvIconButton(
                                onClick = { viewModel.dacpPlayPause() },
                                imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playing) "Pause" else "Play",
                                modifier = Modifier.focusRequester(focus),
                                tint = MintFocus
                            )
                            TvIconButton(
                                onClick = { viewModel.dacpNext() },
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = stringResource(R.string.cd_next),
                                tint = Color.White
                            )
                        }
                        RoomTimeline(viewModel, Modifier.widthIn(min = 240.dp, max = 440.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomTimeline(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val position by viewModel.positionMs.collectAsState()
    val duration by viewModel.durationMs.collectAsState()
    if (duration <= 0L) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(_formatTime(position), color = MutedWhite, fontSize = 13.sp)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
                .clip(CircleShape)
                .background(Color(0x40FFFFFF))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth((position.toFloat() / duration).coerceIn(0f, 1f))
                    .background(MintFocus)
            )
        }
        Text(_formatTime(duration), color = MutedWhite, fontSize = 13.sp)
    }
}

private fun _formatTime(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun DebugOverlay(info: DebugInfo, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(MatteSurface, RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        val style = MaterialTheme.typography.labelSmall
        val color = Color.White.copy(alpha = 0.9f)

        if (info.videoCodec.isNotEmpty()) {
            Text("Video: ${info.videoCodec} ${info.videoRes}", style = style, color = color)
            Text("FPS: ${info.videoFps}  Bitrate: ${info.bitrateStr}", style = style, color = color)
            Text("Frames: ${info.videoFrames}  Drops: ${info.droppedFrames}", style = style, color = color)
            Text("Jitter: ${info.jitterStr}", style = style, color = color)
        }
        if (info.audioCodec.isNotEmpty()) {
            Text("Audio: ${info.audioCodec}  Vol: ${info.audioVolume}%", style = style, color = color)
        }
        Text("Clients: ${info.connections}", style = style, color = color)
    }
}
