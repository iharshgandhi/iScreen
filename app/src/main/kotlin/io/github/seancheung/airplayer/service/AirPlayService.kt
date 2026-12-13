package io.github.seancheung.airplayer.service

import io.github.seancheung.airplayer.music.AndroidMusicSink
import io.github.seancheung.airplayer.music.MusicReceiver
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import android.view.Surface
import io.github.seancheung.airplayer.Prefs
import io.github.seancheung.airplayer.audio.AudioPlaybackTracker
import io.github.seancheung.airplayer.audio.DacpController
import io.github.seancheung.airplayer.audio.DmapParser
import io.github.seancheung.airplayer.audio.TrackInfo
import io.github.seancheung.airplayer.bridge.NativeBridge
import io.github.seancheung.airplayer.bridge.RaopCallbackHandler
import io.github.seancheung.airplayer.discovery.NsdServiceManager
import io.github.seancheung.airplayer.renderer.AudioRenderer
import io.github.seancheung.airplayer.renderer.HlsVideoPlayer
import io.github.seancheung.airplayer.renderer.ProxyConfig
import io.github.seancheung.airplayer.renderer.VideoRenderer
import io.github.seancheung.airplayer.viewmodel.DebugInfo
import java.net.NetworkInterface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class AirPlayService : Service(), RaopCallbackHandler {

    private var nativeHandle = 0L
    @Volatile private var musicReceiver: MusicReceiver? = null
    private var nsdManager: NsdServiceManager? = null

    val videoRenderer = VideoRenderer()
    val audioRenderer = AudioRenderer()
    val hlsVideoPlayer by lazy { HlsVideoPlayer(this) }

    private val _serverState = MutableStateFlow(ServerState.STOPPED)
    val serverState = _serverState.asStateFlow()

    private val _diagnosticsStage = MutableStateFlow(DiagnosticsStage.STOPPED)
    val diagnosticsStage = _diagnosticsStage.asStateFlow()

    private val _diagnosticsDetail = MutableStateFlow("")
    val diagnosticsDetail = _diagnosticsDetail.asStateFlow()

    private val _connectionCount = MutableStateFlow(0)
    val connectionCount = _connectionCount.asStateFlow()

    private val _videoAspect = MutableStateFlow(16f / 9f)
    val videoAspect = _videoAspect.asStateFlow()

    private val _videoResolution = MutableStateFlow("")
    val videoResolution = _videoResolution.asStateFlow()

    private val _audioOnly = MutableStateFlow(false)
    val audioOnly = _audioOnly.asStateFlow()

    // AirPlay video (HLS) casting active (YouTube etc. in-app cast, not screen mirroring)
    private val _videoCasting = MutableStateFlow(false)
    val videoCasting = _videoCasting.asStateFlow()

    // AirPlay photo currently displayed (null = none). Photos app / slideshow via PUT /photo.
    private val expiryHandler = Handler(Looper.getMainLooper())
    private val expirePhotos = Runnable {
        if (_connectionCount.value == 0) clearPhoto()
    }
    private val _photo = MutableStateFlow<Bitmap?>(null)
    val photo = _photo.asStateFlow()

    // Small MRU cache for preloaded (cacheOnly) photos, looked up on displayCached.
    // Bounded by both entry count and total decoded bitmap bytes.
    private val photoCache = object : LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>): Boolean {
            if (size > MAX_PHOTO_CACHE_COUNT) return true
            var totalBytes = 0L
            for (bmp in values) totalBytes += bmp.allocationByteCount
            return totalBytes > MAX_PHOTO_CACHE_BYTES
        }
    }

    private val boundary = io.github.seancheung.airplayer.audio.TrackBoundary()
    private val _trackInfo = MutableStateFlow(TrackInfo())
    val trackInfo = _trackInfo.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs = _durationMs.asStateFlow()

    private val _playing = MutableStateFlow(false)
    val playing = _playing.asStateFlow()

    @Volatile private var directFrameSeen = false
    @Volatile private var mirrorFrameSeen = false
    @Volatile private var mirrorInputSeen = false
    val pictureReady: Boolean get() = when (mediaCoordinator.owner) {
        MediaOwner.MAIN_VIDEO -> directFrameSeen
        MediaOwner.MAIN_MIRROR -> mirrorFrameSeen
        else -> false
    }
    private fun resetMirror() {
        videoRenderer.release()
        mirrorFrameSeen = false
        mirrorInputSeen = false
    }

    private val playbackTracker = AudioPlaybackTracker()
    private val mediaCoordinator = MediaOwnershipCoordinator(
        stopSecondaryMusic = { musicReceiver?.stopActiveSession() },
        flushMainAudio = { audioRenderer.stop() },
        stopHlsVideo = { hlsVideoPlayer.stop() },
        clearPhoto = { clearPhotoInternal() },
        clearPin = { clearPin() },
        setAudioOnly = { audioOnly -> applyAudioOnly(audioOnly) },
        resetMainAudioSession = {
            _trackInfo.value = TrackInfo()
            dacpController?.clear()
            _resetAudioPlayback()
        },
        setDiagnostics = { stage, detail ->
            _diagnosticsStage.value = stage
            _diagnosticsDetail.value = detail
        },
    )
    private val audioWatchdog = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val changed = playbackTracker.refresh(now)
            if (changed) {
                _syncPlaybackFlows(now)
                _updatePlaybackState()
            }
            if (playbackTracker.isPlaying) {
                expiryHandler.postDelayed(this, AUDIO_WATCHDOG_MS)
            }
        }
    }

    fun currentPositionMs(): Long {
        val now = SystemClock.elapsedRealtime()
        if (playbackTracker.refresh(now)) {
            _syncPlaybackFlows(now)
            _updatePlaybackState()
        }
        return playbackTracker.currentPositionMs(now)
    }

    @Volatile var dacpController: DacpController? = null
        private set
    private var mediaSession: MediaSessionCompat? = null

    @Volatile var logCallback: ((String) -> Unit)? = null
    var modeCallback: ((Boolean) -> Unit)? = null

    @Volatile private var _lastPin: String? = null
    @Volatile var pinCallback: ((String?) -> Unit)? = null
        set(value) {
            field = value
            // ui replay only: binding the activity must not mint a new native pin
            value?.invoke(_lastPin)
        }

    private fun log(msg: String) {
        Log.i(TAG, msg)
        logCallback?.invoke(msg)
    }

    inner class LocalBinder : Binder() {
        val service: AirPlayService
            get() = this@AirPlayService
    }

    override fun onBind(intent: Intent?): IBinder = LocalBinder()

    override fun onCreate() {
        super.onCreate()
        dacpController = DacpController(this)
        mediaSession = MediaSessionCompat(this, "AirPlay").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { play() }
                override fun onPause() { pause() }
                override fun onSkipToNext() { dacpController?.nextItem() }
                override fun onSkipToPrevious() { dacpController?.prevItem() }
            })
        }

        hlsVideoPlayer.logCallback = { msg -> log(msg) }
        hlsVideoPlayer.onRenderedFirstFrame = {
            if (mediaCoordinator.isOwner(MediaOwner.MAIN_VIDEO)) {
                directFrameSeen = true
                log("First direct video frame")
                _diagnosticsStage.value = DiagnosticsStage.RENDERING
                _diagnosticsDetail.value = if (hlsVideoPlayer.isCurrentMediaHls) "hls" else "video"
            }
        }
        hlsVideoPlayer.onError = { err ->
            if (mediaCoordinator.isOwner(MediaOwner.MAIN_VIDEO)) {
                _diagnosticsStage.value = DiagnosticsStage.ERROR_CODEC
                _diagnosticsDetail.value = err
            }
        }
        audioRenderer.onFirstPcmWritten = {
            if (mediaCoordinator.isMainAudioOwner()) {
                _diagnosticsStage.value = DiagnosticsStage.RENDERING
                _diagnosticsDetail.value = "audio"
            }
        }
        audioRenderer.onCodecError = { err ->
            if (mediaCoordinator.isMainAudioOwner()) {
                _diagnosticsStage.value = DiagnosticsStage.ERROR_CODEC
                _diagnosticsDetail.value = err
            }
        }
        videoRenderer.onCodecError = { err ->
            if (mediaCoordinator.isOwner(MediaOwner.MAIN_MIRROR)) {
                _diagnosticsStage.value = DiagnosticsStage.ERROR_CODEC
                _diagnosticsDetail.value = err
            }
        }
        videoRenderer.onFirstFrameRendered = {
            mirrorFrameSeen = true
            log("First mirror frame submitted to surface")
            mediaCoordinator.onFirstMirrorFrameRendered()
        }
        applyHlsPrefs()
        hlsVideoPlayer.onActiveChanged = { active ->
            _videoCasting.value = active
            mediaCoordinator.onHlsActiveChanged(active)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }

    // The process-wide queue orders teardown before a replacement service binds the same port.
    // Main owns commands and state publication. A late worker cannot revive a stopped listener.
    var requested = false
        private set
    @Volatile private var generation = 0L

    fun startServer(name: String) {
        if (requested) return
        requested = true
        val ticket = ++generation
        _serverState.value = ServerState.STARTING
        receiverWorker.execute {
            if (ticket != generation) return@execute
            try {
                startListeners(name, ticket)
            } catch (e: Exception) {
                Log.e(TAG, "Could not start receiver", e)
                _teardownSession()
                startError(ticket, "start_failed")
            }
        }
    }

    private fun startListeners(name: String, ticket: Long) {
        _diagnosticsStage.value = DiagnosticsStage.STOPPED
        _diagnosticsDetail.value = ""
        val effectiveName = name.ifBlank { Prefs.DEF_SERVER_NAME }
        if (dacpController == null) dacpController = DacpController(this)

        val prefs = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)

        nsdManager = NsdServiceManager(this).apply {
            onError = { err ->
                receiverWorker.execute {
                    if (ticket == generation && nsdManager === this) {
                        log("Network/mDNS error: $err")
                        _teardownSession()
                        startError(ticket, err)
                    }
                }
            }
            acquireMulticastLock()
        }

        val hwAddr = getHwAddr()
        val keyFile = filesDir.resolve("airplay.pem").absolutePath
        val nohold = prefs.getBoolean(Prefs.ALLOW_NEW_CONN, Prefs.DEF_ALLOW_NEW_CONN)
        val requirePin = prefs.getBoolean(Prefs.REQUIRE_PIN, Prefs.DEF_REQUIRE_PIN)

        nativeHandle = NativeBridge.nativeInit(this, hwAddr, effectiveName, keyFile, nohold, requirePin)
        if (nativeHandle == 0L) {
            log("Native init failed")
            _failStart(ticket, "native_init_failed")
            return
        }

        // apply settings from preferences
        val maxFps = prefs.getInt(Prefs.MAX_FPS, Prefs.DEF_MAX_FPS)
        val overscanned = prefs.getBoolean(Prefs.OVERSCANNED, Prefs.DEF_OVERSCANNED)
        val audioLatencyMs = prefs.getInt(Prefs.AUDIO_LATENCY_MS, Prefs.DEF_AUDIO_LATENCY_MS)
        val h265 = VideoRenderer.supportsH265() && prefs.getBoolean(Prefs.H265_ENABLED, Prefs.DEF_H265_ENABLED)
        val alac = prefs.getBoolean(Prefs.ALAC_ENABLED, Prefs.DEF_ALAC_ENABLED)
        val aac = prefs.getBoolean(Prefs.AAC_ENABLED, Prefs.DEF_AAC_ENABLED)

        audioRenderer.swAlacEnabled = prefs.getBoolean(Prefs.SW_ALAC_ENABLED, Prefs.DEF_SW_ALAC_ENABLED)
        audioRenderer.audioBufferMultiplier = prefs.getInt(Prefs.AUDIO_BUFFER_MULTIPLIER, Prefs.DEF_AUDIO_BUFFER_MULTIPLIER)
        videoRenderer.enforceSdr = prefs.getBoolean(Prefs.ENFORCE_SDR, Prefs.DEF_ENFORCE_SDR)
        videoRenderer.keyAllowFrameDrop = prefs.getBoolean(Prefs.KEY_ALLOW_FRAME_DROP, Prefs.DEF_KEY_ALLOW_FRAME_DROP)
        val realtimePriority = prefs.getBoolean(Prefs.KEY_PRIORITY, Prefs.DEF_KEY_PRIORITY)
        videoRenderer.realtimeDecoderPriority = realtimePriority
        videoRenderer.operatingRateHint = prefs.getBoolean(Prefs.KEY_OPERATING_RATE, Prefs.DEF_KEY_OPERATING_RATE)
        videoRenderer.benchmarkLog = prefs.getBoolean(Prefs.BENCHMARK_LOG, Prefs.DEF_BENCHMARK_LOG)
        videoRenderer.benchmarkLogCallback = { msg -> logCallback?.invoke(msg) }
        videoRenderer.scheduledOutputBufferRelease = prefs.getBoolean(Prefs.SCHEDULED_OUTPUT_BUFFER_RELEASE, Prefs.DEF_SCHEDULED_OUTPUT_BUFFER_RELEASE)
        videoRenderer.decoderMode = prefs.getString(Prefs.VIDEO_DECODER, Prefs.DEF_VIDEO_DECODER)!!
        audioRenderer.realtimeDecoderPriority = realtimePriority
        NativeBridge.nativeSetH265Enabled(nativeHandle, h265)
        // Enable AirPlay video / HLS so in-app cast (YouTube etc.) streams video, not just audio.
        // Must run before nativeStart() registers the dnssd feature record.
        val hlsEnabled = prefs.getBoolean(Prefs.HLS_VIDEO_ENABLED, Prefs.DEF_HLS_VIDEO_ENABLED)
        NativeBridge.nativeSetHlsEnabled(nativeHandle, hlsEnabled)
        applyHlsPrefs()
        NativeBridge.nativeSetCodecs(nativeHandle, alac, aac)
        NativeBridge.nativeSetPlist(nativeHandle, "maxFPS", maxFps)
        NativeBridge.nativeSetPlist(nativeHandle, "overscanned", if (overscanned) 1 else 0)
        if (audioLatencyMs >= 0) {
            NativeBridge.nativeSetPlist(nativeHandle, "audio_delay_micros", audioLatencyMs * 1000)
        }

        // set display params
        val dm = resources.displayMetrics
        val res = prefs.getString(Prefs.RESOLUTION, Prefs.DEF_RESOLUTION)!!
        val (w, h) = if (res != "auto" && res.contains("x")) {
            val parts = res.split("x")
            (parts[0].toIntOrNull() ?: 1920) to (parts[1].toIntOrNull() ?: 1080)
        } else {
            dm.widthPixels.coerceAtMost(1920) to dm.heightPixels.coerceAtMost(1080)
        }
        videoRenderer.setResolution(w, h)
        _videoResolution.value = "${w}x${h}"
        _videoAspect.value = w.toFloat() / h
        NativeBridge.nativeSetDisplaySize(nativeHandle, w, h, maxFps)

        val requestedPort = prefs.getInt(Prefs.SERVER_PORT, Prefs.DEF_SERVER_PORT).coerceIn(1, 65535)
        if (generation != ticket) return // queued stop owns cleanup
        val port = NativeBridge.nativeStart(nativeHandle, requestedPort)
        if (port < 0) {
            log("Failed to start on port $requestedPort")
            _failStart(ticket, "port_bind_failed:$requestedPort")
            return
        }

        // register mdns services
        val raopTxt = NativeBridge.nativeGetRaopTxtRecords(nativeHandle) ?: emptyMap()
        val airplayTxt = NativeBridge.nativeGetAirplayTxtRecords(nativeHandle) ?: emptyMap()
        val raopName = NativeBridge.nativeGetRaopServiceName(nativeHandle) ?: "AirPlay"
        val resolvedName = NativeBridge.nativeGetServerName(nativeHandle) ?: effectiveName

        nsdManager?.registerRaop(raopName, port, raopTxt)
        nsdManager?.registerAirplay(resolvedName, port, airplayTxt)

        // Transient pairing is available only when the receiver permits PIN-free access.
        if (!requirePin && android.os.Build.VERSION.SDK_INT >= 28) {
            runCatching {
                val musicName = "$resolvedName Music"
                val musicId = musicDeviceId(hwAddr)
                lateinit var receiver: MusicReceiver
                receiver = MusicReceiver(
                    musicName,
                    musicId,
                    {
                        AndroidMusicSink(
                            allowOutput = { musicReceiver === receiver && mediaCoordinator.canAcceptSecondaryData() },
                            onFirstAudio = { onMusicReceiverFirstAudio(receiver) },
                            onAudioPacket = { onMusicReceiverAudioPacket(receiver) }
                        )
                    },
                    ::log,
                    onSessionEnded = { onMusicReceiverSessionEnded(receiver) },
                    onMetadata = { onMusicReceiverMetadata(receiver, it) },
                    onCoverArt = { onMusicReceiverCoverArt(receiver, it) },
                    onProgress = { start, curr, end -> onMusicReceiverProgress(receiver, start, curr, end) },
                    onDacpId = { dacpId, activeRemote -> onMusicReceiverDacpId(receiver, dacpId, activeRemote) }
                )
                musicReceiver = receiver
                receiver.start()
                log("AirPlay 2 music listening on port ${receiver.port}")
                nsdManager?.registerAirplay(musicName, receiver.port, receiver.records)
            }.onFailure {
                musicReceiver?.close()
                musicReceiver = null
                log("AirPlay 2 music unavailable: ${it.javaClass.simpleName}")
            }
        }
        main.post {
            if (ticket != generation) return@post
            _serverState.value = ServerState.RUNNING
            if (_diagnosticsStage.value == DiagnosticsStage.STOPPED) {
                _diagnosticsStage.value = DiagnosticsStage.ADVERTISING
                _diagnosticsDetail.value = "port $port"
            }
            log("Server started on port $port")
        }
    }

    private fun _failStart(ticket: Long, reason: String) {
        if (nativeHandle != 0L) {
            NativeBridge.nativeDestroy(nativeHandle)
            nativeHandle = 0L
        }
        nsdManager?.release()
        nsdManager = null
        startError(ticket, reason)
    }

    private fun startError(ticket: Long, reason: String) {
        main.post {
            if (ticket != generation) return@post
            requested = false
            _serverState.value = ServerState.ERROR
            _diagnosticsStage.value = DiagnosticsStage.ERROR_NETWORK
            _diagnosticsDetail.value = reason
        }
    }

    fun stopServer() {
        if (!requested && _serverState.value == ServerState.STOPPED) return
        requested = false
        ++generation
        _serverState.value = ServerState.STOPPED
        _diagnosticsStage.value = DiagnosticsStage.STOPPED
        _diagnosticsDetail.value = ""
        mediaSession?.isActive = false
        hlsVideoPlayer.stop()
        receiverWorker.execute {
            _teardownSession()
            log("Server stopped")
        }
    }

    fun restartServer() {
        val name = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
            .getString(Prefs.SERVER_NAME, Prefs.DEF_SERVER_NAME) ?: Prefs.DEF_SERVER_NAME
        stopServer()
        startServer(name)
    }

    /** Release native + nsd + renderers + per-session state. Does NOT touch service lifecycle. */
    private fun _teardownSession() {
        expiryHandler.removeCallbacksAndMessages(null)
        musicReceiver?.close()
        musicReceiver = null
        if (nativeHandle != 0L) {
            NativeBridge.nativeStop(nativeHandle)
            NativeBridge.nativeDestroy(nativeHandle)
            nativeHandle = 0L
        }
        nsdManager?.release()
        nsdManager = null
        resetMirror()
        directFrameSeen = false
        audioRenderer.release()
        hlsVideoPlayer.release()
        clearPhoto()
        clearPin()
        mediaCoordinator.resetAll()
        _audioOnly.value = false
        _videoCasting.value = false
        _trackInfo.value = TrackInfo()
        dacpController?.clear()
        _resetAudioPlayback()
        _connectionCount.value = 0
    }

    fun setVideoSurface(surface: Surface?) {
        videoRenderer.setSurface(surface)
    }

    /** Read HLS video prefs (proxy + max resolution) into the player; effective next cast session. */
    fun applyHlsPrefs() {
        val prefs = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
        hlsVideoPlayer.proxyConfig = if (prefs.getBoolean(Prefs.PROXY_ENABLED, Prefs.DEF_PROXY_ENABLED)) {
            ProxyConfig(
                socks = (prefs.getString(Prefs.PROXY_TYPE, Prefs.DEF_PROXY_TYPE) ?: Prefs.DEF_PROXY_TYPE) == "socks",
                host = prefs.getString(Prefs.PROXY_HOST, Prefs.DEF_PROXY_HOST) ?: "",
                port = prefs.getInt(Prefs.PROXY_PORT, Prefs.DEF_PROXY_PORT)
            )
        } else null
        hlsVideoPlayer.maxVideoHeight = when (prefs.getString(Prefs.MAX_CAST_RESOLUTION, Prefs.DEF_MAX_CAST_RESOLUTION)) {
            "1080" -> 1080
            "1440" -> 1440
            "2160" -> 2160
            else -> Int.MAX_VALUE // auto / unlimited
        }
    }

    override fun onDestroy() {
        stopServer()
        expiryHandler.removeCallbacksAndMessages(null)
        receiverWorker.execute {
            dacpController?.release()
            dacpController = null
            main.post {
                mediaSession?.release()
                mediaSession = null
            }
        }
        super.onDestroy()
    }

    // RaopCallbackHandler (called from native threads)

    override fun onVideoData(data: ByteArray, ntpTimeNs: Long, isH265: Boolean) {
        if (_connectionCount.value == 0 || mediaCoordinator.isOwner(MediaOwner.MAIN_VIDEO)) return
        if (!mirrorInputSeen) {
            mirrorInputSeen = true
            log("First mirror packet: h265=$isH265 bytes=${data.size}")
        }
        if (mediaCoordinator.needsMirrorTakeover()) {
            mediaCoordinator.onMirrorFrame()
        }
        videoRenderer.feedFrame(data, ntpTimeNs, isH265)
    }

    override fun onAudioData(data: ByteArray, ct: Int, ntpTimeNs: Long, seqNum: Int) {
        if (!mediaCoordinator.isMainAudioOwner()) return
        val now = SystemClock.elapsedRealtime()
        val changed = playbackTracker.onAudioPacket(now)
        if (changed) {
            _syncPlaybackFlows(now)
            _updatePlaybackState()
            expiryHandler.post { _scheduleAudioWatchdog() }
        }
        audioRenderer.feedAudio(data, ct, ntpTimeNs)
    }

    fun audioStreamRecentlyActive(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (playbackTracker.refresh(now)) {
            _syncPlaybackFlows(now)
            _updatePlaybackState()
        }
        return playbackTracker.isAudioActive(now)
    }

    private fun onMusicReceiverFirstAudio(receiver: MusicReceiver) {
        if (musicReceiver !== receiver) return
        log("AirPlay 2 first audio output")
        mediaCoordinator.onSecondaryFirstAudio()
    }

    private fun onMusicReceiverAudioPacket(receiver: MusicReceiver) {
        if (musicReceiver !== receiver || !mediaCoordinator.canAcceptSecondaryData()) return
        val now = SystemClock.elapsedRealtime()
        val changed = playbackTracker.onAudioPacket(now)
        if (changed) {
            _syncPlaybackFlows(now)
            if (mediaSession?.isActive != true) {
                mediaSession?.isActive = true
            }
            _updatePlaybackState()
            expiryHandler.post { _scheduleAudioWatchdog() }
        }
    }

    private fun onMusicReceiverMetadata(receiver: MusicReceiver, data: ByteArray) {
        if (musicReceiver !== receiver || !mediaCoordinator.canAcceptSecondaryData()) return
        applyMetadata(data)
    }

    private fun onMusicReceiverCoverArt(receiver: MusicReceiver, data: ByteArray) {
        if (musicReceiver !== receiver || !mediaCoordinator.canAcceptSecondaryData()) return
        applyCoverArt(data)
    }

    private fun onMusicReceiverProgress(receiver: MusicReceiver, start: Long, curr: Long, end: Long) {
        if (musicReceiver !== receiver || !mediaCoordinator.canAcceptSecondaryData()) return
        applyProgress(start, curr, end)
    }

    private fun onMusicReceiverDacpId(receiver: MusicReceiver, dacpId: String, activeRemote: String) {
        if (musicReceiver !== receiver || !mediaCoordinator.canAcceptSecondaryData()) return
        applyDacpId(dacpId, activeRemote)
    }

    private fun onMusicReceiverSessionEnded(receiver: MusicReceiver) {
        if (musicReceiver !== receiver) return
        if (!mediaCoordinator.onSecondarySessionEnded()) return
        expiryHandler.post {
            if (musicReceiver !== receiver) return@post
            mediaCoordinator.finishSecondarySessionEnded(_serverState.value == ServerState.RUNNING)
        }
    }

    override fun onAudioFlush() {
        if (mediaCoordinator.isMainAudioOwner()) audioRenderer.flush()
    }

    override fun onAudioFormat(ct: Int, spf: Int, usingScreen: Boolean) {
        if (mediaCoordinator.isOwner(MediaOwner.MAIN_VIDEO)) return
        if (!usingScreen && mediaCoordinator.isOwner(MediaOwner.MAIN_MIRROR)) resetMirror()
        mediaCoordinator.onAudioFormat(usingScreen)
        log("Audio format: ct=$ct spf=$spf screen=$usingScreen")
    }

    override fun onVideoSize(srcW: Float, srcH: Float, w: Float, h: Float) {
        if (mediaCoordinator.isOwner(MediaOwner.MAIN_VIDEO)) return
        mediaCoordinator.onVideoSize(w.toInt(), h.toInt())
        if (w > 0 && h > 0) {
            _videoAspect.value = w / h
            _videoResolution.value = "${w.toInt()}x${h.toInt()}"
            videoRenderer.setResolution(w.toInt(), h.toInt())
        }
        log("Video size: ${srcW}x${srcH} -> ${w}x${h}")
    }

    override fun onVolumeChange(volume: Float) {
        audioRenderer.setVolume(volume)
    }

    override fun onConnectionInit() {
        _connectionCount.value++
        mediaCoordinator.onConnectionInit()
        log("Client connected (${_connectionCount.value})")
    }

    override fun onConnectionDestroy() {
        _connectionCount.value = (_connectionCount.value - 1).coerceAtLeast(0)
        if (_connectionCount.value == 0) {
            resetMirror()
            // HTTP clients may close between slides or immediately after POST /play.
            // Stop the cast on explicit /stop, not on the control socket's EOF.
            expiryHandler.removeCallbacks(expirePhotos)
            expiryHandler.postDelayed(expirePhotos, 120_000L)
        }
        mediaCoordinator.onConnectionDestroy(_serverState.value == ServerState.RUNNING)
        log("Client disconnected (${_connectionCount.value})")
    }

    override fun onConnectionReset(reason: Int) {
        mediaCoordinator.onConnectionReset(reason)
        log("Connection reset: $reason")
    }

    override fun onDisplayPin(pin: String) {
        // a new pin is the sync point with the client prompt: show every new value immediately
        _diagnosticsStage.value = DiagnosticsStage.CONNECTING_AUTH
        _diagnosticsDetail.value = "pin"
        if (_lastPin == pin) return
        _lastPin = pin
        pinCallback?.invoke(pin)
    }

    override fun onMetadata(data: ByteArray) {
        if (!mediaCoordinator.canAcceptMainMetadata()) return
        applyMetadata(data)
    }

    @Synchronized
    private fun applyMetadata(data: ByteArray) {
        val map = DmapParser.parse(data)
        val prev = _trackInfo.value
        val info = prev.withMetadata(map, boundary)
        if (info === prev) return
        val advance = info.sequence != prev.sequence
        _trackInfo.value = info
        if (advance) log("Track transition: metadata")
        val now = SystemClock.elapsedRealtime()
        playbackTracker.onTrackMetadata(info.durationMs, advance, now)
        _syncPlaybackFlows(now)
        if (advance) _updatePlaybackState()
        _updateMediaMetadata()
        log("Track: ${info.artist} - ${info.title}")
    }

    override fun onCoverArt(data: ByteArray) {
        if (!mediaCoordinator.canAcceptMainMetadata()) return
        applyCoverArt(data)
    }

    @Synchronized
    private fun applyCoverArt(data: ByteArray) {
        if (data.isEmpty()) {
            _trackInfo.value = _trackInfo.value.copy(coverArt = null)
            return
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(data, 0, data.size, opts) ?: return
        _trackInfo.value = _trackInfo.value.copy(coverArt = bmp)
        _updateMediaMetadata()
    }

    override fun onProgress(start: Long, curr: Long, end: Long) {
        if (!mediaCoordinator.canAcceptMainMetadata()) return
        applyProgress(start, curr, end)
    }

    @Synchronized
    private fun applyProgress(start: Long, curr: Long, end: Long) {
        val rate = 44100.0
        val posMs = ((curr - start) / rate * 1000).toLong().coerceAtLeast(0)
        val durMs = ((end - start) / rate * 1000).toLong().coerceAtLeast(0)
        val now = SystemClock.elapsedRealtime()
        if (boundary.onProgress(start, posMs, durMs, playbackTracker.currentPositionMs(now), playbackTracker.durationMs)) {
            val prev = _trackInfo.value
            _trackInfo.value = prev.advanceTimeline()
            log("Track transition: progress positionMs=$posMs")
        }
        val changed = playbackTracker.onProgress(posMs, durMs, now)
        _syncPlaybackFlows(now)
        _updatePlaybackState()
        if (changed && playbackTracker.isPlaying) {
            expiryHandler.post { _scheduleAudioWatchdog() }
        } else if (changed) {
            expiryHandler.post { expiryHandler.removeCallbacks(audioWatchdog) }
        }
    }

    override fun onDacpId(dacpId: String, activeRemote: String) {
        if (!mediaCoordinator.canAcceptMainMetadata()) return
        applyDacpId(dacpId, activeRemote)
    }

    private fun applyDacpId(dacpId: String, activeRemote: String) {
        dacpController?.update(dacpId, activeRemote)
        log("DACP: $dacpId")
    }

    // AirPlay video (HLS) callbacks — fired from native http threads, marshalled by HlsVideoPlayer

    override fun onVideoPlay(location: String, startPosition: Float) {
        val safeUrl = HlsVideoPlayer.sanitizeVideoUrl(location)
        if (safeUrl == null) {
            log("Rejected unsafe/invalid video URL")
            _diagnosticsStage.value = DiagnosticsStage.ERROR_CODEC
            _diagnosticsDetail.value = "invalid_url"
            return
        }
        val detail = if (HlsVideoPlayer.isHlsUrl(safeUrl)) "hls" else "video"
        directFrameSeen = false
        mediaCoordinator.onVideoPlay(detail)
        resetMirror()
        hlsVideoPlayer.play(safeUrl, startPosition)
    }

    override fun onVideoScrub(position: Float) {
        hlsVideoPlayer.scrub(position)
    }

    override fun onVideoRate(rate: Float) {
        hlsVideoPlayer.setRate(rate)
    }

    override fun onVideoStop() {
        hlsVideoPlayer.stop()
        mediaCoordinator.onVideoStop()
    }

    override fun onPhoto(data: ByteArray, assetKey: String, action: String, transition: String) {
        when {
            action.equals("cacheOnly", ignoreCase = true) -> {
                val bmp = decodeBoundedPhoto(data) ?: return
                if (assetKey.isNotEmpty()) synchronized(photoCache) { photoCache[assetKey] = bmp }
            }
            action.equals("displayCached", ignoreCase = true) -> {
                val cached = if (assetKey.isNotEmpty()) synchronized(photoCache) { photoCache[assetKey] } else null
                if (cached != null) {
                    showPhoto(cached)
                } else {
                    log("Photo cache miss")
                }
            }
            else -> {
                val bmp = decodeBoundedPhoto(data) ?: return
                if (assetKey.isNotEmpty()) synchronized(photoCache) { photoCache[assetKey] = bmp }
                showPhoto(bmp)
            }
        }
    }

    private fun decodeBoundedPhoto(data: ByteArray): Bitmap? {
        if (data.isEmpty()) return null
        if (data.size > MAX_PHOTO_BYTES) {
            log("Photo rejected: payload too large (${data.size} bytes)")
            return null
        }
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, boundsOpts)
        val outW = boundsOpts.outWidth
        val outH = boundsOpts.outHeight
        if (outW <= 0 || outH <= 0) return null

        val dm = resources.displayMetrics
        val maxW = dm.widthPixels.coerceIn(1080, MAX_PHOTO_DIM)
        val maxH = dm.heightPixels.coerceIn(1080, MAX_PHOTO_DIM)
        var sample = 1
        while ((outW / sample) > maxW || (outH / sample) > maxH) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return try {
            BitmapFactory.decodeByteArray(data, 0, data.size, decodeOpts)
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "OOM decoding photo (${outW}x${outH}, sample=$sample)", e)
            null
        }
    }

    private fun showPhoto(bmp: Bitmap) {
        mediaCoordinator.onPhotoShown(bmp.width, bmp.height)
        resetMirror()
        _photo.value = bmp
        log("Photo displayed (${bmp.width}x${bmp.height})")
    }

    private fun clearPhoto() {
        clearPhotoInternal()
        mediaCoordinator.onPhotoCleared()
    }

    private fun clearPhotoInternal() {
        expiryHandler.removeCallbacks(expirePhotos)
        if (_photo.value != null) _photo.value = null
        synchronized(photoCache) { photoCache.clear() }
    }

    override fun onVideoPlaybackInfo(): DoubleArray = hlsVideoPlayer.playbackInfo()

    override fun onVideoPlaylistRemove(): Float = hlsVideoPlayer.playlistRemovePosition()

    override fun onAudioOnly(audioOnly: Boolean) {
        // Native mirror shutdown also fires after the last client has disconnected.
        if (audioOnly && _connectionCount.value == 0) return
        mediaCoordinator.onExternalAudioOnly(audioOnly)
    }

    private fun applyAudioOnly(audioOnly: Boolean) {
        val prev = _audioOnly.value
        _audioOnly.value = audioOnly
        if (audioOnly && !prev) {
            mediaSession?.isActive = true
            modeCallback?.invoke(true)
            log("Audio mode")
        } else if (!audioOnly && prev) {
            _trackInfo.value = TrackInfo()
            _resetAudioPlayback()
            modeCallback?.invoke(false)
            log("Mirror mode")
        }
    }

    private fun _updateMediaMetadata() {
        val info = _trackInfo.value
        val builder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, info.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, info.artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, info.album)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, _durationMs.value)
        info.coverArt?.let { builder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it) }
        mediaSession?.setMetadata(builder.build())
    }

    fun play() {
        val now = SystemClock.elapsedRealtime()
        if (playbackTracker.setPlayingExplicit(true, now)) {
            _syncPlaybackFlows(now)
            _updatePlaybackState()
            _scheduleAudioWatchdog()
            dacpController?.play()
        }
    }

    fun pause() {
        val now = SystemClock.elapsedRealtime()
        if (playbackTracker.setPlayingExplicit(false, now)) {
            expiryHandler.removeCallbacks(audioWatchdog)
            _syncPlaybackFlows(now)
            _updatePlaybackState()
            dacpController?.pause()
        }
    }

    fun togglePlayPause() {
        val now = SystemClock.elapsedRealtime()
        playbackTracker.refresh(now)
        val nowPlaying = !playbackTracker.isPlaying
        if (playbackTracker.setPlayingExplicit(nowPlaying, now)) {
            _syncPlaybackFlows(now)
            _updatePlaybackState()
            if (nowPlaying) _scheduleAudioWatchdog() else expiryHandler.removeCallbacks(audioWatchdog)
            if (nowPlaying) dacpController?.play() else dacpController?.pause()
        }
    }

    private fun _syncPlaybackFlows(nowMs: Long) {
        _positionMs.value = playbackTracker.currentPositionMs(nowMs)
        _playing.value = playbackTracker.isPlaying
        _durationMs.value = playbackTracker.durationMs
    }

    private fun _scheduleAudioWatchdog() {
        expiryHandler.removeCallbacks(audioWatchdog)
        if (playbackTracker.isPlaying) {
            expiryHandler.postDelayed(audioWatchdog, AUDIO_WATCHDOG_MS)
        }
    }

    @Synchronized
    private fun _resetAudioPlayback() {
        expiryHandler.removeCallbacks(audioWatchdog)
        boundary.reset()
        playbackTracker.reset()
        _playing.value = false
        _positionMs.value = 0L
        _durationMs.value = 0L
        mediaSession?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_NONE, 0L, 0f)
                .build()
        )
        mediaSession?.isActive = false
    }

    private fun _updatePlaybackState() {
        val now = SystemClock.elapsedRealtime()
        val current = playbackTracker.currentPositionMs(now)
        val isPlaying = playbackTracker.isPlaying
        val pbState = if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        val speed = if (isPlaying) 1f else 0f
        val state = PlaybackStateCompat.Builder()
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                    PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
            )
            .setState(pbState, current, speed, now)
            .build()
        mediaSession?.setPlaybackState(state)
    }

    private fun clearPin() {
        _lastPin = null
        pinCallback?.invoke(null)
    }

    fun collectDebugInfo() = DebugInfo(
        videoCodec = videoRenderer.codecName,
        videoRes = _videoResolution.value,
        videoFps = videoRenderer.fps,
        videoBitrate = videoRenderer.bitrateBps,
        videoFrames = videoRenderer.frameCount,
        droppedFrames = videoRenderer.droppedFrames,
        framePacingJitterUs = videoRenderer.framePacingJitterUs,
        audioCodec = audioRenderer.codecLabel,
        audioVolume = (audioRenderer.volume * 100).toInt(),
        connections = _connectionCount.value,
    )

    // helpers

    private fun musicDeviceId(hwAddr: ByteArray): String {
        // Use a separate locally administered unicast ID for the music service.
        val bytes = hwAddr.copyOf()
        bytes[0] = ((bytes[0].toInt() or 0x02) and 0xFE).toByte()
        bytes[5] = (bytes[5].toInt() xor 0x01).toByte()
        return bytes.joinToString(":") { "%02X".format(it) }
    }

    private fun getHwAddr(): ByteArray {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            for (iface in interfaces) {
                if (iface.name.startsWith("wlan") || iface.name.startsWith("eth")) {
                    val mac = iface.hardwareAddress
                    if (mac != null && mac.size == 6) return mac
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get hardware address", e)
        }
        // fallback: random-ish address
        return byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte())
    }

    enum class DiagnosticsStage {
        STOPPED,
        ADVERTISING,
        CONNECTING_AUTH,
        MEDIA_ARRIVAL,
        RENDERING,
        DISCONNECTED,
        ERROR_NETWORK,
        ERROR_CODEC
    }

    enum class ServerState {
        STOPPED,
        STARTING,
        RUNNING,
        ERROR
    }

    companion object {
        private val main by lazy { Handler(Looper.getMainLooper()) }
        private val receiverWorker = java.util.concurrent.Executors.newSingleThreadExecutor {
            Thread(it, "iScreen-receiver")
        }
        private const val TAG = "AirPlayService"
        private const val MAX_PHOTO_BYTES = 32 * 1024 * 1024
        private const val MAX_PHOTO_DIM = 2048
        private const val MAX_PHOTO_CACHE_COUNT = 4
        private const val MAX_PHOTO_CACHE_BYTES = 64L * 1024 * 1024
        private const val AUDIO_WATCHDOG_MS = 200L
    }
}

internal enum class MediaOwner {
    NONE,
    SECONDARY_MUSIC,
    MAIN_MUSIC,
    MAIN_MIRROR,
    MAIN_PHOTO,
    MAIN_VIDEO,
}

/**
 * Coordinates exclusive media ownership across main AirPlay/RAOP (music, mirroring, photo, HLS)
 * and secondary AirPlay 2 music, preventing audio overlap, stale callback takeover, and
 * transient-connection resets.
 */
internal class MediaOwnershipCoordinator(
    private val stopSecondaryMusic: () -> Unit,
    private val flushMainAudio: () -> Unit,
    private val stopHlsVideo: () -> Unit,
    private val clearPhoto: () -> Unit,
    private val clearPin: () -> Unit,
    private val setAudioOnly: (Boolean) -> Unit,
    private val resetMainAudioSession: () -> Unit,
    private val setDiagnostics: (AirPlayService.DiagnosticsStage, String) -> Unit,
) {
    @Volatile
    var owner: MediaOwner = MediaOwner.NONE
        private set

    @Volatile
    var audioOnly: Boolean = false
        private set

    @Volatile
    var photoActive: Boolean = false
        private set

    private var connectionCount: Int = 0
    private var videoCasting: Boolean = false
    private var secondaryActive: Boolean = false

    fun isOwner(target: MediaOwner): Boolean = owner == target

    fun isMainAudioOwner(): Boolean =
        owner == MediaOwner.MAIN_MUSIC || owner == MediaOwner.MAIN_MIRROR

    fun needsMirrorTakeover(): Boolean =
        owner != MediaOwner.MAIN_MIRROR || audioOnly || photoActive

    @Synchronized
    fun canAcceptMainAudioData(): Boolean =
        owner == MediaOwner.MAIN_MUSIC || owner == MediaOwner.MAIN_MIRROR || owner == MediaOwner.NONE

    @Synchronized
    fun canAcceptMainMetadata(): Boolean =
        owner == MediaOwner.MAIN_MUSIC || owner == MediaOwner.MAIN_MIRROR || owner == MediaOwner.NONE

    @Synchronized
    fun canAcceptSecondaryData(): Boolean =
        owner == MediaOwner.SECONDARY_MUSIC ||
            (owner == MediaOwner.NONE && connectionCount == 0 && !videoCasting && !photoActive)

    @Synchronized
    fun onConnectionInit() {
        connectionCount++
        if (owner == MediaOwner.NONE && !photoActive && !videoCasting) {
            setDiagnostics(AirPlayService.DiagnosticsStage.CONNECTING_AUTH, "clients=$connectionCount")
        }
    }

    @Synchronized
    fun onConnectionDestroy(serverRunning: Boolean) {
        connectionCount = (connectionCount - 1).coerceAtLeast(0)
        if (connectionCount > 0) return

        when (owner) {
            MediaOwner.MAIN_MUSIC, MediaOwner.MAIN_MIRROR -> {
                flushMainAudio()
                clearAudioOnlyIfNeeded()
                resetMainAudioSession()
                owner = MediaOwner.NONE
                if (serverRunning && !photoActive && !videoCasting) {
                    setDiagnostics(AirPlayService.DiagnosticsStage.DISCONNECTED, "listening")
                }
            }
            MediaOwner.NONE -> {
                if (serverRunning && !photoActive && !videoCasting) {
                    setDiagnostics(AirPlayService.DiagnosticsStage.DISCONNECTED, "listening")
                }
            }
            MediaOwner.SECONDARY_MUSIC, MediaOwner.MAIN_PHOTO, MediaOwner.MAIN_VIDEO -> {
                // Transient main-socket disconnects must not tear down active secondary music, photo, or HLS cast.
            }
        }
    }

    @Synchronized
    fun onConnectionReset(reason: Int) {
        if (owner == MediaOwner.NONE ||
            (connectionCount == 0 && (owner == MediaOwner.MAIN_MUSIC || owner == MediaOwner.MAIN_MIRROR))
        ) {
            setDiagnostics(AirPlayService.DiagnosticsStage.DISCONNECTED, "reset:$reason")
        }
    }

    @Synchronized
    fun onAudioFormat(usingScreen: Boolean) {
        if (owner == MediaOwner.MAIN_VIDEO) return
        clearPin()
        stopSecondaryIfActive()
        if (videoCasting || owner == MediaOwner.MAIN_VIDEO) stopHlsVideo()
        clearPhotoIfActive()

        if (usingScreen) {
            if (owner == MediaOwner.MAIN_MUSIC) {
                flushMainAudio()
            }
            owner = MediaOwner.MAIN_MIRROR
            clearAudioOnlyIfNeeded()
            setDiagnostics(AirPlayService.DiagnosticsStage.MEDIA_ARRIVAL, "mirror-audio")
        } else {
            if (owner == MediaOwner.MAIN_MIRROR) {
                flushMainAudio()
            }
            owner = MediaOwner.MAIN_MUSIC
            if (!audioOnly) {
                audioOnly = true
                setAudioOnly(true)
            }
            setDiagnostics(AirPlayService.DiagnosticsStage.MEDIA_ARRIVAL, "audio")
        }
    }

    @Synchronized
    fun onVideoSize(w: Int, h: Int) {
        if (owner == MediaOwner.MAIN_VIDEO) return
        promoteToMirror()
        setDiagnostics(AirPlayService.DiagnosticsStage.MEDIA_ARRIVAL, "${w}x${h}")
    }

    @Synchronized
    fun onMirrorFrame() {
        if (owner == MediaOwner.MAIN_VIDEO) return
        promoteToMirror()
    }

    @Synchronized
    fun onFirstMirrorFrameRendered() {
        if (owner != MediaOwner.MAIN_MIRROR) return
        clearAudioOnlyIfNeeded()
        setDiagnostics(AirPlayService.DiagnosticsStage.RENDERING, "video")
    }

    @Synchronized
    fun onPhotoShown(w: Int, h: Int) {
        clearPin()
        stopSecondaryIfActive()
        if (videoCasting || owner == MediaOwner.MAIN_VIDEO) stopHlsVideo()
        if (owner == MediaOwner.MAIN_MUSIC || owner == MediaOwner.MAIN_MIRROR) {
            flushMainAudio()
        }
        clearAudioOnlyIfNeeded()
        owner = MediaOwner.MAIN_PHOTO
        photoActive = true
        setDiagnostics(AirPlayService.DiagnosticsStage.RENDERING, "photo ${w}x${h}")
    }

    @Synchronized
    fun onPhotoCleared() {
        photoActive = false
        if (owner == MediaOwner.MAIN_PHOTO) {
            owner = MediaOwner.NONE
        }
    }

    @Synchronized
    fun onVideoPlay(detail: String) {
        clearPin()
        stopSecondaryIfActive()
        clearPhotoIfActive()
        if (owner == MediaOwner.MAIN_MUSIC || owner == MediaOwner.MAIN_MIRROR) {
            flushMainAudio()
        }
        clearAudioOnlyIfNeeded()
        owner = MediaOwner.MAIN_VIDEO
        setDiagnostics(AirPlayService.DiagnosticsStage.MEDIA_ARRIVAL, detail)
    }

    @Synchronized
    fun onVideoStop() {
        clearPhotoIfActive()
        if (owner == MediaOwner.MAIN_VIDEO) {
            owner = MediaOwner.NONE
        }
    }

    @Synchronized
    fun onHlsActiveChanged(active: Boolean) {
        videoCasting = active
        if (active && owner == MediaOwner.MAIN_VIDEO) {
            clearAudioOnlyIfNeeded()
        } else if (!active && owner == MediaOwner.MAIN_VIDEO) {
            owner = MediaOwner.NONE
        }
    }

    @Synchronized
    fun onSecondaryFirstAudio(): Boolean {
        if (!canAcceptSecondaryData()) return false
        owner = MediaOwner.SECONDARY_MUSIC
        secondaryActive = true
        clearPhotoIfActive()
        if (!audioOnly) {
            audioOnly = true
            setAudioOnly(true)
        }
        return true
    }

    @Synchronized
    fun onSecondarySessionEnded(): Boolean {
        secondaryActive = false
        return owner == MediaOwner.SECONDARY_MUSIC
    }

    @Synchronized
    fun finishSecondarySessionEnded(serverRunning: Boolean) {
        if (secondaryActive || owner != MediaOwner.SECONDARY_MUSIC) return
        owner = MediaOwner.NONE
        if (audioOnly) {
            audioOnly = false
            setAudioOnly(false)
        } else {
            resetMainAudioSession()
        }
        if (serverRunning && !photoActive && !videoCasting && connectionCount == 0) {
            setDiagnostics(AirPlayService.DiagnosticsStage.DISCONNECTED, "listening")
        }
    }

    @Synchronized
    fun onExternalAudioOnly(requested: Boolean) {
        if (requested) {
            if (owner == MediaOwner.MAIN_MIRROR || owner == MediaOwner.MAIN_PHOTO || owner == MediaOwner.MAIN_VIDEO) {
                return
            }
            stopSecondaryIfActive()
            clearPhotoIfActive()
            owner = MediaOwner.MAIN_MUSIC
            if (!audioOnly) {
                audioOnly = true
                setAudioOnly(true)
            }
        } else {
            if (owner == MediaOwner.SECONDARY_MUSIC || owner == MediaOwner.MAIN_PHOTO || owner == MediaOwner.MAIN_VIDEO) {
                return
            }
            clearAudioOnlyIfNeeded()
            if (owner == MediaOwner.MAIN_MUSIC) {
                flushMainAudio()
                owner = if (connectionCount > 0) MediaOwner.MAIN_MIRROR else MediaOwner.NONE
            }
        }
    }

    @Synchronized
    fun resetAll() {
        owner = MediaOwner.NONE
        connectionCount = 0
        audioOnly = false
        videoCasting = false
        photoActive = false
        secondaryActive = false
    }

    private fun promoteToMirror() {
        clearPin()
        stopSecondaryIfActive()
        if (videoCasting || owner == MediaOwner.MAIN_VIDEO) stopHlsVideo()
        clearPhotoIfActive()
        if (owner == MediaOwner.MAIN_MUSIC) {
            flushMainAudio()
        }
        owner = MediaOwner.MAIN_MIRROR
        clearAudioOnlyIfNeeded()
    }

    private fun stopSecondaryIfActive() {
        if (secondaryActive || owner == MediaOwner.SECONDARY_MUSIC) {
            secondaryActive = false
            stopSecondaryMusic()
        }
    }

    private fun clearPhotoIfActive() {
        if (photoActive) {
            photoActive = false
            clearPhoto()
        }
    }

    private fun clearAudioOnlyIfNeeded() {
        if (audioOnly) {
            audioOnly = false
            setAudioOnly(false)
        }
    }
}
