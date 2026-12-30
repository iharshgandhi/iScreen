package io.github.seancheung.airplayer.music

import com.dd.plist.*
import io.github.seancheung.airplayer.security.ReceiverAccess
import java.io.Closeable
import java.io.EOFException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

internal class MusicReceiver(
    private val name: String,
    private val id: String,
    private val newSink: () -> MusicSink,
    private val log: (String) -> Unit,
    private val onSessionEnded: (() -> Unit)? = null,
    private val onMetadata: ((ByteArray) -> Unit)? = null,
    private val onCoverArt: ((ByteArray) -> Unit)? = null,
    private val onProgress: ((Long, Long, Long) -> Unit)? = null,
    private val onDacpId: ((String, String) -> Unit)? = null,
    private val requestAccess: (peer: String, connection: Long) -> Boolean = ReceiverAccess::request,
    private val closeAccess: (connection: Long) -> Unit = ReceiverAccess::close
) : Closeable {
    private val listener = ServerSocket(0, 4)
    private val clients = mutableMapOf<Socket, Long>()
    private val playing = AtomicBoolean()
    private val minValidGeneration = AtomicLong()
    @Volatile private var volume = 0f
    val port get() = listener.localPort
    val records = mapOf("deviceid" to id, "features" to "0x200,0x40", "model" to "AirPlayer",
        "srcvers" to "366.0", "protovers" to "1.1", "flags" to "0x4", "pw" to "false")

    fun start() {
        thread(name = "AirPlay2-listen", isDaemon = true) {
            while (!listener.isClosed) {
                val socket = try { listener.accept() } catch (e: java.io.IOException) {
                    if (!listener.isClosed) log("AirPlay 2 listener error: ${e.javaClass.simpleName}")
                    break
                }
                synchronized(clients) {
                    if (listener.isClosed || clients.size >= 4) {
                        if (!listener.isClosed) log("AirPlay 2 connection rejected: max clients")
                        socket.close()
                    } else {
                        val acceptedGeneration = minValidGeneration.get()
                        val connectionId = nextConnectionId()
                        clients[socket] = connectionId
                        val active = clients.size
                        log("AirPlay 2 connection accepted (active=$active)")
                        thread(name = "AirPlay2-control", isDaemon = true) {
                            try { socket.use { session(it, acceptedGeneration, connectionId) } }
                            catch (_: EOFException) { }
                            catch (e: Exception) {
                                if (!listener.isClosed) log("AirPlay 2 session error: ${e.javaClass.simpleName}")
                            }
                            finally {
                                synchronized(clients) { clients.remove(socket) }
                                if (!listener.isClosed) log("AirPlay 2 connection closed")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun session(socket: Socket, sessionGen: Long, connectionId: Long) {
        socket.soTimeout = 15000
        fun isSessionCurrent() = sessionGen == minValidGeneration.get()
        val peer = socket.inetAddress?.hostAddress?.takeIf { it.isNotBlank() } ?: "Unknown device"
        val wire = MusicWire(socket)
        var pairing: PairSetup? = null
        var authenticated = false
        var accessRequested = false
        var accessGranted = false
        var stream: MusicStream? = null
        var sink: MusicSink? = null
        var clockReady = false
        var ownsOutput = false
        var audioReady = false
        var lastDacpId = ""
        var lastActiveRemote = ""
        var forwardedSessionState = false

        fun ensureAccess(): Boolean {
            if (accessGranted) return true
            if (!isSessionCurrent() || socket.isClosed || listener.isClosed) return false
            accessRequested = true
            val allowed = requestAccess(peer, connectionId)
            if (!allowed || !isSessionCurrent() || socket.isClosed || listener.isClosed) return false
            accessGranted = true
            return true
        }

        try {
            while (!socket.isClosed) {
                val r = wire.request()
                val requiresAccess = authenticated && when {
                    r.method == "SETUP" -> true
                    r.method == "RECORD" -> true
                    r.method == "POST" && r.path == "/feedback" -> true
                    r.method == "GET_PARAMETER" -> true
                    r.method == "SET_PARAMETER" -> true
                    else -> false
                }
                if (requiresAccess && !ensureAccess()) {
                    log("AirPlay 2 access denied")
                    wire.reply(r, status = "403 Forbidden")
                    return
                }
                if (authenticated && accessGranted && r.method != "TEARDOWN") {
                    val reqDacpId = r.headers["dacp-id"]?.trim()?.take(MAX_HEADER_LEN).orEmpty()
                    val reqActiveRemote = r.headers["active-remote"]?.trim()?.take(MAX_HEADER_LEN).orEmpty()
                    if ((reqDacpId.isNotEmpty() || reqActiveRemote.isNotEmpty()) &&
                        (reqDacpId != lastDacpId || reqActiveRemote != lastActiveRemote)
                    ) {
                        if (reqDacpId.isNotEmpty()) lastDacpId = reqDacpId
                        if (reqActiveRemote.isNotEmpty()) lastActiveRemote = reqActiveRemote
                        if (lastDacpId.isNotEmpty() && isSessionCurrent()) {
                            forwardedSessionState = true
                            onDacpId?.invoke(lastDacpId, lastActiveRemote)
                        }
                    }
                }
                when {
                    r.method == "OPTIONS" -> {
                        log("AirPlay 2 capability: OPTIONS (auth=$authenticated)")
                        wire.reply(r, extraHeaders = mapOf("Public" to PUBLIC_METHODS))
                    }
                    r.method == "GET" && r.path == "/info" -> {
                        log("AirPlay 2 capability: GET /info (auth=$authenticated)")
                        wire.reply(r, plist(
                            "deviceID" to id, "name" to name, "model" to "AirPlayer",
                            "features" to ((1L shl 38) or 512), "sourceVersion" to "366.0", "initialVolume" to volume.toDouble()))
                    }
                    !authenticated && r.method == "POST" && r.path == "/pair-setup" -> {
                        val fields = readTlv(r.body)
                        val state = fields[6]?.singleOrNull()?.toInt()
                        when (state) {
                            1 -> {
                                if (fields[19]?.firstOrNull() != 16.toByte() || pairing != null) {
                                    log("AirPlay 2 pair-setup: rejected M1 (flags=${fields[19]?.firstOrNull()?.toInt()}, inProgress=${pairing != null})")
                                    wire.reply(r, status = "400 Bad Request")
                                    return
                                }
                                log("AirPlay 2 pair-setup: M1 challenge")
                                pairing = PairSetup()
                                wire.reply(r, pairing.challenge(), "application/octet-stream")
                            }
                            3 -> {
                                val current = pairing
                                if (current == null) {
                                    log("AirPlay 2 pair-setup: rejected M3 (no active pairing)")
                                    wire.reply(r, status = "400 Bad Request")
                                    return
                                }
                                val (reply, secret) = current.finish(fields)
                                wire.reply(r, reply, "application/octet-stream")
                                wire.secure(secret)
                                authenticated = true
                                pairing = null
                                log("AirPlay 2 pair-setup: M3 verified, session secured")
                            }
                            else -> {
                                log("AirPlay 2 pair-setup: unsupported state=$state")
                                wire.reply(r, status = "400 Bad Request")
                                return
                            }
                        }
                    }
                    !authenticated -> {
                        log("AirPlay 2 rejected a request before pairing")
                        wire.reply(r, status = "403 Forbidden")
                        return
                    }
                    r.method == "SETUP" -> {
                        val req = BinaryPropertyListParser.parse(r.body) as? NSDictionary
                        if (req == null) {
                            log("AirPlay 2 SETUP rejected: invalid plist")
                            wire.reply(r, status = "400 Bad Request")
                            return
                        }
                        val streams = req.objectForKey("streams") as? NSArray
                        if (streams == null) {
                            val timingProto = req.objectForKey("timingProtocol")?.toString()?.take(16) ?: "missing"
                            if (clockReady) {
                                log("AirPlay 2 SETUP timing rejected: clock already ready")
                                wire.reply(r, status = "455 Method Not Valid in This State")
                                return
                            }
                            if (timingProto != "NTP") {
                                log("AirPlay 2 SETUP unsupported timing protocol (expected NTP)")
                                wire.reply(r, status = "415 Unsupported Media Type")
                                return
                            }
                            val timingPort = req.portOrNull("timingPort")
                            if (timingPort == null) {
                                log("AirPlay 2 SETUP timing rejected: invalid timingPort")
                                wire.reply(r, status = "400 Bad Request")
                                return
                            }
                            if (!playing.compareAndSet(false, true)) {
                                log("AirPlay 2 SETUP timing rejected: output busy")
                                wire.reply(r, status = "453 Not Enough Bandwidth")
                                return
                            }
                            ownsOutput = true
                            val rawSink = newSink()
                            val guardedSink = object : MusicSink {
                                override fun play(alac: ByteArray) {
                                    if (isSessionCurrent()) rawSink.play(alac)
                                }
                                override fun volume(db: Float) {
                                    if (isSessionCurrent()) rawSink.volume(db)
                                }
                                override fun close() = rawSink.close()
                            }
                            sink = guardedSink
                            guardedSink.volume(volume)
                            stream = MusicStream(socket.inetAddress, guardedSink) { e ->
                                if (!listener.isClosed) log("AirPlay 2 stream error: ${e.javaClass.simpleName}")
                                try { socket.close() } catch (_: java.io.IOException) { }
                            }
                            stream.startClock(timingPort)
                            clockReady = true
                            log("AirPlay 2 SETUP timing: protocol=NTP")
                            wire.reply(r, plist("timingPort" to stream.timingPort))
                        } else {
                            if (!clockReady || audioReady) {
                                log("AirPlay 2 SETUP stream rejected: state(clockReady=$clockReady, audioReady=$audioReady)")
                                wire.reply(r, status = "455 Method Not Valid in This State")
                                return
                            }
                            if (streams.count() != 1) {
                                log("AirPlay 2 SETUP unsupported streams count=${streams.count()} (expected 1)")
                                wire.reply(r, status = "415 Unsupported Media Type")
                                return
                            }
                            val format = streams.objectAtIndex(0) as? NSDictionary
                            if (format == null) {
                                log("AirPlay 2 SETUP stream rejected: invalid stream entry")
                                wire.reply(r, status = "400 Bad Request")
                                return
                            }
                            val type = format.numOrNull("type")
                            val ct = format.numOrNull("ct")
                            val audioFormat = format.numOrNull("audioFormat")
                            val sr = format.numOrNull("sr")
                            val spf = format.numOrNull("spf")
                            if (type != 96 || ct != 2 || audioFormat != 0x40000 || sr != 44100 || spf != 352) {
                                log("AirPlay 2 SETUP unsupported stream: type=$type ct=$ct audioFormat=${audioFormat?.let { "0x${it.toString(16)}" }} sr=$sr spf=$spf")
                                wire.reply(r, status = "415 Unsupported Media Type")
                                return
                            }
                            val key = (format.objectForKey("shk") as? NSData)?.bytes()
                            val dataPort = format.portOrNull("dataPort")
                            val controlPort = format.portOrNull("controlPort")
                            if (key == null || key.size != 32 || dataPort == null || controlPort == null) {
                                log("AirPlay 2 SETUP stream rejected: invalid key/ports")
                                wire.reply(r, status = "400 Bad Request")
                                return
                            }
                            val receiver = requireNotNull(stream)
                            receiver.startAudio(key, dataPort, controlPort)
                            audioReady = true
                            log("AirPlay 2 SETUP stream: type=96 ct=2(ALAC) sr=44100 spf=352")
                            val result = dictionary("type" to 96, "dataPort" to receiver.data.localPort,
                                "controlPort" to receiver.control.localPort)
                            wire.reply(r, plist("streams" to NSArray(result)))
                        }
                    }
                    r.method == "RECORD" -> {
                        if (!clockReady) {
                            log("AirPlay 2 RECORD rejected: clock not ready")
                            wire.reply(r, status = "455 Method Not Valid in This State")
                            return
                        }
                        log("AirPlay 2 RECORD")
                        wire.reply(r)
                    }
                    r.method == "POST" && r.path == "/feedback" -> wire.reply(r)
                    r.method == "GET_PARAMETER" -> wire.reply(r, "volume: $volume\r\n".toByteArray(), "text/parameters")
                    r.method == "SET_PARAMETER" -> {
                        val contentType = r.headers["content-type"]?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                        when {
                            contentType == "text/parameters" -> {
                                if (r.body.size > MAX_TEXT_PARAM_BYTES) {
                                    log("AirPlay 2 SET_PARAMETER rejected: text/parameters too large (${r.body.size})")
                                    wire.reply(r, status = "413 Payload Too Large")
                                    return
                                }
                                val text = r.body.decodeToString()
                                val volLine = text.lineSequence().firstOrNull { it.startsWith("volume:") }
                                if (volLine != null) {
                                    val db = volLine.substringAfter(':').trim().toFloatOrNull()
                                    if (db == null || db !in -144f..0f) {
                                        log("AirPlay 2 SET_PARAMETER rejected: invalid volume")
                                        wire.reply(r, status = "400 Bad Request")
                                        return
                                    }
                                    volume = db
                                    sink?.volume(db)
                                }
                                val progLine = text.lineSequence().firstOrNull { it.startsWith("progress:") }
                                if (progLine != null) {
                                    val parts = progLine.substringAfter(':').trim().split('/')
                                    if (parts.size == 3) {
                                        val start = parts[0].trim().toLongOrNull()
                                        val curr = parts[1].trim().toLongOrNull()
                                        val end = parts[2].trim().toLongOrNull()
                                        if (start != null && curr != null && end != null && isSessionCurrent()) {
                                            forwardedSessionState = true
                                            onProgress?.invoke(start, curr, end)
                                        }
                                    }
                                }
                            }
                            contentType == "application/x-dmap-tagged" -> {
                                if (r.body.size > MAX_METADATA_BYTES) {
                                    log("AirPlay 2 SET_PARAMETER rejected: metadata too large (${r.body.size})")
                                    wire.reply(r, status = "413 Payload Too Large")
                                    return
                                }
                                if (r.body.isNotEmpty() && isSessionCurrent()) {
                                    forwardedSessionState = true
                                    onMetadata?.invoke(r.body)
                                }
                            }
                            contentType.startsWith("image/") -> {
                                if (r.body.size > MAX_COVER_ART_BYTES) {
                                    log("AirPlay 2 SET_PARAMETER rejected: cover art too large (${r.body.size})")
                                    wire.reply(r, status = "413 Payload Too Large")
                                    return
                                }
                                if (contentType != "image/none" && r.body.isNotEmpty() && isSessionCurrent()) {
                                    forwardedSessionState = true
                                    onCoverArt?.invoke(r.body)
                                }
                            }
                        }
                        wire.reply(r)
                    }
                    r.method == "TEARDOWN" -> {
                        log("AirPlay 2 TEARDOWN")
                        wire.reply(r)
                        return
                    }
                    else -> {
                        log("AirPlay 2 unsupported control method")
                        wire.reply(r, status = "501 Not Implemented")
                    }
                }
            }
        } finally {
            try {
                try { if (stream != null) stream.close() else sink?.close() }
                finally {
                    if (ownsOutput) playing.set(false)
                    if (accessGranted && (ownsOutput || forwardedSessionState) && isSessionCurrent()) onSessionEnded?.invoke()
                }
            } finally {
                if (accessRequested) closeAccess(connectionId)
            }
        }
    }

    /**
     * Stops any active AirPlay 2 music session and suppresses its in-flight callbacks,
     * without stopping the listening server socket.
     */
    fun stopActiveSession() {
        val snapshot = synchronized(clients) {
            minValidGeneration.incrementAndGet()
            clients.entries.map { it.key to it.value }
        }
        snapshot.forEach { (socket, connectionId) ->
            runCatching { closeAccess(connectionId) }
            runCatching { socket.close() }
        }
    }

    override fun close() {
        minValidGeneration.incrementAndGet()
        listener.close()
        val snapshot = synchronized(clients) { clients.entries.map { it.key to it.value } }
        snapshot.forEach { (socket, connectionId) ->
            runCatching { closeAccess(connectionId) }
            runCatching { socket.close() }
        }
    }

    private fun NSDictionary.numOrNull(key: String) = (objectForKey(key) as? NSNumber)?.intValue()
    private fun NSDictionary.portOrNull(key: String) = numOrNull(key)?.takeIf { it in 1..65535 }
    private fun dictionary(vararg items: Pair<String, Any>) = NSDictionary().apply {
        items.forEach { (key, value) -> put(key, value) }
    }
    private fun plist(vararg items: Pair<String, Any>) = BinaryPropertyListWriter.writeToArray(dictionary(*items))

    companion object {
        private val connectionIds = AtomicLong(0L)
        internal fun nextConnectionId(): Long =
            connectionIds.updateAndGet { if (it <= Long.MIN_VALUE + 1L) -1L else it - 1L }

        private const val PUBLIC_METHODS = "GET, POST, OPTIONS, SETUP, RECORD, GET_PARAMETER, SET_PARAMETER, TEARDOWN"
        private const val MAX_HEADER_LEN = 128
        private const val MAX_TEXT_PARAM_BYTES = 4096
        private const val MAX_METADATA_BYTES = 64 * 1024
        private const val MAX_COVER_ART_BYTES = 1 shl 20
    }
}
