package io.github.seancheung.airplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.seancheung.airplayer.R
import io.github.seancheung.airplayer.viewmodel.MainViewModel
import kotlin.math.roundToInt

// 10-foot Fire TV matte dark palette
private val BgMatte = Color(0xFF0B1015)
private val SurfacePanel = Color(0xFF121922)
private val SurfaceTile = Color(0xFF17202B)
private val SelectedTint = Color(0x1C8CF5CA)
private val FocusMint = Color(0xFF8CF5CA)
private val InkDark = Color(0xFF0B1015)

private val TextPrimary = Color(0xFFF6F8FA)
private val TextSecondary = Color(0xFF9EABB8)
private val TextSection = Color(0xFF8899A8)
private val DividerSubtle = Color(0x16FFFFFF)
private val BorderSubtle = Color(0x24FFFFFF)

private enum class SettingsCategory(
    val label: String,
    val icon: ImageVector
) {
    APPEARANCE("Appearance", Icons.Filled.Palette),
    SERVER("Server", Icons.Filled.Dns),
    DISPLAY("Display", Icons.Filled.Tv),
    ADVANCED("Advanced", Icons.Filled.Tune),
    DEVELOPER("Developer", Icons.Filled.Code),
    CREDITS("Credits", Icons.Filled.Info)
}

private data class ThemeOption(
    val key: String,
    val label: String,
    val icon: ImageVector
)

private val ThemeOptions = listOf(
    ThemeOption("tape", "Sunday Tapes", Icons.Filled.Radio),
    ThemeOption("disc", "Moonlight Hi-Fi", Icons.Filled.Album),
    ThemeOption("frame", "Sunroom", Icons.Filled.WbSunny),
    ThemeOption("phosphor", "Phosphor", Icons.Filled.GraphicEq)
)

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit = {},
    onOpenLogs: () -> Unit = {}
) {
    var selectedCategory by remember { mutableStateOf(SettingsCategory.APPEARANCE) }

    // Default D-pad focus on the first category so opening Settings never pops the IME.
    val initialFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { initialFocus.requestFocus() } }

    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = FocusMint,
            onPrimary = InkDark,
            background = BgMatte,
            onBackground = TextPrimary,
            surface = SurfacePanel,
            onSurface = TextPrimary,
            surfaceVariant = SurfaceTile,
            onSurfaceVariant = TextSecondary
        )
    ) {
        CompositionLocalProvider(LocalContentColor provides TextPrimary) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BgMatte)
            ) {
                // Minimal top bar: Back + Settings title + Logs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvIconButton(
                        onClick = onBack,
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.tab_settings),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.3.sp
                        ),
                        color = TextPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp)
                    )
                    TvIconButton(
                        onClick = onOpenLogs,
                        imageVector = Icons.AutoMirrored.Filled.Article,
                        contentDescription = stringResource(R.string.tab_logs),
                        tint = TextPrimary
                    )
                }

                HorizontalDivider(thickness = 1.dp, color = DividerSubtle)

                // Master-detail 10-foot layout: fixed narrow left rail + single selected detail pane
                Row(modifier = Modifier.fillMaxSize()) {
                    // Left category rail
                    Column(
                        modifier = Modifier
                            .width(236.dp)
                            .fillMaxHeight()
                            .padding(horizontal = 16.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SettingsCategory.entries.forEachIndexed { index, category ->
                            CategoryRailItem(
                                category = category,
                                selected = selectedCategory == category,
                                onSelect = { selectedCategory = category },
                                modifier = if (index == 0) Modifier.focusRequester(initialFocus) else Modifier
                            )
                        }
                    }

                    VerticalDivider(thickness = 1.dp, color = DividerSubtle)

                    // Right detail area: renders ONLY the selected category
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        when (selectedCategory) {
                            SettingsCategory.APPEARANCE -> AppearanceSettings(viewModel)
                            SettingsCategory.SERVER -> ServerSettings(viewModel)
                            SettingsCategory.DISPLAY -> DisplaySettings(viewModel)
                            SettingsCategory.ADVANCED -> AdvancedSettings(viewModel)
                            SettingsCategory.DEVELOPER -> DeveloperSettings(viewModel)
                            SettingsCategory.CREDITS -> CreditsScreen()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailList(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content
    )
}

@Composable
private fun AppearanceSettings(viewModel: MainViewModel) {
    val deckTheme by viewModel.deckTheme.collectAsState()
    DetailList {
        item(key = "appearance_themes") {
            ThemeSelectorGrid(deckTheme, viewModel::setDeckTheme)
        }
    }
}

@Composable
private fun ServerSettings(viewModel: MainViewModel) {
    val serverName by viewModel.serverName.collectAsState()
    val requirePin by viewModel.requirePin.collectAsState()
    val allowNewConn by viewModel.allowNewConn.collectAsState()
    val autoStart by viewModel.autoStart.collectAsState()
    DetailList {
        item(key = "server_group") {
            SettingGroupCard(title = stringResource(R.string.section_server)) {
                TextSettingRow(
                    title = stringResource(R.string.setting_server_name),
                    description = stringResource(R.string.setting_server_name_desc),
                    value = serverName,
                    onSave = { if (it.isNotBlank()) viewModel.setServerName(it.trim()) }
                )
                RowDivider()
                SwitchSettingRow(
                    title = stringResource(R.string.setting_auto_start),
                    description = stringResource(R.string.setting_auto_start_desc),
                    checked = autoStart,
                    onCheckedChange = { viewModel.setAutoStart(it) }
                )
            }
        }
        item(key = "connection_group") {
            SettingGroupCard(title = stringResource(R.string.section_connection)) {
                SwitchSettingRow(
                    title = stringResource(R.string.setting_require_pin),
                    description = stringResource(R.string.setting_require_pin_desc),
                    checked = requirePin,
                    onCheckedChange = { viewModel.setRequirePin(it) }
                )
                RowDivider()
                SwitchSettingRow(
                    title = stringResource(R.string.setting_allow_new_conn),
                    description = stringResource(R.string.setting_allow_new_conn_desc),
                    checked = allowNewConn,
                    onCheckedChange = { viewModel.setAllowNewConn(it) }
                )
            }
        }
    }
}

@Composable
private fun DisplaySettings(viewModel: MainViewModel) {
    val idlePreview by viewModel.idlePreview.collectAsState()
    val autoFullscreen by viewModel.autoFullscreen.collectAsState()
    val autoAudioMode by viewModel.autoAudioMode.collectAsState()
    val overscanned by viewModel.overscanned.collectAsState()
    DetailList {
        item(key = "display_video_group") {
            SettingGroupCard(title = "Screen & Mirroring") {
                SwitchSettingRow(
                    title = stringResource(R.string.setting_idle_preview),
                    description = stringResource(R.string.setting_idle_preview_desc),
                    checked = idlePreview,
                    onCheckedChange = { viewModel.setIdlePreview(it) }
                )
                RowDivider()
                SwitchSettingRow(
                    title = stringResource(R.string.setting_auto_fullscreen),
                    description = stringResource(R.string.setting_auto_fullscreen_desc),
                    checked = autoFullscreen,
                    onCheckedChange = { viewModel.setAutoFullscreen(it) }
                )
                RowDivider()
                SwitchSettingRow(
                    title = stringResource(R.string.setting_overscanned),
                    description = stringResource(R.string.setting_overscanned_desc),
                    checked = overscanned,
                    onCheckedChange = { viewModel.setOverscanned(it) }
                )
            }
        }
        item(key = "display_audio_group") {
            SettingGroupCard(title = "Audio Playback") {
                SwitchSettingRow(
                    title = stringResource(R.string.setting_auto_audio_mode),
                    description = stringResource(R.string.setting_auto_audio_mode_desc),
                    checked = autoAudioMode,
                    onCheckedChange = { viewModel.setAutoAudioMode(it) }
                )
            }
        }
    }
}

@Composable
private fun AdvancedSettings(viewModel: MainViewModel) {
    val h265Enabled by viewModel.h265Enabled.collectAsState()
    val hlsVideoEnabled by viewModel.hlsVideoEnabled.collectAsState()
    val maxCastResolution by viewModel.maxCastResolution.collectAsState()
    val proxyEnabled by viewModel.proxyEnabled.collectAsState()
    val proxyType by viewModel.proxyType.collectAsState()
    val proxyHost by viewModel.proxyHost.collectAsState()
    val proxyPort by viewModel.proxyPort.collectAsState()
    val alacEnabled by viewModel.alacEnabled.collectAsState()
    val aacEnabled by viewModel.aacEnabled.collectAsState()
    val resolution by viewModel.resolution.collectAsState()
    val videoDecoder by viewModel.videoDecoder.collectAsState()
    val maxFps by viewModel.maxFps.collectAsState()
    val serverPort by viewModel.serverPort.collectAsState()
    val swAlacEnabled by viewModel.swAlacEnabled.collectAsState()
    DetailList {
        item(key = "advanced_stream_group") {
            SettingGroupCard(title = "Network & Stream") {
                TextSettingRow(
                    title = stringResource(R.string.setting_server_port),
                    description = stringResource(R.string.setting_server_port_desc),
                    value = serverPort.toString(),
                    keyboardType = KeyboardType.Number,
                    onSave = { it.toIntOrNull()?.let { p -> if (p in 1..65535) viewModel.setServerPort(p) } }
                )
                RowDivider()
                SettingResolution(
                    value = resolution,
                    onValueChange = { viewModel.setResolution(it) }
                )
                RowDivider()
                SettingChipField(
                    title = stringResource(R.string.setting_max_fps),
                    description = stringResource(R.string.setting_max_fps_desc),
                    value = maxFps.toString(),
                    presets = listOf("24" to "24", "30" to "30", "60" to "60", "120" to "120"),
                    placeholder = stringResource(R.string.setting_max_fps_placeholder),
                    keyboard = KeyboardType.Number,
                    onValueChange = { it.toIntOrNull()?.let { v -> viewModel.setMaxFps(v) } }
                )
            }
        }

        item(key = "advanced_decode_group") {
            SettingGroupCard(title = stringResource(R.string.section_decode)) {
                SettingChoice(
                    title = stringResource(R.string.setting_video_decoder),
                    description = stringResource(R.string.setting_video_decoder_desc),
                    options = listOf(
                        "auto" to stringResource(R.string.decoder_auto),
                        "hardware" to stringResource(R.string.decoder_hardware),
                        "software" to stringResource(R.string.decoder_software)
                    ),
                    value = videoDecoder,
                    onValueChange = { viewModel.setVideoDecoder(it) }
                )
                RowDivider()
                SwitchSettingRow(
                    title = stringResource(R.string.setting_h265),
                    description = stringResource(R.string.setting_h265_desc),
                    checked = h265Enabled,
                    onCheckedChange = { viewModel.setH265Enabled(it) }
                )
                RowDivider()
                SwitchSettingRow(
                    title = stringResource(R.string.setting_hls_video),
                    description = stringResource(R.string.setting_hls_video_desc),
                    checked = hlsVideoEnabled,
                    onCheckedChange = { viewModel.setHlsVideoEnabled(it) }
                )
                if (hlsVideoEnabled) {
                    RowDivider()
                    SettingChoice(
                        title = stringResource(R.string.setting_max_cast_resolution),
                        description = stringResource(R.string.setting_max_cast_resolution_desc),
                        options = listOf(
                            "1080" to stringResource(R.string.res_1080p),
                            "1440" to stringResource(R.string.res_1440p),
                            "2160" to stringResource(R.string.res_4k),
                            "auto" to stringResource(R.string.res_auto)
                        ),
                        value = maxCastResolution,
                        onValueChange = { viewModel.setMaxCastResolution(it) }
                    )
                }
            }
        }

        item(key = "advanced_proxy_group") {
            SettingGroupCard(title = "Proxy") {
                SwitchSettingRow(
                    title = stringResource(R.string.setting_proxy),
                    description = stringResource(R.string.setting_proxy_desc),
                    checked = proxyEnabled,
                    onCheckedChange = { viewModel.setProxyEnabled(it) }
                )
                if (proxyEnabled) {
                    RowDivider()
                    SettingChoice(
                        title = stringResource(R.string.setting_proxy_type),
                        description = stringResource(R.string.setting_proxy_type_desc),
                        options = listOf(
                            "http" to stringResource(R.string.proxy_http),
                            "socks" to stringResource(R.string.proxy_socks)
                        ),
                        value = proxyType,
                        onValueChange = { viewModel.setProxyType(it) }
                    )
                    RowDivider()
                    TextSettingRow(
                        title = stringResource(R.string.setting_proxy_host),
                        description = stringResource(R.string.setting_proxy_host_desc),
                        value = proxyHost,
                        onSave = { viewModel.setProxyHost(it.trim()) }
                    )
                    RowDivider()
                    TextSettingRow(
                        title = stringResource(R.string.setting_proxy_port),
                        description = stringResource(R.string.setting_proxy_port_desc),
                        value = proxyPort.toString(),
                        keyboardType = KeyboardType.Number,
                        onSave = { it.toIntOrNull()?.let { p -> if (p in 1..65535) viewModel.setProxyPort(p) } }
                    )
                }
            }
        }

        item(key = "advanced_audio_group") {
            SettingGroupCard(title = "Audio Codecs") {
                SwitchSettingRow(
                    title = stringResource(R.string.setting_alac),
                    description = stringResource(R.string.setting_alac_desc),
                    checked = alacEnabled,
                    onCheckedChange = { viewModel.setAlacEnabled(it) }
                )
                RowDivider()
                SwitchSettingRow(
                    title = stringResource(R.string.setting_sw_alac),
                    description = stringResource(R.string.setting_sw_alac_desc),
                    checked = swAlacEnabled,
                    onCheckedChange = { viewModel.setSwAlacEnabled(it) }
                )
                RowDivider()
                SwitchSettingRow(
                    title = stringResource(R.string.setting_aac),
                    description = stringResource(R.string.setting_aac_desc),
                    checked = aacEnabled,
                    onCheckedChange = { viewModel.setAacEnabled(it) }
                )
            }
        }
    }
}

@Composable
private fun DeveloperSettings(viewModel: MainViewModel) {
    val enforceSdr by viewModel.enforceSdr.collectAsState()
    val audioLatencyMs by viewModel.audioLatencyMs.collectAsState()
    val debugEnabled by viewModel.debugEnabled.collectAsState()
    val developerOptions by viewModel.developerOptions.collectAsState()
    val keyAllowFrameDrop by viewModel.keyAllowFrameDrop.collectAsState()
    val realtimeDecoderPriority by viewModel.realtimeDecoderPriority.collectAsState()
    val operatingRateHint by viewModel.operatingRateHint.collectAsState()
    val scheduledOutputBufferRelease by viewModel.scheduledOutputBufferRelease.collectAsState()
    val benchmarkLog by viewModel.benchmarkLog.collectAsState()
    val audioBufferMultiplier by viewModel.audioBufferMultiplier.collectAsState()
    DetailList {
        item(key = "developer_gate") {
            SettingGroupCard {
                SwitchSettingRow(
                    title = stringResource(R.string.setting_developer_options),
                    description = stringResource(R.string.setting_developer_options_desc),
                    checked = developerOptions,
                    onCheckedChange = { viewModel.setDeveloperOptions(it) }
                )
            }
        }

        if (developerOptions) {
            item(key = "developer_decoder_group") {
                SettingGroupCard(title = "Decoder & Frame Pacing") {
                    SwitchSettingRow(
                        title = stringResource(R.string.setting_key_allow_frame_drop),
                        description = stringResource(R.string.setting_key_allow_frame_drop_desc),
                        checked = keyAllowFrameDrop,
                        onCheckedChange = { viewModel.setKeyAllowFrameDrop(it) }
                    )
                    RowDivider()
                    SwitchSettingRow(
                        title = stringResource(R.string.setting_enforce_sdr),
                        description = stringResource(R.string.setting_enforce_sdr_desc),
                        checked = enforceSdr,
                        onCheckedChange = { viewModel.setEnforceSdr(it) }
                    )
                    RowDivider()
                    SwitchSettingRow(
                        title = stringResource(R.string.setting_realtime_decoder_priority),
                        description = stringResource(R.string.setting_realtime_decoder_priority_desc),
                        checked = realtimeDecoderPriority,
                        onCheckedChange = { viewModel.setRealtimeDecoderPriority(it) }
                    )
                    RowDivider()
                    SwitchSettingRow(
                        title = stringResource(R.string.setting_operating_rate_hint),
                        description = stringResource(R.string.setting_operating_rate_hint_desc),
                        checked = operatingRateHint,
                        onCheckedChange = { viewModel.setOperatingRateHint(it) }
                    )
                    RowDivider()
                    SwitchSettingRow(
                        title = stringResource(R.string.setting_scheduled_output_buffer_release),
                        description = stringResource(R.string.setting_scheduled_output_buffer_release_desc),
                        checked = scheduledOutputBufferRelease,
                        onCheckedChange = { viewModel.setScheduledOutputBufferRelease(it) }
                    )
                }
            }

            item(key = "developer_audio_group") {
                SettingGroupCard(title = "Audio Timing") {
                    SwitchSettingRow(
                        title = stringResource(R.string.setting_audio_delay),
                        description = stringResource(R.string.setting_audio_delay_desc),
                        checked = audioLatencyMs >= 0,
                        onCheckedChange = { viewModel.setAudioLatencyMs(if (it) 250 else -1) }
                    )
                    if (audioLatencyMs >= 0) {
                        RowDivider()
                        var sliderVal by remember(audioLatencyMs) {
                            mutableFloatStateOf(audioLatencyMs.toFloat())
                        }
                        SettingSlider(
                            label = stringResource(R.string.setting_audio_delay),
                            value = sliderVal,
                            valueRange = 0f..1000f,
                            steps = 19,
                            stepSize = 50f,
                            valueText = stringResource(R.string.audio_delay_value, sliderVal.roundToInt()),
                            onValueChange = { sliderVal = it },
                            onValueChangeFinished = {
                                viewModel.setAudioLatencyMs(sliderVal.roundToInt())
                            }
                        )
                    }
                    RowDivider()
                    var audioBufferSliderVal by remember(audioBufferMultiplier) {
                        mutableFloatStateOf(audioBufferMultiplier.toFloat())
                    }
                    SettingSlider(
                        label = stringResource(R.string.setting_audio_buffer_multiplier),
                        description = stringResource(R.string.setting_audio_buffer_multiplier_desc),
                        value = audioBufferSliderVal,
                        valueRange = 4f..8f,
                        steps = 3,
                        stepSize = 1f,
                        valueText = stringResource(
                            R.string.setting_audio_buffer_multiplier_value,
                            audioBufferSliderVal.roundToInt()
                        ),
                        onValueChange = { audioBufferSliderVal = it },
                        onValueChangeFinished = {
                            viewModel.setAudioBufferMultiplier(audioBufferSliderVal.roundToInt())
                        }
                    )
                }
            }

            item(key = "developer_diagnostics_group") {
                SettingGroupCard(title = "Diagnostics") {
                    SwitchSettingRow(
                        title = stringResource(R.string.setting_debug_overlay),
                        description = stringResource(R.string.setting_debug_overlay_desc),
                        checked = debugEnabled,
                        onCheckedChange = { viewModel.setDebugEnabled(it) }
                    )
                    RowDivider()
                    SwitchSettingRow(
                        title = stringResource(R.string.setting_benchmark_log),
                        description = stringResource(R.string.setting_benchmark_log_desc),
                        checked = benchmarkLog,
                        onCheckedChange = { viewModel.setBenchmarkLog(it) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryRailItem(
    category: SettingsCategory,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val bgColor = when {
        focused -> FocusMint
        selected -> SelectedTint
        else -> Color.Transparent
    }
    val fgColor = if (focused) InkDark else TextPrimary
    val borderMod = if (selected && !focused) {
        Modifier.border(1.dp, FocusMint.copy(alpha = 0.40f), shape)
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onSelect()
            }
            .background(bgColor, shape)
            .then(borderMod)
            .clickable { onSelect() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = category.icon,
            contentDescription = null,
            tint = if (focused) InkDark else if (selected) FocusMint else TextSecondary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = category.label,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingGroupCard(
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp
                ),
                color = TextSection,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
            )
        }
        val shape = RoundedCornerShape(12.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(SurfacePanel)
                .border(1.dp, DividerSubtle, shape),
            content = content
        )
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 18.dp),
        thickness = 1.dp,
        color = DividerSubtle
    )
}

@Composable
private fun ClickableSettingRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val bgColor = if (focused) FocusMint else Color.Transparent
    val fgColor = if (focused) InkDark else TextPrimary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .background(bgColor, shape)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides fgColor) {
            content()
        }
    }
}

@Composable
private fun ThemeSelectorGrid(value: String, onValueChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(2) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(2) { column ->
                    val option = ThemeOptions[2 * row + column]
                    var focused by remember { mutableStateOf(false) }
                    val chosen = value == option.key
                    val shape = RoundedCornerShape(14.dp)
                    val tint = if (focused) InkDark else TextPrimary
                    Column(Modifier.weight(1f).clip(shape)
                        .onFocusChanged { focused = it.isFocused }
                        .background(if (focused) FocusMint else SurfaceTile)
                        .border(2.dp, if (focused) FocusMint else Color.Transparent, shape)
                        .clickable { onValueChange(option.key) }) {
                        val preview = Modifier.fillMaxWidth().height(124.dp)
                        val art = when (option.key) {
                            "tape" -> R.drawable.tape
                            "disc" -> R.drawable.disc
                            "frame" -> R.drawable.frame
                            else -> null
                        }
                        Box(preview.background(Color.Black)) {
                            if (art != null) RoomImage(art, Modifier.fillMaxSize(), 4, ContentScale.Crop)
                            else SpectrumPreview()
                        }
                        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(option.icon, null, Modifier.size(20.dp), tint = tint)
                            Text(option.label, Modifier.weight(1f), color = tint,
                                fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            if (chosen) Icon(Icons.Filled.CheckCircle, "Selected", Modifier.size(20.dp),
                                tint = if (focused) InkDark else FocusMint)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpectrumPreview() {
    Canvas(Modifier.fillMaxSize().padding(16.dp)) {
        val width = size.width / 32
        val height = size.height / 13
        for (i in 0 until 32) {
            val n = (6 + 3 * kotlin.math.sin(i * .45) + 2 * kotlin.math.cos(i * 1.5)).toInt()
            for (j in 0..n) drawRect(
                color = Color.hsv(124f - j * 9f, .88f, .93f),
                topLeft = Offset(i * width, size.height - (j + 1) * height),
                size = Size(width * .78f, height * .8f)
            )
        }
    }
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val bgColor = when {
        focused -> FocusMint
        selected -> SelectedTint
        else -> SurfaceTile
    }
    val fgColor = if (focused) InkDark else TextPrimary
    val borderColor = when {
        focused -> FocusMint
        selected -> FocusMint.copy(alpha = 0.65f)
        else -> BorderSubtle
    }

    Box(
        modifier = Modifier
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .background(bgColor, shape)
            .border(1.dp, borderColor, shape)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = fgColor,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingResolution(
    value: String,
    onValueChange: (String) -> Unit
) {
    val presets = listOf(
        "auto" to stringResource(R.string.setting_resolution_auto),
        "1280x720" to "1280x720",
        "1920x1080" to "1920x1080",
        "3840x2160" to "3840x2160"
    )
    val isPreset = presets.any { it.first == value }
    var editing by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Text(
            text = stringResource(R.string.setting_resolution),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = TextPrimary
        )
        Text(
            text = stringResource(R.string.setting_resolution_desc),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { (key, label) ->
                ChoiceChip(label = label, selected = value == key, onClick = { onValueChange(key) })
            }
            ChoiceChip(
                label = stringResource(R.string.chip_custom),
                selected = !isPreset,
                onClick = { editing = true }
            )
        }
        if (!isPreset && value.contains("x")) {
            Spacer(Modifier.height(6.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = FocusMint)
        }
    }

    if (editing) {
        var width by remember { mutableStateOf("") }
        var height by remember { mutableStateOf("") }
        SettingsInputDialog(
            title = stringResource(R.string.setting_resolution),
            onDismiss = { editing = false },
            onConfirm = {
                val w = width.toIntOrNull()
                val h = height.toIntOrNull()
                if (w != null && w > 0 && h != null && h > 0) {
                    onValueChange("${w}x${h}")
                    editing = false
                }
            }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = width,
                    onValueChange = { width = it.filter { c -> c.isDigit() }.take(5) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.setting_resolution_width)) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    colors = dialogTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = height,
                    onValueChange = { height = it.filter { c -> c.isDigit() }.take(5) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.setting_resolution_height)) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    colors = dialogTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingChipField(
    title: String,
    description: String,
    value: String,
    presets: List<Pair<String, String>>,
    placeholder: String,
    keyboard: KeyboardType = KeyboardType.Text,
    onValueChange: (String) -> Unit
) {
    val isPreset = presets.any { it.first == value }
    var editing by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = TextPrimary
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { (key, label) ->
                ChoiceChip(label = label, selected = value == key, onClick = { onValueChange(key) })
            }
            ChoiceChip(
                label = stringResource(R.string.chip_custom),
                selected = !isPreset,
                onClick = { editing = true }
            )
        }
        if (!isPreset && value.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = FocusMint)
        }
    }

    if (editing) {
        var text by remember { mutableStateOf("") }
        SettingsInputDialog(
            title = title,
            onDismiss = { editing = false },
            onConfirm = {
                if (text.isNotBlank()) {
                    onValueChange(text)
                    editing = false
                }
            }
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(placeholder) },
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done),
                colors = dialogTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingChoice(
    title: String,
    description: String,
    options: List<Pair<String, String>>,
    value: String,
    onValueChange: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = TextPrimary
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (key, label) ->
                ChoiceChip(label = label, selected = value == key, onClick = { onValueChange(key) })
            }
        }
    }
}

@Composable
private fun TextSettingRow(
    title: String,
    description: String,
    value: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    onSave: (String) -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    ClickableSettingRow(onClick = { editing = true }) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = LocalContentColor.current.copy(alpha = 0.72f)
            )
        }
        Spacer(Modifier.width(16.dp))
        Text(
            text = value.ifBlank { "—" },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = LocalContentColor.current.copy(alpha = 0.90f)
        )
    }

    if (editing) {
        var text by remember { mutableStateOf(value) }
        SettingsInputDialog(
            title = title,
            onDismiss = { editing = false },
            onConfirm = {
                onSave(text)
                editing = false
            }
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = if (keyboardType == KeyboardType.Number) {
                        it.filter { c -> c.isDigit() }.take(5)
                    } else {
                        it
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
                colors = dialogTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SettingSlider(
    label: String,
    description: String? = null,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    stepSize: Float,
    valueText: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = FocusMint
            )
        }
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StepButton(
                icon = Icons.Filled.Remove,
                contentDescription = "Decrease $label",
                onClick = {
                    val next = (value - stepSize).coerceIn(valueRange.start, valueRange.endInclusive)
                    onValueChange(next)
                    onValueChangeFinished()
                }
            )
            Slider(
                value = value,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = valueRange,
                steps = steps,
                colors = SliderDefaults.colors(
                    thumbColor = FocusMint,
                    activeTrackColor = FocusMint,
                    inactiveTrackColor = SurfaceTile,
                    activeTickColor = InkDark,
                    inactiveTickColor = TextSecondary.copy(alpha = 0.4f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .focusProperties { canFocus = false }
            )
            StepButton(
                icon = Icons.Filled.Add,
                contentDescription = "Increase $label",
                onClick = {
                    val next = (value + stepSize).coerceIn(valueRange.start, valueRange.endInclusive)
                    onValueChange(next)
                    onValueChangeFinished()
                }
            )
        }
    }
}

@Composable
private fun StepButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) FocusMint else SurfaceTile, shape)
            .border(1.dp, if (focused) FocusMint else BorderSubtle, shape)
            .clickable { onClick() }
            .padding(8.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) InkDark else TextPrimary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val bgColor = if (focused) FocusMint else Color.Transparent
    val fgColor = if (focused) InkDark else TextPrimary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .clip(shape)
            .onFocusChanged { focused = it.isFocused }
            .background(bgColor, shape)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = fgColor
            )
            if (focused) Text(
                text = description,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = fgColor.copy(alpha = 0.72f)
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = if (focused) FocusMint else InkDark,
                checkedTrackColor = if (focused) InkDark else FocusMint,
                uncheckedThumbColor = if (focused) InkDark else TextSecondary,
                uncheckedTrackColor = if (focused) InkDark.copy(alpha = 0.22f) else SurfaceTile,
                uncheckedBorderColor = if (focused) InkDark else BorderSubtle
            )
        )
    }
}

@Composable
private fun SettingsInputDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfacePanel,
        titleContentColor = TextPrimary,
        textContentColor = TextPrimary,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = content,
        confirmButton = {
            TvButton(onClick = onConfirm) {
                Text(stringResource(R.string.btn_save))
            }
        },
        dismissButton = {
            TvButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}

@Composable
private fun dialogTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedBorderColor = FocusMint,
    unfocusedBorderColor = BorderSubtle,
    focusedLabelColor = FocusMint,
    unfocusedLabelColor = TextSecondary,
    cursorColor = FocusMint
)
