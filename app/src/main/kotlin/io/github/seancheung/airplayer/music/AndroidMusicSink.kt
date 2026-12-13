package io.github.seancheung.airplayer.music

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import io.github.seancheung.airplayer.bridge.NativeBridge
import io.github.seancheung.airplayer.renderer.PCM_GAP_LOG_MS
import io.github.seancheung.airplayer.renderer.writeAllPcm
import kotlin.math.pow

internal class AndroidMusicSink(
    private val allowOutput: () -> Boolean = { true },
    private val onFirstAudio: (() -> Unit)? = null,
    private val onAudioPacket: (() -> Unit)? = null
) : MusicSink {
    private val track = AudioTrack(AudioManager.STREAM_MUSIC, 44100, AudioFormat.CHANNEL_OUT_STEREO,
        AudioFormat.ENCODING_PCM_16BIT, maxOf(4096, AudioTrack.getMinBufferSize(44100,
            AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)), AudioTrack.MODE_STREAM)
    private val decoder = NativeBridge.nativeAlacInit(352, 2, 16, 40, 10, 14)
    private var firstOutputLogged = false
    private var lastPlayMs = 0L
    init {
        if (decoder == 0L || track.state != AudioTrack.STATE_INITIALIZED) {
            close()
            error("Could not initialize AirPlay 2 audio output")
        }
        Log.i(TAG, "AudioTrack ready: bufFrames=${track.bufferSizeInFrames} rate=${track.sampleRate}")
    }
    override fun play(alac: ByteArray) {
        if (!allowOutput()) return
        val nowMs = SystemClock.elapsedRealtime()
        val gapMs = if (lastPlayMs != 0L) nowMs - lastPlayMs else 0L
        lastPlayMs = nowMs
        if (gapMs >= PCM_GAP_LOG_MS) {
            Log.w(
                TAG,
                "Audio input gap: gapMs=$gapMs alacBytes=${alac.size} underruns=${track.underrunCount} " +
                    "playState=${track.playState} head=${track.playbackHeadPosition} bufFrames=${track.bufferSizeInFrames}"
            )
        }
        val pcm = NativeBridge.nativeAlacDecode(decoder, alac) ?: return
        onAudioPacket?.invoke()
        if (!allowOutput()) return
        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
        val written = writeAllPcm(track, pcm, TAG, "airplay2", gapMs)
        if (!firstOutputLogged && written > 0) {
            firstOutputLogged = true
            onFirstAudio?.invoke()
        }
    }
    override fun volume(db: Float) { track.setVolume(if (db <= -144) 0f else 10.0.pow(db / 20.0).toFloat()) }
    override fun close() {
        runCatching {
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track.pause()
                track.flush()
                track.stop()
            }
        }
        runCatching { track.release() }
        if (decoder != 0L) NativeBridge.nativeAlacDestroy(decoder)
    }

    private companion object {
        const val TAG = "AndroidMusicSink"
    }
}
