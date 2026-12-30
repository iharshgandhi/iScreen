package io.github.seancheung.airplayer.viewmodel

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class LogCategory(val message: String) {
    SERVER_STARTED("Server started"),
    SERVER_STOPPED("Server stopped"),
    SERVER_ERROR("Server start failed"),
    NETWORK_ERROR("Network or mDNS error"),
    PROXY_CONFIGURED("Video proxy configured"),
    CLIENT_CONNECTED("Client connected"),
    CLIENT_DISCONNECTED("Client disconnected"),
    PAIRING_VERIFIED("Pairing verified"),
    PAIRING_EVENT("Pairing event"),
    SESSION_EVENT("Session event"),
    AUDIO_EVENT("Audio event"),
    VIDEO_PLAY("Video playback started"),
    VIDEO_EVENT("Video event"),
    VIDEO_URL_REJECTED("Video URL rejected"),
    PHOTO_EVENT("Photo event"),
    BENCHMARK("Stream benchmark sample"),
    PLAYBACK_ERROR("Playback or stream error"),
}

internal data class LogEntry(val timestampMs: Long, val category: LogCategory)

/** Fail-safe allowlist mapping raw events to fixed categories with constant messages only. */
internal object PlaybackLogPolicy {
    const val FILE_HEADER = "# iScreen-log v2"
    const val EXPORT_HEADER = "# iScreen diagnostic logs (redacted, max 24h)"
    const val MAX_RETENTION_MS = 24L * 60L * 60L * 1000L
    const val MAX_FUTURE_SKEW_MS = 5L * 60L * 1000L
    const val DEFAULT_CAPACITY = 2000

    private val displayClock = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }

    private val categoryPrefixes: List<Pair<LogCategory, List<String>>> = listOf(
        LogCategory.SERVER_STARTED to listOf("Server started", "AirPlay 2 music listening"),
        LogCategory.SERVER_STOPPED to listOf("Server stopped"),
        LogCategory.SERVER_ERROR to listOf("Native init failed", "Failed to start"),
        LogCategory.NETWORK_ERROR to listOf("Network/mDNS error:"),
        LogCategory.PROXY_CONFIGURED to listOf("HLS video proxy:"),
        LogCategory.CLIENT_CONNECTED to listOf("Client connected", "AirPlay 2 connection accepted"),
        LogCategory.CLIENT_DISCONNECTED to listOf("Client disconnected", "AirPlay 2 connection closed", "Connection reset:", "AirPlay 2 connection rejected"),
        LogCategory.PAIRING_VERIFIED to listOf("AirPlay 2 pair-setup: M3 verified"),
        LogCategory.PAIRING_EVENT to listOf("AirPlay 2 pair-setup:", "AirPlay 2 rejected a request before pairing"),
        LogCategory.SESSION_EVENT to listOf("Audio mode", "Mirror mode", "AirPlay 2 capability:", "AirPlay 2 SETUP", "AirPlay 2 RECORD", "AirPlay 2 SET_PARAMETER", "AirPlay 2 TEARDOWN", "AirPlay 2 unsupported control method"),
        LogCategory.AUDIO_EVENT to listOf("Audio format:", "AirPlay 2 first audio output", "Track transition:"),
        LogCategory.VIDEO_PLAY to listOf("HLS video play", "Direct video play"),
        LogCategory.VIDEO_URL_REJECTED to listOf("Rejected unsafe"),
        LogCategory.VIDEO_EVENT to listOf("First direct video frame", "First mirror", "Video size:", "Video ended"),
        LogCategory.PHOTO_EVENT to listOf("Photo displayed", "Photo cache miss", "Photo rejected:"),
        LogCategory.BENCHMARK to listOf("fps="),
        LogCategory.PLAYBACK_ERROR to listOf("HLS video error:", "AirPlay 2 music unavailable:", "AirPlay 2 listener error:", "AirPlay 2 session error:", "AirPlay 2 stream error:"),
    )

    fun classify(raw: String): LogCategory? {
        if (raw.isBlank() || raw.any { it.isISOControl() } || raw.contains("://")) return null
        val msg = raw.trim()
        return categoryPrefixes.firstOrNull { (_, prefixes) -> prefixes.any(msg::startsWith) }?.first
    }

    fun isWithinRetention(ts: Long, nowMs: Long, maxRetentionMs: Long = MAX_RETENTION_MS): Boolean =
        ts > 0L && ts <= nowMs + MAX_FUTURE_SKEW_MS && nowMs - ts <= maxRetentionMs

    fun serialize(entry: LogEntry): String = "${entry.timestampMs}\t${entry.category.name}"

    fun parsePersisted(line: String, nowMs: Long, maxRetentionMs: Long = MAX_RETENTION_MS): LogEntry? {
        val parts = line.split('\t')
        if (parts.size != 2) return null
        val ts = parts[0].toLongOrNull() ?: return null
        if (!isWithinRetention(ts, nowMs, maxRetentionMs)) return null
        val category = runCatching { LogCategory.valueOf(parts[1]) }.getOrNull() ?: return null
        return LogEntry(ts, category)
    }

    fun formatEntry(entry: LogEntry): String =
        "${displayClock.get()!!.format(Date(entry.timestampMs))} [${entry.category.name}] ${entry.category.message}"

    fun formatExport(entries: List<LogEntry>): String = buildString {
        append(EXPORT_HEADER)
        entries.forEach { append('\n').append(formatEntry(it)) }
    }
}

/** Single-writer bounded, 24h-retained log storing timestamp + category enum only. */
internal class PlaybackLog(
    private val file: File,
    private val capacity: Int = PlaybackLogPolicy.DEFAULT_CAPACITY,
    private val retentionMs: Long = PlaybackLogPolicy.MAX_RETENTION_MS,
) {
    private val entries = ArrayDeque<LogEntry>()
    private val tempFile = File(file.parentFile ?: File("."), "${file.name}.tmp")
    private var discarded = 0
    private var headerWritten = false

    fun load(nowMs: Long = System.currentTimeMillis()): List<String> {
        entries.clear(); discarded = 0; headerWritten = false
        if (!file.exists()) return emptyList()
        var needsRewrite = false
        var legacy = false
        runCatching {
            file.bufferedReader().useLines { seq ->
                val it = seq.iterator()
                if (!it.hasNext() || it.next() != PlaybackLogPolicy.FILE_HEADER) { legacy = true; return@useLines }
                headerWritten = true
                while (it.hasNext()) {
                    val parsed = PlaybackLogPolicy.parsePersisted(it.next(), nowMs, retentionMs)
                    if (parsed == null) { needsRewrite = true; continue }
                    if (entries.size == capacity) { entries.removeFirst(); needsRewrite = true }
                    entries.addLast(parsed)
                }
            }
        }.onFailure { legacy = true }
        if (legacy) { clear(); return emptyList() }
        if (entries.isEmpty()) { deleteFiles(); headerWritten = false; return emptyList() }
        if (needsRewrite) persistFull()
        return entries.map(PlaybackLogPolicy::formatEntry)
    }

    fun append(rawMessage: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val pruned = pruneExpired(nowMs)
        val category = PlaybackLogPolicy.classify(rawMessage) ?: run { if (pruned) syncAfterPrune(); return false }
        val entry = LogEntry(nowMs, category)
        if (entries.size == capacity) { entries.removeFirst(); discarded++ }
        entries.addLast(entry)
        if (pruned || !headerWritten || discarded >= minOf(capacity, 256)) persistFull()
        else runCatching { file.parentFile?.mkdirs(); file.appendText("\n${PlaybackLogPolicy.serialize(entry)}") }
            .onFailure { persistFull() }
        return true
    }

    fun snapshotEntries(nowMs: Long = System.currentTimeMillis()): List<LogEntry> {
        if (pruneExpired(nowMs)) syncAfterPrune()
        return entries.toList()
    }

    fun snapshot(nowMs: Long = System.currentTimeMillis()): List<String> =
        snapshotEntries(nowMs).map(PlaybackLogPolicy::formatEntry)

    fun clear() { entries.clear(); discarded = 0; headerWritten = false; deleteFiles() }

    private fun pruneExpired(nowMs: Long): Boolean {
        val iter = entries.iterator()
        var removed = false
        while (iter.hasNext()) if (!PlaybackLogPolicy.isWithinRetention(iter.next().timestampMs, nowMs, retentionMs)) {
            iter.remove(); removed = true
        }
        return removed
    }

    private fun syncAfterPrune() {
        if (entries.isEmpty()) { headerWritten = false; discarded = 0; deleteFiles() } else persistFull()
    }

    private fun persistFull() {
        discarded = 0
        val payload = buildString {
            append(PlaybackLogPolicy.FILE_HEADER)
            entries.forEach { append('\n').append(PlaybackLogPolicy.serialize(it)) }
        }
        runCatching {
            file.parentFile?.mkdirs()
            tempFile.writeText(payload)
            if (!tempFile.renameTo(file)) { file.writeText(payload); tempFile.delete() }
            headerWritten = true
        }.onFailure { tempFile.delete() }
    }

    private fun deleteFiles() { runCatching { tempFile.delete() }; runCatching { file.delete() } }
}

/** Manages temporary log export files strictly inside cache/logs/ with short TTL cleanup. */
internal class LogExportStore(cacheDir: File, private val exportRetentionMs: Long = EXPORT_RETENTION_MS) {
    val logsDir: File = File(cacheDir, "logs")
    private val legacyExportFile: File = File(cacheDir, LEGACY_EXPORT_NAME)
    private val fileClock = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US)
    }

    fun writeExport(entries: List<LogEntry>, nowMs: Long = System.currentTimeMillis()): File? {
        if (entries.isEmpty()) return null
        purgeExpired(nowMs)
        return runCatching {
            logsDir.mkdirs()
            val target = File(logsDir, "iscreen-logs-${fileClock.get()!!.format(Date(nowMs))}.txt")
            check(inLogsDir(target)) { "Export path escaped cache/logs" }
            target.writeText(PlaybackLogPolicy.formatExport(entries))
            target.setLastModified(nowMs)
            target
        }.getOrNull()
    }

    fun purgeExpired(nowMs: Long = System.currentTimeMillis()) {
        runCatching { if (legacyExportFile.exists()) legacyExportFile.delete() }
        logsDir.listFiles()?.forEach { f ->
            runCatching { if (inLogsDir(f) && f.isFile && (nowMs - f.lastModified()).let { it < 0L || it >= exportRetentionMs }) f.delete() }
        }
    }

    fun delete(file: File) { runCatching { if (inLogsDir(file)) file.delete() } }

    fun purgeAll() {
        runCatching { if (legacyExportFile.exists()) legacyExportFile.delete() }
        logsDir.listFiles()?.forEach { f -> runCatching { if (inLogsDir(f)) f.deleteRecursively() } }
    }

    private fun inLogsDir(file: File): Boolean =
        runCatching { file.canonicalPath.startsWith(logsDir.canonicalPath + File.separator) }.getOrDefault(false)

    companion object {
        const val LEGACY_EXPORT_NAME = "airplay_logs.txt"
        const val EXPORT_RETENTION_MS = 10L * 60L * 1000L
    }
}
