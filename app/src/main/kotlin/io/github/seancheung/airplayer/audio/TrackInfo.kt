package io.github.seancheung.airplayer.audio

import android.graphics.Bitmap

data class TrackInfo(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val genre: String = "",
    val durationMs: Long = 0,
    val coverArt: Bitmap? = null,
    val previousArt: Bitmap? = null,
    val sequence: Long = 0L,
    val persistentId: Long? = null,
) {
    /** Two different recordings may have identical display text. Ignore empty updates. */
    internal fun withMetadata(map: Map<String, Any>, boundary: TrackBoundary): TrackInfo {
        val next = fromDmap(map, coverArt)
        if (next.title.isBlank() && next.artist.isBlank() && next.album.isBlank() && next.persistentId == null) {
            return if (next.durationMs > 0) copy(durationMs = next.durationMs) else this
        }
        val hadText = title.isNotEmpty() || artist.isNotEmpty() || album.isNotEmpty()
        val changed = if (persistentId != null && next.persistentId != null) {
            persistentId != next.persistentId
        } else {
            hadText && (next.title != title || next.artist != artist || next.album != album)
        }
        val advance = boundary.onMetadata(changed)
        return next.copy(
            previousArt = if (advance) coverArt ?: previousArt else previousArt,
            sequence = if (advance) sequence + 1 else sequence,
        )
    }

    internal fun advanceTimeline() = copy(previousArt = coverArt ?: previousArt, sequence = sequence + 1)

    companion object {
        fun fromDmap(map: Map<String, Any>, existingArt: Bitmap? = null): TrackInfo {
            // DMAP data is often wrapped in mlit container
            val flat = _flatten(map)
            return TrackInfo(
                title = flat["minm"] as? String ?: "",
                artist = flat["asar"] as? String ?: "",
                album = flat["asal"] as? String ?: "",
                genre = flat["asgn"] as? String ?: "",
                durationMs = (flat["astm"] as? Long) ?: 0L,
                coverArt = existingArt,
                persistentId = (flat["mper"] as? Long)?.takeUnless { it == 0L },
            )
        }

        @Suppress("UNCHECKED_CAST")
        private fun _flatten(map: Map<String, Any>): Map<String, Any> {
            val result = mutableMapOf<String, Any>()
            for ((k, v) in map) {
                if (v is Map<*, *>) {
                    result.putAll(_flatten(v as Map<String, Any>))
                } else {
                    result[k] = v
                }
            }
            return result
        }
    }
}
