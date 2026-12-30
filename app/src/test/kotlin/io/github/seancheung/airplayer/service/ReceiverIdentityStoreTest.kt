package io.github.seancheung.airplayer.service

import android.content.SharedPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.lang.reflect.Proxy

class ReceiverIdentityStoreTest {

    private class FakePrefs(initial: Map<String, String> = emptyMap()) {
        val data = LinkedHashMap<String, String>(initial)
        var putCalls = 0
        var removedKeys = mutableListOf<String>()
        var cleared = false

        val editor: SharedPreferences.Editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putString" -> {
                    putCalls++
                    val value = args[1] as? String
                    if (value == null) data.remove(args[0] as String) else data[args[0] as String] = value
                    proxy
                }
                "remove" -> {
                    val key = args[0] as String
                    removedKeys.add(key)
                    data.remove(key)
                    proxy
                }
                "clear" -> {
                    cleared = true
                    data.clear()
                    proxy
                }
                "commit" -> true
                "apply" -> null
                else -> error("Unexpected Editor call: ${method.name}")
            }
        } as SharedPreferences.Editor

        val prefs: SharedPreferences = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getString" -> data[args[0] as String] ?: args[1]
                "edit" -> editor
                else -> error("Unexpected SharedPreferences call: ${method.name}")
            }
        } as SharedPreferences
    }

    @Test
    fun generatesAndPersistsSingleKeyWithDerivedDistinctMusicId() {
        val fake = FakePrefs(mapOf("server_name" to "Living Room"))

        val first = ReceiverIdentityStore.loadOrCreate(fake.prefs)
        val install = first.installIdBytes()
        val music = first.musicIdBytes()

        assertEquals(6, install.size)
        assertEquals(6, music.size)
        assertTrue(ReceiverIdentityStore.isLocallyAdministeredUnicast(install))
        assertTrue(ReceiverIdentityStore.isLocallyAdministeredUnicast(music))
        assertFalse(install.contentEquals(music))
        assertNotEquals(first.installDeviceId, first.musicDeviceId)
        assertArrayEquals(ReceiverIdentityStore.deriveMusicId(install), music)
        assertEquals(setOf("server_name", ReceiverIdentityStore.KEY_INSTALL_ID), fake.data.keys)
        assertEquals(first.installDeviceId, fake.data[ReceiverIdentityStore.KEY_INSTALL_ID])
        assertEquals(1, fake.putCalls)

        val second = ReceiverIdentityStore.loadOrCreate(fake.prefs)
        assertEquals(first.installDeviceId, second.installDeviceId)
        assertEquals(first.musicDeviceId, second.musicDeviceId)
        assertEquals(1, fake.putCalls)
    }

    @Test
    fun normalizesZeroBroadcastAndFlipsLastBitForMusicId() {
        val zero = ReceiverIdentityStore.generateInstallId { out -> out.fill(0x00) }
        assertEquals("02:00:00:00:00:00", ReceiverIdentityStore.formatMac(zero))
        assertEquals("02:00:00:00:00:01", ReceiverIdentityStore.formatMac(ReceiverIdentityStore.deriveMusicId(zero)))

        val allOnes = ReceiverIdentityStore.generateInstallId { out -> out.fill(0xFF.toByte()) }
        assertEquals("FE:FF:FF:FF:FF:FF", ReceiverIdentityStore.formatMac(allOnes))
        assertEquals("FE:FF:FF:FF:FF:FE", ReceiverIdentityStore.formatMac(ReceiverIdentityStore.deriveMusicId(allOnes)))
    }

    @Test
    fun skipsLegacyFallbackAndThrowsIfEveryAttemptMatchesIt() {
        val legacy = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte())
        val valid = byteArrayOf(0x02, 0x12, 0x34, 0x56, 0x78, 0x9A.toByte())
        var calls = 0
        val generated = ReceiverIdentityStore.generateInstallId { out ->
            val src = if (calls++ == 0) legacy else valid
            src.copyInto(out)
        }
        assertEquals("02:12:34:56:78:9A", ReceiverIdentityStore.formatMac(generated))

        try {
            ReceiverIdentityStore.generateInstallId { out -> legacy.copyInto(out) }
            fail("Expected IllegalStateException")
        } catch (_: IllegalStateException) {
            // expected
        }
    }

    @Test
    fun regeneratesCorruptUniversalMulticastOrLegacyStoredId() {
        val badValues = listOf(
            "not-a-mac",
            "00:11:22:33:44:55",
            "01:11:22:33:44:55",
            "03:11:22:33:44:55",
            "AA:BB:CC:DD:EE:FF",
        )
        for (bad in badValues) {
            val fake = FakePrefs(mapOf(ReceiverIdentityStore.KEY_INSTALL_ID to bad, "require_pin" to "true"))
            val identity = ReceiverIdentityStore.loadOrCreate(fake.prefs)
            assertTrue("for bad=$bad", ReceiverIdentityStore.isLocallyAdministeredUnicast(identity.installIdBytes()))
            assertNotEquals("for bad=$bad", "AA:BB:CC:DD:EE:FF", identity.installDeviceId)
            assertEquals("true", fake.data["require_pin"])
            assertEquals(1, fake.putCalls)
        }
    }

    @Test
    fun resetRemovesOnlyInstallIdAndLeavesOtherKeysIntact() {
        val fake = FakePrefs(
            mapOf(
                "server_name" to "Den TV",
                "require_pin" to "true",
                "deck_theme" to "disc",
            )
        )
        ReceiverIdentityStore.loadOrCreate(fake.prefs)
        ReceiverIdentityStore.reset(fake.prefs)

        assertFalse(fake.cleared)
        assertEquals(listOf(ReceiverIdentityStore.KEY_INSTALL_ID), fake.removedKeys)
        assertNull(fake.data[ReceiverIdentityStore.KEY_INSTALL_ID])
        assertEquals("Den TV", fake.data["server_name"])
        assertEquals("true", fake.data["require_pin"])
        assertEquals("disc", fake.data["deck_theme"])
    }

    @Test
    fun returnedByteArraysAreDefensiveCopies() {
        val identity = ReceiverIdentity(byteArrayOf(0x02, 0x12, 0x34, 0x56, 0x78, 0x90.toByte()))
        val installCopy = identity.installIdBytes()
        val musicCopy = identity.musicIdBytes()
        installCopy[5] = 0xFF.toByte()
        musicCopy[5] = 0xEE.toByte()

        assertEquals("02:12:34:56:78:90", ReceiverIdentityStore.formatMac(identity.installIdBytes()))
        assertEquals("02:12:34:56:78:91", ReceiverIdentityStore.formatMac(identity.musicIdBytes()))
    }

    @Test
    fun parseMacRejectsInvalidFormatsAndAcceptsLowercase() {
        assertNull(ReceiverIdentityStore.parseMac(null))
        assertNull(ReceiverIdentityStore.parseMac(""))
        assertNull(ReceiverIdentityStore.parseMac("02-11-22-33-44-55"))
        assertNull(ReceiverIdentityStore.parseMac("02:11:22:33:44"))
        assertNull(ReceiverIdentityStore.parseMac(" 02:11:22:33:44:55"))
        assertNull(ReceiverIdentityStore.parseMac("02:11:22:33:44:GG"))
        val parsed = ReceiverIdentityStore.parseMac("0a:bc:de:f0:12:34")
        assertEquals("0A:BC:DE:F0:12:34", ReceiverIdentityStore.formatMac(parsed!!))
    }
}
