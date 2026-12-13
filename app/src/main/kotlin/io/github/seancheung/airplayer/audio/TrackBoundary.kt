package io.github.seancheung.airplayer.audio

/** Merge progress-first and metadata-first announcements of the same track. */
internal class TrackBoundary {
    private var awaitingMetadata = false
    private var lastStart: Long? = null

    fun reset() {
        awaitingMetadata = false
        lastStart = null
    }

    fun onProgress(start: Long, position: Long, duration: Long, oldPosition: Long, oldDuration: Long): Boolean {
        val changed = lastStart != null && start != lastStart
        lastStart = start
        // A seek normally preserves duration. Require a new timeline as well.
        if (!changed || position !in 0L..6000L || oldPosition < 8000L ||
            oldDuration <= 0 || duration <= 0 || kotlin.math.abs(oldDuration - duration) < 1000L) return false
        awaitingMetadata = true
        return true
    }

    fun onMetadata(changed: Boolean): Boolean {
        if (!changed) return false
        val advance = !awaitingMetadata
        awaitingMetadata = false
        return advance
    }
}
