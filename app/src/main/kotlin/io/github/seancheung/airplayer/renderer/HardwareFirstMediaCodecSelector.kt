package io.github.seancheung.airplayer.renderer

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import io.github.seancheung.airplayer.Prefs

/**
 * Media3 [MediaCodecSelector] that orders video decoders hardware-first while
 * retaining software decoders as fallback candidates (when [decoderMode] is "auto").
 *
 * Audio MIME types are passed through in [delegate] order so audio playback is unaffected.
 */
@OptIn(UnstableApi::class)
class HardwareFirstMediaCodecSelector(
    private val decoderMode: String = Prefs.DEF_VIDEO_DECODER,
    private val delegate: MediaCodecSelector = MediaCodecSelector.DEFAULT,
) : MediaCodecSelector {

    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean,
    ): MutableList<MediaCodecInfo> {
        val base = delegate.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        if (!MimeTypes.isVideo(mimeType)) {
            return base.toMutableList()
        }
        return orderVideoDecoderInfos(base, decoderMode).toMutableList()
    }

    companion object {
        fun isHardwareDecoder(info: MediaCodecInfo): Boolean =
            info.hardwareAccelerated && !info.softwareOnly

        fun orderVideoDecoderInfos(
            infos: List<MediaCodecInfo>,
            decoderMode: String = Prefs.DEF_VIDEO_DECODER,
        ): List<MediaCodecInfo> = when (decoderMode) {
            "hardware" -> infos.filter(::isHardwareDecoder)
            "software" -> infos.filterNot(::isHardwareDecoder)
            else -> {
                val (hw, sw) = infos.partition(::isHardwareDecoder)
                hw + sw
            }
        }
    }
}

/**
 * Builds a [DefaultRenderersFactory] configured with [HardwareFirstMediaCodecSelector]
 * and Media3 decoder fallback enabled so init failures automatically fall back to the next candidate.
 */
@OptIn(UnstableApi::class)
fun createHardwareFirstRenderersFactory(
    context: Context,
    decoderMode: String = Prefs.DEF_VIDEO_DECODER,
): DefaultRenderersFactory = DefaultRenderersFactory(context)
    .setMediaCodecSelector(HardwareFirstMediaCodecSelector(decoderMode))
    .setEnableDecoderFallback(true)
