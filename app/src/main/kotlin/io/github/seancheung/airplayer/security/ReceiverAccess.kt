package io.github.seancheung.airplayer.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import io.github.seancheung.airplayer.Prefs
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.Condition
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AccessPrompt(val id: Long, val peer: String)

/**
 * In-memory per-session approval gate shared by native AirPlay connections and [io.github.seancheung.airplayer.music.MusicReceiver].
 *
 * Assumptions & contract:
 * - Default policy asks for approval on every new connection ID unless the user explicitly enables
 *   boolean preference [PREF_ALLOW_ANYONE] in [Prefs.NAME] (defaults to `false`).
 * - Grants and denials are strictly in-memory and keyed by connection ID (never by IP and never
 *   persisted). Callers must call [close] when a connection disconnects (ideally in `finally`).
 * - Connection IDs `>= 0` are treated as native connections (skipped when `requirePin` is `true`,
 *   since native enforces PIN pairing). Negative connection IDs are reserved for `MusicReceiver`
 *   and always fail closed while `requirePin` is `true`. Native callers must pass non-negative IDs
 *   (e.g., a monotonic counter or unsigned pointer value, never a sign-extended 32-bit pointer).
 * - Only one prompt may be active at a time; concurrent ungranted requests fail closed immediately
 *   so the active prompt cannot be replaced or queued for prompt spam.
 * - [request] must be called from a worker thread. If invoked on the Android main thread it fails
 *   closed immediately without blocking or reading preferences.
 * - Unanswered prompts time out after [DEFAULT_PROMPT_TIMEOUT_MS] and fail closed.
 * - Call [cancelAll] before shutting down listeners/service so blocked worker threads unblock promptly.
 */
object ReceiverAccess {
    const val PREF_ALLOW_ANYONE = "allow_anyone"
    const val DEFAULT_PROMPT_TIMEOUT_MS = 30_000L

    @Volatile
    private var prefs: SharedPreferences? = null

    private val gate = AccessGate(
        timeoutMs = DEFAULT_PROMPT_TIMEOUT_MS,
        allowAnyoneProvider = { prefs?.getBoolean(PREF_ALLOW_ANYONE, false) ?: false },
        isMainThread = { isAndroidMainThread() },
    )

    val pending: StateFlow<AccessPrompt?>
        get() = gate.pending

    fun configure(context: Context, requirePin: Boolean) {
        val appContext = context.applicationContext ?: context
        prefs = appContext.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
        gate.configure(requirePin = requirePin)
    }

    fun request(peer: String, connection: Long): Boolean = gate.request(peer, connection)

    fun respond(id: Long, allow: Boolean) = gate.respond(id, allow)

    fun close(connection: Long) = gate.close(connection)

    fun cancelAll() = gate.cancelAll()

    private fun isAndroidMainThread(): Boolean = try {
        val mainLooper = Looper.getMainLooper()
        mainLooper != null && Looper.myLooper() === mainLooper
    } catch (_: RuntimeException) {
        // Pure JVM unit tests without Robolectric stub Looper with RuntimeException.
        false
    }
}

internal class AccessGate(
    private val timeoutMs: Long = ReceiverAccess.DEFAULT_PROMPT_TIMEOUT_MS,
    private val allowAnyoneProvider: () -> Boolean = { false },
    private val isMainThread: () -> Boolean = { false },
) {
    private val lock = ReentrantLock()
    private val granted = HashSet<Long>()
    private val denied = HashSet<Long>()
    private val _pending = MutableStateFlow<AccessPrompt?>(null)

    @Volatile
    private var requirePin: Boolean = false

    private var nextPromptId: Long = 1L
    private var epoch: Long = 0L
    private var activePrompt: PendingRequest? = null

    val pending: StateFlow<AccessPrompt?> = _pending.asStateFlow()

    fun configure(requirePin: Boolean) {
        lock.withLock {
            val prev = this.requirePin
            this.requirePin = requirePin
            if (prev != requirePin) {
                cancelAllLocked()
            }
        }
    }

    fun request(peer: String, connection: Long): Boolean {
        if (isMainThread()) return false

        if (requirePin) {
            return connection >= 0L
        }

        if (allowAnyoneProvider()) {
            return true
        }

        if (timeoutMs <= 0L) {
            return false
        }

        val displayPeer = sanitizePeer(peer)
        lock.withLock {
            if (requirePin) {
                return connection >= 0L
            }
            if (connection in granted) return true
            if (connection in denied) return false
            if (activePrompt != null) return false

            val requestEpoch = epoch
            val prompt = PendingRequest(
                id = nextPromptId++,
                connection = connection,
                peer = displayPeer,
                epoch = requestEpoch,
                condition = lock.newCondition(),
            )
            activePrompt = prompt
            _pending.value = AccessPrompt(prompt.id, prompt.peer)

            var remainingNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
            try {
                while (!prompt.decided && !prompt.cancelled && remainingNanos > 0L) {
                    remainingNanos = prompt.condition.awaitNanos(remainingNanos)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                prompt.cancelled = true
                prompt.allowed = false
            } finally {
                if (activePrompt === prompt) {
                    activePrompt = null
                    _pending.value = null
                    if (!prompt.cancelled && !prompt.decided) {
                        denied.add(connection)
                    }
                }
            }

            return prompt.decided &&
                !prompt.cancelled &&
                prompt.allowed &&
                prompt.epoch == epoch &&
                connection in granted
        }
    }

    fun respond(id: Long, allow: Boolean) {
        lock.withLock {
            val current = activePrompt ?: return
            if (current.id != id || current.decided || current.cancelled) return
            current.decided = true
            current.allowed = allow
            if (allow) {
                granted.add(current.connection)
            } else {
                denied.add(current.connection)
            }
            activePrompt = null
            _pending.value = null
            current.condition.signalAll()
        }
    }

    fun close(connection: Long) {
        lock.withLock {
            granted.remove(connection)
            denied.remove(connection)
            val current = activePrompt
            if (current != null && current.connection == connection) {
                current.cancelled = true
                current.allowed = false
                activePrompt = null
                _pending.value = null
                current.condition.signalAll()
            }
        }
    }

    fun cancelAll() {
        lock.withLock {
            cancelAllLocked()
        }
    }

    private fun cancelAllLocked() {
        epoch++
        granted.clear()
        denied.clear()
        val current = activePrompt
        if (current != null) {
            current.cancelled = true
            current.allowed = false
            activePrompt = null
            _pending.value = null
            current.condition.signalAll()
        }
    }

    private class PendingRequest(
        val id: Long,
        val connection: Long,
        val peer: String,
        val epoch: Long,
        val condition: Condition,
        var decided: Boolean = false,
        var allowed: Boolean = false,
        var cancelled: Boolean = false,
    )

    companion object {
        internal const val MAX_PEER_LENGTH = 128
        internal const val DEFAULT_PEER_NAME = "Unknown device"

        internal fun sanitizePeer(peer: String): String {
            val sb = StringBuilder(minOf(peer.length, MAX_PEER_LENGTH))
            var prevSpace = true
            for (ch in peer) {
                val out = if (ch.isISOControl() || ch.isWhitespace()) ' ' else ch
                if (out == ' ') {
                    if (!prevSpace) {
                        sb.append(' ')
                        prevSpace = true
                    }
                } else {
                    sb.append(out)
                    prevSpace = false
                }
                if (sb.length >= MAX_PEER_LENGTH) break
            }
            return sb.toString().trim().ifEmpty { DEFAULT_PEER_NAME }
        }
    }
}
