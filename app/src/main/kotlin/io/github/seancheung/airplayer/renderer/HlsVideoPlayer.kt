package io.github.seancheung.airplayer.renderer

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.atomic.AtomicLong

/** Proxy used for cast-video network fetches (segments/playlists), bypassing loopback and approved local sender. */
data class ProxyConfig(val socks: Boolean, val host: String, val port: Int) {
    val valid: Boolean get() = port in 1..65535 && OutboundMediaPolicy.validateProxyHost(host)
}

/**
 * ExoPlayer wrapper that plays the local HLS URL the native AirPlay-video stack hands us
 * (http://localhost:<port>/master.m3u8). The native httpd proxies the real media chunks from
 * the iOS device over the /reverse channel, so ExoPlayer only ever talks to localhost.
 *
 * Threading: ExoPlayer is single-threaded — it is created on and only ever touched from the
 * main thread. on_video_play/scrub/rate/stop arrive on native http threads and are marshalled
 * onto the main thread. The /playback-info answer is synchronous on a native thread, so it must
 * never call into ExoPlayer; instead a 250ms main-thread poller copies the player state into
 * volatile fields that [playbackInfo] reads lock-free.
 *
 * Rendering: the UI binds [playerFlow]'s ExoPlayer to a media3 PlayerView, which owns the
 * SurfaceView and handles aspect-ratio letterboxing. The player instance lives for one cast
 * session and is recreated on the next [play].
 */
class HlsVideoPlayer(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var appliedProxyConfig: ProxyConfig? = null
    private var appliedPolicy: OutboundSessionPolicy? = null
    private var notifyingActive = false
    private val commandSeq = AtomicLong(0L)

    private val _playerFlow = MutableStateFlow<ExoPlayer?>(null)
    /** Current ExoPlayer for PlayerView binding; null when no session is active. Main thread. */
    val playerFlow: StateFlow<ExoPlayer?> = _playerFlow.asStateFlow()

    // Thread-safe snapshot consumed by the synchronous /playback-info callback.
    @Volatile private var durationSec = 0.0
    @Volatile private var positionSec = -1.0   // -1 => not ready yet
    @Volatile private var rate = 0f
    @Volatile private var ready = false
    @Volatile private var bufferEmpty = true
    @Volatile private var bufferFull = false
    @Volatile private var likelyKeepUp = false
    @Volatile private var seekDurationSec = 0.0
    @Volatile private var finished = false
    @Volatile var isCurrentMediaHls = true
        private set
    @Volatile var active = false
        private set

    /** Optional proxy for video fetches; applied when the player is (re)built on next play. */
    @Volatile var proxyConfig: ProxyConfig? = null

    /** Max video height to select (1080/1440/2160); Int.MAX_VALUE = unlimited (auto). */
    @Volatile var maxVideoHeight: Int = 1080

    /** Fired on the main thread when a session starts (true) or ends (false). */
    var onActiveChanged: ((Boolean) -> Unit)? = null
    var onRenderedFirstFrame: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var logCallback: ((String) -> Unit)? = null

    private fun log(msg: String) = logCallback?.invoke(msg)

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_ENDED -> { finished = true; log("Video ended"); finishAfterStatusPoll() }
                Player.STATE_READY -> { ready = true; finished = false }
                Player.STATE_BUFFERING -> { ready = false }
            }
            snapshot()
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) = snapshot()
        override fun onRenderedFirstFrame() {
            onRenderedFirstFrame?.invoke()
        }
        override fun onPlayerError(error: PlaybackException) {
            log("HLS video error: ${error.errorCodeName}")
            onError?.invoke(error.errorCodeName)
            finished = true
            finishAfterStatusPoll()
            snapshot()
        }
    }

    private fun finishAfterStatusPoll() {
        val seq = commandSeq.get()
        main.postDelayed({
            if (finished && commandSeq.get() == seq) stop()
        }, 5000)
    }

    private val poller = object : Runnable {
        override fun run() {
            snapshot()
            if (active) main.postDelayed(this, 250)
        }
    }

    @OptIn(UnstableApi::class)
    private fun ensurePlayer(policy: OutboundSessionPolicy, cfg: ProxyConfig?): ExoPlayer {
        player?.let { existing ->
            if (appliedProxyConfig == cfg && appliedPolicy == policy) return existing
            existing.removeListener(listener)
            existing.stop()
            existing.release()
            player = null
            _playerFlow.value = null
        }

        val client = OutboundMediaPolicy.buildGuardedOkHttpClient(policy = policy, proxyConfig = cfg)
        if (cfg != null) {
            log("HLS video proxy: ${if (cfg.socks) "socks" else "http"} ${cfg.host.trim()}:${cfg.port}")
        }
        val httpFactory = OkHttpDataSource.Factory(client)
        val dsFactory = GuardedHttpDataSource.Factory(httpFactory, policy)
        val p = ExoPlayer.Builder(context, createHardwareFirstRenderersFactory(context))
            .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
            .build()
            .apply { addListener(listener) }
        appliedProxyConfig = cfg
        appliedPolicy = policy
        player = p
        _playerFlow.value = p
        return p
    }

    private fun resetSnapshot() {
        durationSec = 0.0
        positionSec = -1.0
        rate = 0f
        ready = false
        bufferEmpty = true
        bufferFull = false
        likelyKeepUp = false
        seekDurationSec = 0.0
        finished = false
    }

    /** Snapshot player state into the volatile cache. Main thread only. */
    private fun snapshot() {
        val p = player
        if (p == null) {
            positionSec = -1.0
            return
        }
        val durMs = p.duration
        durationSec = if (durMs == C.TIME_UNSET || durMs < 0) 0.0 else durMs / 1000.0
        val state = p.playbackState
        ready = state == Player.STATE_READY || state == Player.STATE_ENDED
        // position stays -1 until the player has a real timeline, so the client keeps showing "loading"
        val hasTimeline = ready && (durationSec > 0.0 || p.isCurrentMediaItemLive)
        positionSec = if (hasTimeline) (p.currentPosition / 1000.0).coerceAtLeast(0.0) else -1.0
        rate = if (p.isPlaying) (p.playbackParameters.speed.takeIf { it > 0f } ?: 1f) else 0f
        bufferEmpty = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
        bufferFull = p.bufferedPercentage >= 100
        likelyKeepUp = state == Player.STATE_READY
        seekDurationSec = if (ready && p.isCurrentMediaItemSeekable && durationSec > 0.0) durationSec else 0.0
    }

    /**
     * Starts playback after enforcing outbound media policy.
     *
     * @param location Video/playlist URL.
     * @param startPositionSec Initial seek offset in seconds.
     * @param internalHlsProxy Must be `true` ONLY when native itself synthesized the exact
     *        reverse-channel loopback HLS URL (`http://localhost:<port>/master.m3u8`).
     *        Defaults to `false`, so arbitrary loopback URLs are rejected even if they match.
     * @param senderIp Exact peer IP literal of the connected AirPlay sender reported by native.
     *        Required to permit direct local HTTP(S) playback to that sender IP only.
     *        Defaults to `null`.
     */
    fun play(
        location: String,
        startPositionSec: Float,
        internalHlsProxy: Boolean = false,
        senderIp: String? = null,
    ) {
        val authorized = OutboundMediaPolicy.authorizeInitialPlay(
            raw = location,
            internalHlsProxy = internalHlsProxy,
            senderIp = senderIp,
        )
        if (authorized == null) {
            log("Rejected unsafe or invalid video URL")
            main.post { onError?.invoke("INVALID_URL") }
            return
        }
        val safeUrl = authorized.url
        val safeStartSec = sanitizeStartPositionSec(startPositionSec)
        val isHls = isHlsUrl(safeUrl)
        val seq = commandSeq.incrementAndGet()
        main.post {
            if (commandSeq.get() != seq) return@post
            val cfgSnapshot = proxyConfig
            if (cfgSnapshot != null && !cfgSnapshot.valid) {
                log("Rejected invalid proxy configuration")
                active = false
                resetSnapshot()
                teardownPlayerOnMain()
                onError?.invoke("INVALID_PROXY")
                return@post
            }
            log("${if (isHls) "HLS" else "Direct"} video play @ ${safeStartSec}s")
            isCurrentMediaHls = isHls
            resetSnapshot()
            main.removeCallbacks(poller)
            val p = ensurePlayer(authorized.policy, cfgSnapshot)
            // Let Media3 choose among supported codecs under the display resolution cap.
            val tp = p.trackSelectionParameters.buildUpon()
            if (maxVideoHeight in 1..4320) tp.setMaxVideoSize(Int.MAX_VALUE, maxVideoHeight)
            else tp.clearVideoSizeConstraints()

            p.trackSelectionParameters = tp.build()

            val mediaItem = MediaItem.Builder()
                .setUri(safeUrl)
                .apply { if (isHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
                .build()
            val startMs = (safeStartSec.toDouble() * 1000.0).toLong().coerceAtLeast(0L)
            if (startMs > 0L) p.setMediaItem(mediaItem, startMs) else p.setMediaItem(mediaItem)
            p.playWhenReady = true
            p.prepare()
            active = true
            main.post(poller)
            if (!notifyingActive) {
                notifyingActive = true
                onActiveChanged?.invoke(true)
            }
        }
    }

    fun scrub(positionSec: Float) {
        val targetMs = sanitizeScrubPositionMs(positionSec) ?: return
        val seq = commandSeq.get()
        main.post {
            if (commandSeq.get() != seq) return@post
            val p = player ?: return@post
            p.seekTo(targetMs)
            snapshot()
        }
    }

    /** AirPlay rate: 0 = pause, >0 = play (and playback speed). */
    fun setRate(rate: Float) {
        val safeRate = sanitizeRate(rate) ?: return
        val seq = commandSeq.get()
        main.post {
            if (commandSeq.get() != seq) return@post
            val p = player ?: return@post
            if (safeRate <= 0f) {
                p.playWhenReady = false
            } else {
                p.playbackParameters = PlaybackParameters(safeRate)
                p.playWhenReady = true
            }
            snapshot()
        }
    }

    private fun teardownPlayerOnMain() {
        main.removeCallbacks(poller)
        _playerFlow.value = null
        player?.let {
            it.removeListener(listener)
            it.stop()
            it.release()
        }
        player = null
        appliedProxyConfig = null
        appliedPolicy = null
        if (notifyingActive) {
            notifyingActive = false
            onActiveChanged?.invoke(false)
        }
    }

    fun stop() {
        val seq = commandSeq.incrementAndGet()
        active = false
        resetSnapshot()
        val cleanup = cleanup@{
            if (seq != commandSeq.get()) return@cleanup
            teardownPlayerOnMain()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanup()
        } else {
            main.post { cleanup() }
        }
    }

    fun release() = stop()

    /**
     * Returns the 9-element state vector the native /playback-info handler expects.
     * Called synchronously from a native http thread — reads volatile fields only.
     */
    fun playbackInfo(): DoubleArray {
        if (!active) return doubleArrayOf(0.0, -1.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0)
        val dur = if (finished) -1.0 else durationSec
        return doubleArrayOf(
            dur,                                 // duration (-1 => finished)
            if (finished) 0.0 else positionSec,  // position (-1 => not ready)
            rate.toDouble(),
            if (ready) 1.0 else 0.0,
            if (bufferEmpty) 1.0 else 0.0,
            if (bufferFull) 1.0 else 0.0,
            if (likelyKeepUp) 1.0 else 0.0,
            0.0,                                 // seekStart
            seekDurationSec                      // seekDuration
        )
    }

    /** Resume position (seconds) reported when a playlist entry is removed. */
    fun playlistRemovePosition(): Float =
        if (positionSec > 0) positionSec.toFloat() else 0f

    companion object {
        private const val MIN_PLAYBACK_RATE = 0.1f
        private const val MAX_PLAYBACK_RATE = 8.0f

        /**
         * Validates and normalizes an AirPlay video URL under the outbound media policy.
         *
         * - Public HTTPS direct playback is allowed.
         * - Public cleartext HTTP is always rejected.
         * - The internal reverse-channel loopback HLS URL (`http://localhost:<port>/master.m3u8`)
         *   is accepted ONLY when [internalHlsProxy] is explicitly `true`.
         * - Direct local HTTP(S) to a non-loopback local unicast IP is accepted ONLY when
         *   [internalHlsProxy] is `false` and the URL host is an exact IP literal matching [senderIp].
         */
        internal fun sanitizeVideoUrl(
            raw: String,
            internalHlsProxy: Boolean = false,
            senderIp: String? = null,
        ): String? = OutboundMediaPolicy.authorizeInitialPlay(
            raw = raw,
            internalHlsProxy = internalHlsProxy,
            senderIp = senderIp,
        )?.url

        /** Returns true when the URL path indicates an HLS playlist (.m3u8 / .m3u). */
        internal fun isHlsUrl(url: String): Boolean {
            val path = url.toHttpUrlOrNull()?.encodedPath?.lowercase() ?: return false
            return path.endsWith(".m3u8") || path.endsWith(".m3u")
        }

        internal fun sanitizeStartPositionSec(startPositionSec: Float): Float =
            if (startPositionSec.isFinite() && startPositionSec > 0f) startPositionSec else 0f

        internal fun sanitizeScrubPositionMs(positionSec: Float): Long? {
            if (!positionSec.isFinite()) return null
            return (positionSec.toDouble() * 1000.0).toLong().coerceAtLeast(0L)
        }

        internal fun sanitizeRate(rate: Float): Float? {
            if (!rate.isFinite()) return null
            return if (rate <= 0f) 0f else rate.coerceIn(MIN_PLAYBACK_RATE, MAX_PLAYBACK_RATE)
        }
    }
}
