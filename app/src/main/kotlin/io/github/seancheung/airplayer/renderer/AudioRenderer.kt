package io.github.seancheung.airplayer.renderer

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import io.github.seancheung.airplayer.bridge.NativeBridge
import java.nio.ByteBuffer

class AudioRenderer {

    private val lock = Any()
    private var codec: MediaCodec? = null
    @Volatile private var track: AudioTrack? = null
    private var currentCt = -1
    private var failedCt = -1
    private var swAlacHandle = 0L  // software ALAC decoder handle
    @Volatile var swAlacEnabled = true
    @Volatile var audioBufferMultiplier = 4
    @Volatile var realtimeDecoderPriority = true
    @Volatile var volume = 1.0f; private set
    @Volatile var codecLabel = ""; private set
    @Volatile private var pcmWrittenOnce = false
    private var lastFeedMs = 0L
    var onFirstPcmWritten: (() -> Unit)? = null
    var onCodecError: ((String) -> Unit)? = null

    fun feedAudio(data: ByteArray, ct: Int, ntpTimeNs: Long) {
        val nowMs = SystemClock.elapsedRealtime()
        val gapMs = if (lastFeedMs != 0L) nowMs - lastFeedMs else 0L
        lastFeedMs = nowMs
        if (gapMs >= PCM_GAP_LOG_MS) {
            val t = track
            val underruns = t?.underrunCount ?: -1
            Log.w(
                TAG,
                "Audio input gap: gapMs=$gapMs ct=$ct codec=$codecLabel underruns=$underruns " +
                    "playState=${t?.playState ?: -1} head=${t?.playbackHeadPosition ?: -1}"
            )
        }

        var swHandleToFeed = 0L
        var codecToFeed: MediaCodec? = null
        synchronized(lock) {
            if (ct != currentCt || (codec == null && swAlacHandle == 0L)) {
                if (ct == failedCt) {
                    if (!_ensureSoftwareAlac(ct)) return
                } else {
                    stopLocked()
                    start(ct)
                }
            }

            if (swAlacHandle != 0L && ct == CT_ALAC) {
                swHandleToFeed = swAlacHandle
            } else {
                codecToFeed = codec
            }
        }

        // software alac path
        if (swHandleToFeed != 0L) {
            _feedSoftwareAlac(swHandleToFeed, data, gapMs)
            return
        }

        // MediaCodec path
        val c = codecToFeed ?: return
        try {
            synchronized(lock) {
                if (codec !== c) return
                val idx = c.dequeueInputBuffer(5000)
                if (idx >= 0) {
                    val buf = c.getInputBuffer(idx) ?: return
                    buf.clear()
                    buf.put(data)
                    c.queueInputBuffer(idx, 0, data.size, ntpTimeNs / 1000, 0)
                }
            }
            drainOutput(c, gapMs)
        } catch (_: IllegalStateException) {
            var fallbackHandle = 0L
            synchronized(lock) {
                if (codec !== c) return
                if (codec === c) {
                    runCatching { c.release() }
                    codec = null
                    failedCt = ct
                }
                if (_ensureSoftwareAlac(ct)) fallbackHandle = swAlacHandle
            }
            if (fallbackHandle != 0L) _feedSoftwareAlac(fallbackHandle, data, gapMs)
        }
    }

    /** Try to start software ALAC if applicable. Returns true if SW decoder is ready. */
    private fun _ensureSoftwareAlac(ct: Int): Boolean {
        if (ct != CT_ALAC || !swAlacEnabled) return false
        if (swAlacHandle != 0L) return true
        _startSoftwareAlac()
        return swAlacHandle != 0L
    }

    private fun _feedSoftwareAlac(handle: Long, data: ByteArray, gapMs: Long) {
        val t = track ?: return
        val pcm = synchronized(lock) {
            if (swAlacHandle != handle) return
            NativeBridge.nativeAlacDecode(handle, data)
        } ?: return
        if (track !== t) return
        val written = writeAllPcm(t, pcm, TAG, "swAlac", gapMs)
        if (written > 0 && !pcmWrittenOnce) {
            pcmWrittenOnce = true
            onFirstPcmWritten?.invoke()
        }
    }

    private fun _startSoftwareAlac() {
        Log.i(TAG, "Starting software ALAC decoder")
        swAlacHandle = NativeBridge.nativeAlacInit(352, 2, 16, 40, 10, 14)
        if (swAlacHandle == 0L) {
            Log.e(TAG, "Failed to init software ALAC decoder")
            return
        }
        currentCt = CT_ALAC
        codecLabel = "ALAC (SW)"
        _ensureAudioTrack()
    }

    private fun start(ct: Int) {
        currentCt = ct
        codecLabel = when (ct) { CT_ALAC -> "ALAC"; CT_AAC_LC -> "AAC-LC"; CT_AAC_ELD -> "AAC-ELD"; else -> "?" }
        val format = when (ct) {
            CT_AAC_ELD -> {
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 2).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, 39)
                    setInteger(MediaFormat.KEY_IS_ADTS, 0)
                    setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(0xF8.toByte(), 0xE8.toByte(), 0x50, 0x00)))
                }
            }
            CT_AAC_LC -> {
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 2).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, 2)
                    setInteger(MediaFormat.KEY_IS_ADTS, 0)
                    setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(0x12, 0x10)))
                }
            }
            CT_ALAC -> {
                MediaFormat.createAudioFormat("audio/alac", 44100, 2).apply {
                    setInteger(MediaFormat.KEY_SAMPLE_RATE, 44100)
                    setInteger(MediaFormat.KEY_CHANNEL_COUNT, 2)
                    val csd = byteArrayOf(
                        0x00, 0x00, 0x00, 0x24,
                        0x61, 0x6C, 0x61, 0x63,
                        0x00, 0x00, 0x00, 0x00,
                        0x00, 0x00, 0x01, 0x60,
                        0x00, 0x10, 0x28, 0x0A, 0x0E, 0x02,
                        0x00, 0xFF.toByte(),
                        0x00, 0x00, 0x00, 0x00,
                        0x00, 0x00, 0x00, 0x00,
                        0x00, 0x00, 0xAC.toByte(), 0x44,
                    )
                    setByteBuffer("csd-0", ByteBuffer.wrap(csd))
                }
            }
            else -> {
                Log.w(TAG, "Unknown audio codec type: $ct")
                onCodecError?.invoke("audio_unknown_ct:$ct")
                return
            }
        }

        if (realtimeDecoderPriority) {
            format.setInteger(MediaFormat.KEY_PRIORITY, 0)
        }

        try {
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also {
                it.configure(format, null, null, 0)
                it.start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to init audio codec for ct=$ct", e)
            codec = null
            failedCt = ct
            if (ct == CT_ALAC && swAlacEnabled) {
                _startSoftwareAlac()
                if (swAlacHandle == 0L) onCodecError?.invoke("audio_init_failed:$ct")
                return
            }
            onCodecError?.invoke("audio_init_failed:$ct")
            return
        }

        _ensureAudioTrack()
        Log.i(TAG, "Audio started: ct=$ct")
    }

    private fun _ensureAudioTrack() {
        if (track != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val fmt = AudioFormat.Builder()
            .setSampleRate(44100)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val bufSize = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        track = AudioTrack(attrs, fmt, bufSize * audioBufferMultiplier.coerceIn(4, 8), AudioTrack.MODE_STREAM, 0).also {
            it.setVolume(volume)
            it.play()
            Log.i(TAG, "AudioTrack ready: minBufBytes=$bufSize bufFrames=${it.bufferSizeInFrames} rate=${it.sampleRate}")
        }
    }

    private fun drainOutput(c: MediaCodec, gapMs: Long) {
        val t = track ?: return
        val info = MediaCodec.BufferInfo()
        var firstDrain = true
        while (true) {
            val pcm = synchronized(lock) {
                if (codec !== c) return
                val idx = c.dequeueOutputBuffer(info, 0)
                if (idx >= 0) {
                    val buf = c.getOutputBuffer(idx)
                    val out = if (buf != null) {
                        ByteArray(info.size).also { buf.get(it) }
                    } else null
                    c.releaseOutputBuffer(idx, false)
                    out
                } else {
                    null
                }
            } ?: break
            val written = writeAllPcm(t, pcm, TAG, "mediaCodec", if (firstDrain) gapMs else 0L)
            firstDrain = false
            if (written > 0 && !pcmWrittenOnce) {
                pcmWrittenOnce = true
                onFirstPcmWritten?.invoke()
            }
        }
    }

    fun setVolume(vol: Float) {
        volume = if (vol <= -144f) 0f
                 else if (vol >= 0f) 1f
                 else (vol + 144f) / 144f
        track?.setVolume(volume)
    }

    fun flush() {
        track?.let { t ->
            try { t.pause() } catch (_: Exception) {}
            try { t.flush() } catch (_: Exception) {}
            try { t.play() } catch (_: Exception) {}
        }
        synchronized(lock) {
            codec?.let { try { it.flush() } catch (_: Exception) {} }
            pcmWrittenOnce = false
            lastFeedMs = 0L
        }
    }

    fun stop() {
        // Pause/flush/stop outside lock so any blocked AudioTrack.write() unblocks immediately.
        track?.let { t ->
            try { t.pause() } catch (_: Exception) {}
            try { t.flush() } catch (_: Exception) {}
            try { t.stop() } catch (_: Exception) {}
        }
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun stopLocked() {
        track?.let { t ->
            try { t.pause() } catch (_: Exception) {}
            try { t.flush() } catch (_: Exception) {}
            try { t.stop(); t.release() } catch (_: Exception) {}
        }
        track = null
        codec?.let { try { it.stop(); it.release() } catch (_: Exception) {} }
        codec = null
        if (swAlacHandle != 0L) {
            NativeBridge.nativeAlacDestroy(swAlacHandle)
            swAlacHandle = 0L
        }
        currentCt = -1
        failedCt = -1
        codecLabel = ""
        pcmWrittenOnce = false
        lastFeedMs = 0L
    }

    fun release() = stop()

    companion object {
        private const val TAG = "AudioRenderer"
        const val CT_ALAC = 2
        const val CT_AAC_LC = 4
        const val CT_AAC_ELD = 8
    }
}

internal const val PCM_GAP_LOG_MS = 100L

/**
 * Writes all bytes in [pcm] to [track], retrying partial writes and stopping on write errors or zero-byte progress.
 * Samples [AudioTrack.getUnderrunCount] when a caller gap, partial write, write stall, or write error occurs.
 */
internal fun writeAllPcm(
    track: AudioTrack,
    pcm: ByteArray,
    tag: String,
    source: String,
    gapMs: Long = 0L
): Int {
    if (pcm.isEmpty()) return 0
    val nearGap = gapMs >= PCM_GAP_LOG_MS
    val underrunsBefore = if (nearGap) track.underrunCount else -1
    val startMs = SystemClock.elapsedRealtime()
    var offset = 0
    var shortWrites = 0
    var lastResult = 0

    while (offset < pcm.size) {
        val n = track.write(pcm, offset, pcm.size - offset)
        lastResult = n
        if (n <= 0) break
        offset += n
        if (offset < pcm.size) shortWrites++
    }

    val writeMs = SystemClock.elapsedRealtime() - startMs
    if (offset > 0) io.github.seancheung.airplayer.visualizer.MusicTap.sink?.offer(pcm, offset)
    if (nearGap || shortWrites > 0 || lastResult <= 0 || writeMs >= PCM_GAP_LOG_MS) {
        val underrunsAfter = track.underrunCount
        Log.w(
            tag,
            "PCM write diag [$source]: gapMs=$gapMs writeMs=$writeMs written=$offset/${pcm.size} " +
                "shortWrites=$shortWrites lastResult=$lastResult underrunsBefore=$underrunsBefore " +
                "underrunsAfter=$underrunsAfter playState=${track.playState} " +
                "head=${track.playbackHeadPosition} bufFrames=${track.bufferSizeInFrames}"
        )
    }

    return if (offset > 0) offset else lastResult
}
