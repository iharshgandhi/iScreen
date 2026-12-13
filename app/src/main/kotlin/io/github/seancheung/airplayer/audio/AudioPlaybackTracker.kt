package io.github.seancheung.airplayer.audio

/**
 * Tracks audio playback state and extrapolates track progress from AirPlay progress reports
 * and audio packet recency.
 *
 * AirPlay senders stop sending audio packets silently on pause or call interruption without
 * always sending an RTSP pause or progress update. This tracker freezes progress at the last
 * observed audio packet timestamp once [jitterMs] elapses without audio, and resumes
 * smoothly from the frozen position when audio packets return.
 */
class AudioPlaybackTracker(
    private val jitterMs: Long = DEFAULT_JITTER_MS,
    private val explicitPlayGraceMs: Long = DEFAULT_EXPLICIT_PLAY_GRACE_MS,
    private val explicitPauseSuppressMs: Long = DEFAULT_EXPLICIT_PAUSE_SUPPRESS_MS,
) {
    @Volatile
    var isPlaying: Boolean = false
        private set

    @Volatile
    var positionMs: Long = 0L
        private set

    @Volatile
    var durationMs: Long = 0L
        private set

    private var progressBaseMs: Long = 0L
    private var progressBaseTimeMs: Long = 0L
    private var lastAudioAtMs: Long = 0L
    private var explicitPlayUntilMs: Long = 0L
    private var explicitPauseUntilMs: Long = 0L

    @Synchronized
    fun isAudioActive(nowMs: Long): Boolean {
        if (lastAudioAtMs == 0L) return false
        return (nowMs - lastAudioAtMs) < jitterMs
    }

    @Synchronized
    fun currentPositionMs(nowMs: Long): Long {
        refresh(nowMs)
        return computePositionAt(nowMs)
    }

    /**
     * Checks whether audio inactivity has exceeded [jitterMs] and freezes playback if so.
     * Returns true if [isPlaying] transitioned from true to false.
     */
    @Synchronized
    fun refresh(nowMs: Long): Boolean {
        if (!isPlaying) return false

        if (lastAudioAtMs > 0L && (nowMs - lastAudioAtMs) < jitterMs) {
            explicitPlayUntilMs = 0L
            return false
        }

        if (nowMs < explicitPlayUntilMs) {
            return false
        }

        val freezeAt = if (lastAudioAtMs > 0L) lastAudioAtMs else nowMs
        positionMs = computePositionAt(freezeAt)
        progressBaseMs = positionMs
        progressBaseTimeMs = 0L
        isPlaying = false
        explicitPlayUntilMs = 0L
        return true
    }

    /**
     * Records an incoming/played audio packet at [nowMs].
     * Returns true if [isPlaying] transitioned from false to true.
     */
    @Synchronized
    fun onAudioPacket(nowMs: Long): Boolean {
        if (nowMs < explicitPauseUntilMs) {
            return false
        }
        explicitPauseUntilMs = 0L
        refresh(nowMs)
        lastAudioAtMs = nowMs

        if (!isPlaying) {
            isPlaying = true
            progressBaseMs = positionMs
            progressBaseTimeMs = nowMs
            explicitPlayUntilMs = 0L
            return true
        }

        if (progressBaseTimeMs == 0L) {
            progressBaseMs = positionMs
            progressBaseTimeMs = nowMs
        }
        explicitPlayUntilMs = 0L
        return false
    }

    /**
     * Applies a sender progress report (or seek) in milliseconds.
     * Honors seeks in both playing and paused states.
     * Returns true if [isPlaying] changed.
     */
    @Synchronized
    fun onProgress(posMs: Long, durMs: Long, nowMs: Long): Boolean {
        durationMs = durMs.coerceAtLeast(0L)
        val clampedPos = clampPosition(posMs)
        positionMs = clampedPos
        progressBaseMs = clampedPos

        val activeOrGrace = nowMs >= explicitPauseUntilMs && (isAudioActive(nowMs) || nowMs < explicitPlayUntilMs)
        val prevPlaying = isPlaying
        if (activeOrGrace) {
            isPlaying = true
            progressBaseTimeMs = nowMs
        } else {
            isPlaying = false
            progressBaseTimeMs = 0L
        }
        return isPlaying != prevPlaying
    }

    /**
     * Applies an explicit play/pause command from the receiver UI, notification, or MediaSession.
     * Idempotent: returns false if [isPlaying] already equals [play].
     */
    @Synchronized
    fun setPlayingExplicit(play: Boolean, nowMs: Long): Boolean {
        refresh(nowMs)
        if (isPlaying == play) return false

        if (play) {
            isPlaying = true
            progressBaseMs = positionMs
            progressBaseTimeMs = nowMs
            explicitPauseUntilMs = 0L
            explicitPlayUntilMs = nowMs + explicitPlayGraceMs
        } else {
            positionMs = computePositionAt(nowMs)
            progressBaseMs = positionMs
            progressBaseTimeMs = 0L
            isPlaying = false
            explicitPlayUntilMs = 0L
            lastAudioAtMs = 0L
            explicitPauseUntilMs = nowMs + explicitPauseSuppressMs
        }
        return true
    }

    /**
     * Updates duration and optionally resets position when track metadata changes to a new track.
     */
    @Synchronized
    fun onTrackMetadata(durMs: Long, trackChanged: Boolean, nowMs: Long) {
        if (trackChanged) {
            positionMs = 0L
            durationMs = durMs.coerceAtLeast(0L)
            progressBaseMs = 0L
            progressBaseTimeMs = if (isPlaying) nowMs else 0L
        } else if (durMs > 0L) {
            durationMs = durMs
            positionMs = clampPosition(positionMs)
        }
    }

    @Synchronized
    fun reset() {
        isPlaying = false
        positionMs = 0L
        durationMs = 0L
        progressBaseMs = 0L
        progressBaseTimeMs = 0L
        lastAudioAtMs = 0L
        explicitPlayUntilMs = 0L
        explicitPauseUntilMs = 0L
    }

    private fun clampPosition(posMs: Long): Long {
        return if (durationMs > 0L) posMs.coerceIn(0L, durationMs) else posMs.coerceAtLeast(0L)
    }

    private fun computePositionAt(atMs: Long): Long {
        if (!isPlaying || progressBaseTimeMs == 0L) return positionMs
        val elapsed = (atMs - progressBaseTimeMs).coerceAtLeast(0L)
        return clampPosition(progressBaseMs + elapsed)
    }

    companion object {
        const val DEFAULT_JITTER_MS = 400L
        const val DEFAULT_EXPLICIT_PLAY_GRACE_MS = 1200L
        const val DEFAULT_EXPLICIT_PAUSE_SUPPRESS_MS = 500L
    }
}
