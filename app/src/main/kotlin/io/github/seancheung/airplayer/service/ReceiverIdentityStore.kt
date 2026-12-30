package io.github.seancheung.airplayer.service

import android.content.Context
import android.content.SharedPreferences
import io.github.seancheung.airplayer.Prefs
import java.security.SecureRandom
import java.util.Locale

class ReceiverIdentity internal constructor(installId: ByteArray) {
    private val installBytes = installId.copyOf()
    val installDeviceId: String = ReceiverIdentityStore.formatMac(installBytes)
    val musicDeviceId: String = ReceiverIdentityStore.formatMac(ReceiverIdentityStore.deriveMusicId(installBytes))

    fun installIdBytes(): ByteArray = installBytes.copyOf()
    fun musicIdBytes(): ByteArray = ReceiverIdentityStore.deriveMusicId(installBytes)
}

/**
 * Persists a single per-install locally administered unicast 6-byte ID in private prefs.
 * The AirPlay 2 music ID is derived deterministically by flipping the last bit.
 * [reset] removes only [KEY_INSTALL_ID] and takes effect on the next server start/restart.
 */
object ReceiverIdentityStore {
    const val KEY_INSTALL_ID = "receiver_install_id"
    private const val ADDRESS_LENGTH = 6
    private const val LEGACY_FALLBACK = "AA:BB:CC:DD:EE:FF"
    private const val MAX_ATTEMPTS = 16
    private val MAC_REGEX = Regex("^[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5}$")
    private val secureRandom = SecureRandom()

    @Synchronized
    fun loadOrCreate(context: Context): ReceiverIdentity =
        loadOrCreate(context.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE))

    @Synchronized
    fun loadOrCreate(prefs: SharedPreferences): ReceiverIdentity {
        val existing = parseMac(prefs.getString(KEY_INSTALL_ID, null))?.takeIf {
            isLocallyAdministeredUnicast(it) && formatMac(it) != LEGACY_FALLBACK
        }
        if (existing != null) return ReceiverIdentity(existing)
        val generated = generateInstallId()
        prefs.edit().putString(KEY_INSTALL_ID, formatMac(generated)).commit()
        return ReceiverIdentity(generated)
    }

    /** Removes only [KEY_INSTALL_ID]; preserves other keys. Effective next restart. */
    @Synchronized
    fun reset(context: Context) {
        reset(context.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE))
    }

    /** Removes only [KEY_INSTALL_ID]; preserves other keys. Effective next restart. */
    @Synchronized
    fun reset(prefs: SharedPreferences) {
        prefs.edit().remove(KEY_INSTALL_ID).apply()
    }

    internal fun generateInstallId(fillRandom: (ByteArray) -> Unit = secureRandom::nextBytes): ByteArray {
        val bytes = ByteArray(ADDRESS_LENGTH)
        repeat(MAX_ATTEMPTS) {
            fillRandom(bytes)
            bytes[0] = ((bytes[0].toInt() or 0x02) and 0xFE).toByte()
            if (formatMac(bytes) != LEGACY_FALLBACK) return bytes
        }
        error("Unable to generate receiver identity")
    }

    internal fun deriveMusicId(installId: ByteArray): ByteArray {
        require(installId.size == ADDRESS_LENGTH) { "Expected 6-byte address" }
        return installId.copyOf().also {
            it[0] = ((it[0].toInt() or 0x02) and 0xFE).toByte()
            it[5] = (it[5].toInt() xor 0x01).toByte()
        }
    }

    internal fun isLocallyAdministeredUnicast(bytes: ByteArray): Boolean =
        bytes.size == ADDRESS_LENGTH && (bytes[0].toInt() and 0x03) == 0x02

    internal fun formatMac(bytes: ByteArray): String {
        require(bytes.size == ADDRESS_LENGTH) { "Expected 6-byte address" }
        return bytes.joinToString(":") { "%02X".format(Locale.US, it.toInt() and 0xFF) }
    }

    internal fun parseMac(value: String?): ByteArray? {
        if (value == null || !MAC_REGEX.matches(value)) return null
        return ByteArray(ADDRESS_LENGTH) { i ->
            value.substring(i * 3, i * 3 + 2).toInt(16).toByte()
        }
    }
}
