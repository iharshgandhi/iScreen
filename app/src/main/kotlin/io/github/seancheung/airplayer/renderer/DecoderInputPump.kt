package io.github.seancheung.airplayer.renderer

/**
 * Pure-Kotlin helper for bounded input buffer acquisition on a video decoder.
 *
 * Retries non-blocking/short-slice input dequeue in 5ms slices, draining decoder
 * output between failed attempts, and stops once either [MAX_WAIT_NS] (250ms) of
 * monotonic elapsed time or [MAX_ATTEMPTS] (50) attempts is reached.
 */
internal object DecoderInputPump {

    internal const val SLICE_TIMEOUT_US: Long = 5_000L
    internal const val MAX_WAIT_NS: Long = 250_000_000L
    internal const val MAX_ATTEMPTS: Int = 50

    fun acquire(
        dequeue: (Long) -> Int,
        drain: () -> Unit,
        now: () -> Long = System::nanoTime,
    ): Int {
        val startNs = now()
        var attempts = 0
        while (attempts < MAX_ATTEMPTS) {
            val index = dequeue(SLICE_TIMEOUT_US)
            if (index >= 0) {
                return index
            }
            attempts++
            if (attempts >= MAX_ATTEMPTS || now() - startNs >= MAX_WAIT_NS) {
                break
            }
            drain()
            if (now() - startNs >= MAX_WAIT_NS) {
                break
            }
        }
        return -1
    }
}
