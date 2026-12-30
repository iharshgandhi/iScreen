package io.github.seancheung.airplayer.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlaybackLogTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun boundedAcrossCompactionAndRestart() {
        val base = 1_700_000_000_000L
        val file = tmp.newFile()
        val history = PlaybackLog(file, capacity = 4)
        val events = listOf(
            "Server started on port 7000",
            "Client connected (1)",
            "Audio format: ct=2 spf=352 screen=false",
            "Client disconnected (0)",
        )
        repeat(28) { idx ->
            assertTrue(history.append(events[idx % events.size], base + idx * 1000L))
        }
        val reloaded = PlaybackLog(file, capacity = 4).load(base + 30_000L)
        assertEquals(4, reloaded.size)
        assertEquals(
            listOf(
                "[SERVER_STARTED] Server started",
                "[CLIENT_CONNECTED] Client connected",
                "[AUDIO_EVENT] Audio event",
                "[CLIENT_DISCONNECTED] Client disconnected",
            ),
            reloaded.map { "[${it.substringAfter(" [")}" }
        )

        history.clear()
        assertFalse(file.exists())
        assertTrue(history.append("Server stopped", base + 31_000L))
        val afterClear = PlaybackLog(file, capacity = 4).load(base + 32_000L)
        assertEquals(1, afterClear.size)
        assertTrue(afterClear.single().endsWith("[SERVER_STOPPED] Server stopped"))
    }

    @Test
    fun dropsSensitiveFreeformAndUrlBearingEvents() {
        val dropped = listOf(
            "Track: Secret Artist - Private Song Title",
            "DACP: 9A8B7C6D5E4F3210",
            "https://example.com/private/video.m3u8?token=abc",
            "HLS video play @ 12.0s https://example.com/secret.m3u8",
            "Server started\nInjected line",
            "event 0",
            "fresh",
            "",
        )
        dropped.forEach { raw ->
            assertNull("Expected drop for: $raw", PlaybackLogPolicy.classify(raw))
        }
    }

    @Test
    fun mapsEventsToConstantMessagesWithoutFreeformText() {
        assertEquals(LogCategory.SERVER_STARTED, PlaybackLogPolicy.classify("Server started on port 7000"))
        assertEquals(LogCategory.SERVER_STARTED, PlaybackLogPolicy.classify("AirPlay 2 music listening on port 41234"))
        assertEquals(LogCategory.PROXY_CONFIGURED, PlaybackLogPolicy.classify("HLS video proxy: socks 192.168.1.10:1080"))
        assertEquals(LogCategory.NETWORK_ERROR, PlaybackLogPolicy.classify("Network/mDNS error: nsd_raop_failed:-1"))
        assertEquals(LogCategory.SERVER_ERROR, PlaybackLogPolicy.classify("Failed to start on port 7000"))
        assertEquals(LogCategory.VIDEO_PLAY, PlaybackLogPolicy.classify("HLS video play @ 12.5s"))
        assertEquals(LogCategory.VIDEO_EVENT, PlaybackLogPolicy.classify("Video size: 1920.0x1080.0 -> 1280.0x720.0"))
        assertEquals(LogCategory.PAIRING_VERIFIED, PlaybackLogPolicy.classify("AirPlay 2 pair-setup: M3 verified, session secured"))
        assertEquals(LogCategory.BENCHMARK, PlaybackLogPolicy.classify("fps=60 bitrate=8000kbps jitter=250us frames=1200 dropped=2 codec=H.264 res=1920x1080"))
        assertEquals(LogCategory.PLAYBACK_ERROR, PlaybackLogPolicy.classify("HLS video error: ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"))

        val base = 1_700_000_000_000L
        val file = tmp.newFile()
        val history = PlaybackLog(file)
        assertTrue(history.append("HLS video proxy: socks 192.168.1.10:1080", base))
        assertTrue(history.append("Client connected (1) from 192.168.1.42", base + 1000L))
        val persisted = file.readText()
        assertFalse(persisted.contains("192.168.1.10"))
        assertFalse(persisted.contains("192.168.1.42"))
        assertFalse(persisted.contains("1080"))
        assertEquals(
            listOf(
                PlaybackLogPolicy.FILE_HEADER,
                "$base\tPROXY_CONFIGURED",
                "${base + 1000L}\tCLIENT_CONNECTED",
            ),
            file.readLines()
        )
    }

    @Test
    fun dropsLegacyUnversionedLogFileOnLoad() {
        val file = tmp.newFile()
        file.writeText(
            """
            12:00:00.000 Track: Secret Artist - Secret Title
            12:00:01.000 DACP: 1122334455667788
            12:00:02.000 Server started on port 7000
            """.trimIndent()
        )
        assertTrue(PlaybackLog(file).load(1_700_000_000_000L).isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun dropsInvalidOrExpiredPersistedLinesAndRewritesDisk() {
        val now = 1_700_100_000_000L
        val tooOld = now - PlaybackLogPolicy.MAX_RETENTION_MS - 1L
        val recent = now - 60_000L
        val tooFuture = now + PlaybackLogPolicy.MAX_FUTURE_SKEW_MS + 60_000L
        val file = tmp.newFile()
        file.writeText(
            listOf(
                PlaybackLogPolicy.FILE_HEADER,
                "$tooOld\tSERVER_STARTED",
                "$tooFuture\tSERVER_STOPPED",
                "$recent\tAUDIO_EVENT\tTrack: Secret - Song",
                "$recent\tUNKNOWN_CATEGORY",
                "$recent\tSERVER_STARTED",
            ).joinToString("\n")
        )

        val loaded = PlaybackLog(file).load(now)
        assertEquals(1, loaded.size)
        assertTrue(loaded.single().endsWith("[SERVER_STARTED] Server started"))
        assertEquals(listOf(PlaybackLogPolicy.FILE_HEADER, "$recent\tSERVER_STARTED"), file.readLines())
    }

    @Test
    fun deletesFileWhenAllEntriesExpire() {
        val base = 1_700_000_000_000L
        val file = tmp.newFile()
        val history = PlaybackLog(file)
        assertTrue(history.append("Server started on port 7000", base))
        assertTrue(file.exists())

        assertTrue(history.snapshot(base + PlaybackLogPolicy.MAX_RETENTION_MS + 1L).isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun exportStoreScopesToCacheLogsAndPurgesPromptly() {
        val cacheDir = tmp.newFolder("cache")
        val legacyExport = File(cacheDir, LogExportStore.LEGACY_EXPORT_NAME).apply {
            writeText("legacy secret track")
        }
        val outsideFile = File(cacheDir, "unrelated.txt").apply {
            writeText("keep me")
        }
        val store = LogExportStore(cacheDir, exportRetentionMs = 5_000L)
        val t0 = 1_700_000_000_000L
        val entries = listOf(LogEntry(t0, LogCategory.SERVER_STARTED))

        val exported = store.writeExport(entries, t0)
        assertNotNull(exported)
        assertEquals(store.logsDir.canonicalPath, exported!!.parentFile?.canonicalPath)
        assertFalse(legacyExport.exists())
        assertTrue(outsideFile.exists())
        val text = exported.readText()
        assertTrue(text.startsWith(PlaybackLogPolicy.EXPORT_HEADER))
        assertTrue(text.contains("[SERVER_STARTED] Server started"))

        store.purgeExpired(t0 + 2_000L)
        assertTrue(exported.exists())

        store.purgeExpired(t0 + 6_000L)
        assertFalse(exported.exists())
        assertTrue(outsideFile.exists())

        val fresh = store.writeExport(entries, t0 + 7_000L)!!
        assertTrue(fresh.exists())
        store.purgeAll()
        assertFalse(fresh.exists())
        assertTrue(outsideFile.exists())
    }
}
