package io.github.seancheung.airplayer.music

import com.dd.plist.BinaryPropertyListParser
import com.dd.plist.BinaryPropertyListWriter
import com.dd.plist.NSDictionary
import io.github.seancheung.airplayer.Prefs
import io.github.seancheung.airplayer.security.AccessGate
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicReceiverTest {

    private class SentinelMusicSink(private val createdCount: AtomicInteger) : MusicSink {
        init {
            createdCount.incrementAndGet()
        }

        override fun play(alac: ByteArray) = Unit
        override fun volume(db: Float) = Unit
        override fun close() = Unit
    }

    private data class RtspResponse(
        val statusLine: String,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    @Test
    fun getInfoMatchesTheNameAndDnsSdIdentityOfTheMusicService() {
        val sinkCount = AtomicInteger(0)
        val configuredName = "iScreen Living Room"
        val configuredId = "11:22:33:44:55:66"

        MusicReceiver(
            name = configuredName,
            id = configuredId,
            newSink = { SentinelMusicSink(sinkCount) },
            log = {}
        ).use { receiver ->
            receiver.start()
            assertEquals(configuredId, receiver.records["deviceid"])
            assertEquals("false", receiver.records["pw"])

            connectLoopback(receiver.port).use { socket ->
                val input = DataInputStream(socket.getInputStream().buffered())
                val response = sendRequest(socket, input, "GET", "/info", cseq = 7)

                assertEquals("RTSP/1.0 200 OK", response.statusLine)
                assertEquals("7", response.headers["cseq"])

                val info = BinaryPropertyListParser.parse(response.body) as? NSDictionary
                assertNotNull("Expected binary plist dictionary in GET /info body", info)
                val deviceId = info!!.objectForKey("deviceID")?.toString()
                val name = info.objectForKey("name")?.toString()

                assertEquals(configuredId, deviceId)
                assertEquals(configuredName, name)
                assertEquals(receiver.records["deviceid"], deviceId)
                assertEquals(0, sinkCount.get())
            }
        }
    }

    @Test
    fun optionsSucceedsWithPublicHeaderPreservesCSeqAndAllowsFollowUpGetInfoOnSameSocket() {
        val sinkCount = AtomicInteger(0)
        val configuredName = "iScreen Bedroom"
        val configuredId = "AA:BB:CC:DD:EE:01"

        MusicReceiver(
            name = configuredName,
            id = configuredId,
            newSink = { SentinelMusicSink(sinkCount) },
            log = {}
        ).use { receiver ->
            receiver.start()

            connectLoopback(receiver.port).use { socket ->
                val input = DataInputStream(socket.getInputStream().buffered())

                val options1 = sendRequest(socket, input, "OPTIONS", "*", cseq = 42)
                assertEquals("RTSP/1.0 200 OK", options1.statusLine)
                assertEquals("42", options1.headers["cseq"])
                val publicMethods = options1.headers["public"]
                assertNotNull("Expected Public header on OPTIONS reply", publicMethods)
                val advertised = publicMethods!!.split(',').map { it.trim() }.toSet()
                assertTrue(advertised.containsAll(listOf("GET", "POST", "OPTIONS", "SETUP", "TEARDOWN")))

                val infoReply = sendRequest(socket, input, "GET", "/info", cseq = 43)
                assertEquals("RTSP/1.0 200 OK", infoReply.statusLine)
                assertEquals("43", infoReply.headers["cseq"])
                val info = BinaryPropertyListParser.parse(infoReply.body) as NSDictionary
                assertEquals(configuredId, info.objectForKey("deviceID")?.toString())
                assertEquals(configuredName, info.objectForKey("name")?.toString())

                val options2 = sendRequest(socket, input, "OPTIONS", "*", cseq = 44)
                assertEquals("RTSP/1.0 200 OK", options2.statusLine)
                assertEquals("44", options2.headers["cseq"])
                assertEquals(0, sinkCount.get())
            }
        }
    }

    @Test
    fun unauthenticatedSetupIsRejectedAndCannotCreateSink() {
        val sinkCount = AtomicInteger(0)

        MusicReceiver(
            name = "iScreen Guard",
            id = "AA:BB:CC:DD:EE:02",
            newSink = { SentinelMusicSink(sinkCount) },
            log = {}
        ).use { receiver ->
            receiver.start()

            val setupPlist = NSDictionary().apply {
                put("timingProtocol", "NTP")
                put("timingPort", 50000)
            }
            val body = BinaryPropertyListWriter.writeToArray(setupPlist)

            connectLoopback(receiver.port).use { socket ->
                val input = DataInputStream(socket.getInputStream().buffered())
                val response = sendRequest(
                    socket = socket,
                    input = input,
                    method = "SETUP",
                    path = "rtsp://127.0.0.1/1",
                    cseq = 3,
                    contentType = "application/x-apple-binary-plist",
                    body = body
                )

                assertEquals("RTSP/1.0 403 Forbidden", response.statusLine)
                assertEquals("3", response.headers["cseq"])
                assertEquals(0, sinkCount.get())
                assertEquals(-1, input.read())
            }
        }
    }

    @Test
    fun newReceiverDefaultsToPinFree() = assertFalse(Prefs.DEF_REQUIRE_PIN)

    @Test
    fun authenticatedSessionForwardsMetadataCoverArtProgressDacpAndEndsCleanly() {
        val metaRef = AtomicReference<ByteArray?>()
        val artRef = AtomicReference<ByteArray?>()
        val progressRef = AtomicReference<Triple<Long, Long, Long>?>()
        val dacpRef = AtomicReference<Pair<String, String>?>()
        val ended = CountDownLatch(1)

        MusicReceiver(
            name = "iScreen Music",
            id = "AA:BB:CC:DD:EE:10",
            newSink = { SentinelMusicSink(AtomicInteger()) },
            log = {},
            onSessionEnded = { ended.countDown() },
            onMetadata = { metaRef.set(it) },
            onCoverArt = { artRef.set(it) },
            onProgress = { s, c, e -> progressRef.set(Triple(s, c, e)) },
            onDacpId = { d, r -> dacpRef.set(d to r) },
            requestAccess = { _, _ -> true },
            closeAccess = {}
        ).use { receiver ->
            receiver.start()
            connectLoopback(receiver.port).use { socket ->
                val client = SecureTestClient(socket)
                client.pairTransient()

                val dmapBytes = byteArrayOf(0x6d, 0x69, 0x6e, 0x6d, 0x00, 0x00, 0x00, 0x04, 0x54, 0x65, 0x73, 0x74)
                val artBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())

                val metaReply = client.request(
                    method = "SET_PARAMETER",
                    path = "rtsp://localhost/1",
                    cseq = 10,
                    contentType = "application/x-dmap-tagged",
                    extraHeaders = mapOf(
                        "DACP-ID" to "1234567890ABCDEF",
                        "Active-Remote" to "987654321"
                    ),
                    body = dmapBytes
                )
                assertEquals("RTSP/1.0 200 OK", metaReply.statusLine)

                val artReply = client.request(
                    method = "SET_PARAMETER",
                    path = "rtsp://localhost/1",
                    cseq = 11,
                    contentType = "image/jpeg",
                    body = artBytes
                )
                assertEquals("RTSP/1.0 200 OK", artReply.statusLine)

                val progReply = client.request(
                    method = "SET_PARAMETER",
                    path = "rtsp://localhost/1",
                    cseq = 12,
                    contentType = "text/parameters",
                    body = "progress: 100/44200/441100\r\n".toByteArray(Charsets.US_ASCII)
                )
                assertEquals("RTSP/1.0 200 OK", progReply.statusLine)

                assertEquals("1234567890ABCDEF" to "987654321", dacpRef.get())
                assertArrayEquals(dmapBytes, metaRef.get())
                assertArrayEquals(artBytes, artRef.get())
                assertEquals(Triple(100L, 44200L, 441100L), progressRef.get())

                val teardown = client.request(method = "TEARDOWN", path = "rtsp://localhost/1", cseq = 13)
                assertEquals("RTSP/1.0 200 OK", teardown.statusLine)
                assertTrue("Expected onSessionEnded after TEARDOWN", ended.await(2, TimeUnit.SECONDS))
            }
        }
    }

    @Test
    fun oversizedSetParameterPayloadsAreRejected() {
        val metaCount = AtomicInteger()
        val progressCount = AtomicInteger()

        MusicReceiver(
            name = "iScreen Music",
            id = "AA:BB:CC:DD:EE:11",
            newSink = { SentinelMusicSink(AtomicInteger()) },
            log = {},
            onMetadata = { metaCount.incrementAndGet() },
            onProgress = { _, _, _ -> progressCount.incrementAndGet() },
            requestAccess = { _, _ -> true },
            closeAccess = {}
        ).use { receiver ->
            receiver.start()
            connectLoopback(receiver.port).use { socket ->
                val client = SecureTestClient(socket)
                client.pairTransient()

                val bigText = ("progress: 1/2/3\r\n" + "x".repeat(4100)).toByteArray(Charsets.US_ASCII)
                val textReply = client.request(
                    method = "SET_PARAMETER",
                    path = "rtsp://localhost/1",
                    cseq = 20,
                    contentType = "text/parameters",
                    body = bigText
                )
                assertEquals("RTSP/1.0 413 Payload Too Large", textReply.statusLine)
                assertEquals(0, progressCount.get())
            }

            connectLoopback(receiver.port).use { socket ->
                val client = SecureTestClient(socket)
                client.pairTransient()

                val bigMeta = ByteArray(64 * 1024 + 1) { 0x41 }
                val metaReply = client.request(
                    method = "SET_PARAMETER",
                    path = "rtsp://localhost/1",
                    cseq = 21,
                    contentType = "application/x-dmap-tagged",
                    body = bigMeta
                )
                assertEquals("RTSP/1.0 413 Payload Too Large", metaReply.statusLine)
                assertEquals(0, metaCount.get())
            }
        }
    }

    @Test
    fun stopActiveSessionDisconnectsClientWithoutStoppingListenerAndSuppressesStaleCallbacks() {
        val endedCount = AtomicInteger()
        val metaCount = AtomicInteger()

        MusicReceiver(
            name = "iScreen Music",
            id = "AA:BB:CC:DD:EE:22",
            newSink = { SentinelMusicSink(AtomicInteger()) },
            log = {},
            onSessionEnded = { endedCount.incrementAndGet() },
            onMetadata = { metaCount.incrementAndGet() },
            requestAccess = { _, _ -> true },
            closeAccess = {}
        ).use { receiver ->
            receiver.start()

            connectLoopback(receiver.port).use { socket ->
                val client = SecureTestClient(socket)
                client.pairTransient()

                val dmapBytes = byteArrayOf(0x6d, 0x69, 0x6e, 0x6d, 0x00, 0x00, 0x00, 0x01, 0x41)
                val firstMeta = client.request(
                    method = "SET_PARAMETER",
                    path = "rtsp://localhost/1",
                    cseq = 1,
                    contentType = "application/x-dmap-tagged",
                    body = dmapBytes
                )
                assertEquals("RTSP/1.0 200 OK", firstMeta.statusLine)
                assertEquals(1, metaCount.get())

                // Stopping active session must close the active client and suppress its onSessionEnded callback
                receiver.stopActiveSession()

                var closed = false
                for (i in 0 until 20) {
                    try {
                        client.request(method = "OPTIONS", path = "*", cseq = 2 + i)
                        Thread.sleep(25)
                    } catch (_: Exception) {
                        closed = true
                        break
                    }
                }
                assertTrue("Expected active client socket to be closed by stopActiveSession()", closed)
                Thread.sleep(50)
                assertEquals(0, endedCount.get())
            }

            // Listener must still be running and accept a new client session
            connectLoopback(receiver.port).use { socket ->
                val client = SecureTestClient(socket)
                client.pairTransient()
                val ended = CountDownLatch(1)
                // Verify OPTIONS and TEARDOWN work on the new session
                val options = client.request(method = "OPTIONS", path = "*", cseq = 10)
                assertEquals("RTSP/1.0 200 OK", options.statusLine)
                // A probe alone does not own playback. Forward actual state before teardown.
                val metadata = client.request(
                    method = "SET_PARAMETER", path = "rtsp://localhost/1", cseq = 11,
                    contentType = "application/x-dmap-tagged",
                    body = byteArrayOf(0x6d, 0x69, 0x6e, 0x6d, 0, 0, 0, 1, 0x42)
                )
                assertEquals("RTSP/1.0 200 OK", metadata.statusLine)
                assertEquals(2, metaCount.get())
                val teardown = client.request(method = "TEARDOWN", path = "rtsp://localhost/1", cseq = 12)
                assertEquals("RTSP/1.0 200 OK", teardown.statusLine)
                // endedCount should increment once for the new session's TEARDOWN
                for (i in 0 until 40) {
                    if (endedCount.get() >= 1) {
                        ended.countDown()
                        break
                    }
                    Thread.sleep(25)
                }
                assertTrue("Expected new session to complete normally after stopActiveSession()", ended.await(1, TimeUnit.SECONDS))
            }
        }
    }

    @Test
    fun unauthenticatedRequestsNeverInvokeAccessGate() {
        val requests = AtomicInteger()
        val closes = AtomicInteger()

        MusicReceiver(
            name = "iScreen Guard",
            id = "AA:BB:CC:DD:EE:30",
            newSink = { SentinelMusicSink(AtomicInteger()) },
            log = {},
            requestAccess = { _, _ -> requests.incrementAndGet(); true },
            closeAccess = { closes.incrementAndGet() }
        ).use { receiver ->
            receiver.start()
            connectLoopback(receiver.port).use { socket ->
                val input = DataInputStream(socket.getInputStream().buffered())
                assertEquals("RTSP/1.0 200 OK", sendRequest(socket, input, "OPTIONS", "*", cseq = 1).statusLine)
                assertEquals("RTSP/1.0 200 OK", sendRequest(socket, input, "GET", "/info", cseq = 2).statusLine)
                assertEquals("RTSP/1.0 403 Forbidden", sendRequest(socket, input, "SETUP", "rtsp://127.0.0.1/1", cseq = 3).statusLine)
            }
            Thread.sleep(50)
            assertEquals(0, requests.get())
            assertEquals(0, closes.get())
        }
    }

    @Test
    fun deniedMusicSessionBlocksTakeoverControlsMetadataOutputAndReleasesNegativeId() {
        val sinkCount = AtomicInteger()
        val metaCount = AtomicInteger()
        val artCount = AtomicInteger()
        val progressCount = AtomicInteger()
        val dacpCount = AtomicInteger()
        val endedCount = AtomicInteger()
        val requestedIds = CopyOnWriteArrayList<Long>()
        val closedIds = CopyOnWriteArrayList<Long>()
        val closedLatch = CountDownLatch(1)

        MusicReceiver(
            name = "iScreen Guard",
            id = "AA:BB:CC:DD:EE:31",
            newSink = { SentinelMusicSink(sinkCount) },
            log = {},
            onSessionEnded = { endedCount.incrementAndGet() },
            onMetadata = { metaCount.incrementAndGet() },
            onCoverArt = { artCount.incrementAndGet() },
            onProgress = { _, _, _ -> progressCount.incrementAndGet() },
            onDacpId = { _, _ -> dacpCount.incrementAndGet() },
            requestAccess = { _, id ->
                requestedIds.add(id)
                false
            },
            closeAccess = { id ->
                closedIds.add(id)
                closedLatch.countDown()
            }
        ).use { receiver ->
            receiver.start()
            connectLoopback(receiver.port).use { socket ->
                val client = SecureTestClient(socket)
                client.pairTransient()

                // Authenticated OPTIONS / GET /info must neither prompt nor leak DACP-ID.
                val options = client.request(
                    method = "OPTIONS",
                    path = "*",
                    cseq = 3,
                    extraHeaders = mapOf("DACP-ID" to "DEADBEEF", "Active-Remote" to "42")
                )
                assertEquals("RTSP/1.0 200 OK", options.statusLine)
                assertEquals(0, requestedIds.size)
                assertEquals(0, dacpCount.get())

                val setupPlist = NSDictionary().apply {
                    put("timingProtocol", "NTP")
                    put("timingPort", 50000)
                }
                val setupReply = client.request(
                    method = "SETUP",
                    path = "rtsp://localhost/1",
                    cseq = 4,
                    contentType = "application/x-apple-binary-plist",
                    extraHeaders = mapOf("DACP-ID" to "DEADBEEF", "Active-Remote" to "42"),
                    body = BinaryPropertyListWriter.writeToArray(setupPlist)
                )
                assertEquals("RTSP/1.0 403 Forbidden", setupReply.statusLine)
            }

            assertTrue("Expected closeAccess in finally", closedLatch.await(2, TimeUnit.SECONDS))
            assertEquals(1, requestedIds.size)
            assertTrue("Expected negative connection ID", requestedIds[0] < 0L)
            assertEquals(requestedIds, closedIds)
            assertEquals(0, sinkCount.get())
            assertEquals(0, metaCount.get())
            assertEquals(0, artCount.get())
            assertEquals(0, progressCount.get())
            assertEquals(0, dacpCount.get())
            assertEquals(0, endedCount.get())
        }
    }

    @Test
    fun deniedSetParameterAndTeardownDoNotInvokeCallbacksOrLeakVolume() {
        val metaCount = AtomicInteger()
        val dacpCount = AtomicInteger()
        val endedCount = AtomicInteger()
        val requestedIds = CopyOnWriteArrayList<Long>()
        val closedIds = CopyOnWriteArrayList<Long>()
        val closedLatch = CountDownLatch(2)

        MusicReceiver(
            name = "iScreen Guard",
            id = "AA:BB:CC:DD:EE:32",
            newSink = { SentinelMusicSink(AtomicInteger()) },
            log = {},
            onSessionEnded = { endedCount.incrementAndGet() },
            onMetadata = { metaCount.incrementAndGet() },
            onDacpId = { _, _ -> dacpCount.incrementAndGet() },
            requestAccess = { _, id -> requestedIds.add(id); false },
            closeAccess = { id ->
                closedIds.add(id)
                closedLatch.countDown()
            }
        ).use { receiver ->
            receiver.start()

            // Session 1: TEARDOWN alone after pairing does not prompt or emit session ended.
            connectLoopback(receiver.port).use { socket ->
                val client = SecureTestClient(socket)
                client.pairTransient()
                val teardown = client.request(method = "TEARDOWN", path = "rtsp://localhost/1", cseq = 3)
                assertEquals("RTSP/1.0 200 OK", teardown.statusLine)
            }
            Thread.sleep(50)
            assertEquals(0, requestedIds.size)
            assertEquals(0, endedCount.get())

            // Session 2: SET_PARAMETER denied -> 403, no metadata/dacp, distinct negative ID released.
            connectLoopback(receiver.port).use { socket ->
                val client = SecureTestClient(socket)
                client.pairTransient()
                val reply = client.request(
                    method = "SET_PARAMETER",
                    path = "rtsp://localhost/1",
                    cseq = 4,
                    contentType = "application/x-dmap-tagged",
                    extraHeaders = mapOf("DACP-ID" to "1234"),
                    body = byteArrayOf(0x6d, 0x69, 0x6e, 0x6d, 0, 0, 0, 1, 0x41)
                )
                assertEquals("RTSP/1.0 403 Forbidden", reply.statusLine)
            }

            // Session 3: new connection from same IP gets a distinct negative ID and prompts again.
            connectLoopback(receiver.port).use { socket ->
                val client = SecureTestClient(socket)
                client.pairTransient()
                val reply = client.request(method = "GET_PARAMETER", path = "rtsp://localhost/1", cseq = 5)
                assertEquals("RTSP/1.0 403 Forbidden", reply.statusLine)
            }

            assertTrue("Expected closeAccess for both denied sessions", closedLatch.await(2, TimeUnit.SECONDS))
            assertEquals(2, requestedIds.size)
            assertTrue(requestedIds.all { it < 0L })
            assertEquals(2, requestedIds.toSet().size)
            assertTrue(closedIds.containsAll(requestedIds))
            assertEquals(0, metaCount.get())
            assertEquals(0, dacpCount.get())
            assertEquals(0, endedCount.get())
        }
    }

    @Test
    fun stopActiveSessionCancelsPendingAccessPromptAndUnblocksWorker() {
        val gate = AccessGate(timeoutMs = 5_000L)
        val sinkCount = AtomicInteger()
        val endedCount = AtomicInteger()
        val executor = Executors.newSingleThreadExecutor()

        MusicReceiver(
            name = "iScreen Guard",
            id = "AA:BB:CC:DD:EE:33",
            newSink = { SentinelMusicSink(sinkCount) },
            log = {},
            onSessionEnded = { endedCount.incrementAndGet() },
            requestAccess = gate::request,
            closeAccess = gate::close
        ).use { receiver ->
            receiver.start()
            try {
                connectLoopback(receiver.port).use { socket ->
                    val client = SecureTestClient(socket)
                    client.pairTransient()

                    val setupFuture = executor.submit<RtspResponse?> {
                        runCatching {
                            client.request(
                                method = "SET_PARAMETER",
                                path = "rtsp://localhost/1",
                                cseq = 3,
                                contentType = "text/parameters",
                                body = "volume: -10\r\n".toByteArray(Charsets.US_ASCII)
                            )
                        }.getOrNull()
                    }

                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                    while (gate.pending.value == null && System.nanoTime() < deadline) {
                        Thread.sleep(5)
                    }
                    assertNotNull("Expected pending AccessPrompt while MusicReceiver waits on gate", gate.pending.value)

                    receiver.stopActiveSession()

                    val response = setupFuture.get(2, TimeUnit.SECONDS)
                    if (response != null) {
                        assertEquals("RTSP/1.0 403 Forbidden", response.statusLine)
                    }
                    assertNull(gate.pending.value)
                    assertEquals(0, sinkCount.get())
                    assertEquals(0, endedCount.get())
                }
            } finally {
                gate.cancelAll()
                executor.shutdownNow()
            }
        }
    }

    private inner class SecureTestClient(private val socket: Socket) {
        private val rawIn = DataInputStream(socket.getInputStream().buffered())
        private val rawOut = socket.getOutputStream()
        private var writeKey: ByteArray? = null
        private var readKey: ByteArray? = null
        private var writeCounter = 0L
        private var readCounter = 0L
        private val plainBuffer = ByteArrayOutputStream()

        fun pairTransient() {
            val n = BigInteger("FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA63B139B22514A08798E3404DDEF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7EDEE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3DC2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F83655D23DCA3AD961C62F356208552BB9ED529077096966D670C354E4ABC9804F1746C08CA18217C32905E462E36CE3BE39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF6955817183995497CEA956AE515D2261898FA051015728E5A8AAAC42DAD33170D04507A33A85521ABDF1CBA64ECFB850458DBEF0A8AEA71575D060C7DB3970F85A6E1E4C7ABF5AE8CDB0933D71E8C94E04A25619DCEE3D2261AD2EE6BF12FFA06D98A0864D87602733EC86A64521F2B18177B200CBBE117577A615D6C770988C0BAD946E208E24FA074E5AB3143DB5BFCE0FD108E4B82D120A93AD2CAFFFFFFFFFFFFFFFF", 16)
            val g = BigInteger.valueOf(5)
            fun hash(vararg parts: ByteArray) = MessageDigest.getInstance("SHA-512").run {
                parts.forEach(::update)
                digest()
            }
            fun unsigned(v: BigInteger) = v.toByteArray().let { if (it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
            fun pad(v: BigInteger) = unsigned(v).let { ByteArray(384 - it.size) + it }

            val m1 = request(
                method = "POST",
                path = "/pair-setup",
                cseq = 1,
                contentType = "application/octet-stream",
                body = tlv(6 to byteArrayOf(1), 19 to byteArrayOf(16))
            )
            assertEquals("RTSP/1.0 200 OK", m1.statusLine)
            val m2 = readTlv(m1.body)
            val salt = m2.getValue(2)
            val bPubBytes = m2.getValue(3)
            val bPub = BigInteger(1, bPubBytes)

            val aPriv = BigInteger(256, SecureRandom())
            val aPub = g.modPow(aPriv, n)
            val aPubBytes = pad(aPub)
            val u = BigInteger(1, hash(aPubBytes, bPubBytes))
            val k = BigInteger(1, hash(pad(n), pad(g)))
            val x = BigInteger(1, hash(salt, hash("Pair-Setup:3939".toByteArray())))
            val shared = (bPub - k * g.modPow(x, n)).mod(n).modPow(aPriv + u * x, n)
            val key = hash(unsigned(shared))

            val hn = hash(unsigned(n))
            val hg = hash(unsigned(g))
            for (i in hn.indices) hn[i] = (hn[i].toInt() xor hg[i].toInt()).toByte()
            val proof = hash(hn, hash("Pair-Setup".toByteArray()), salt, unsigned(aPub), unsigned(bPub), key)

            val m3 = request(
                method = "POST",
                path = "/pair-setup",
                cseq = 2,
                contentType = "application/octet-stream",
                body = tlv(6 to byteArrayOf(3), 3 to aPubBytes, 4 to proof)
            )
            assertEquals("RTSP/1.0 200 OK", m3.statusLine)
            writeKey = controlKey(key, "Write")
            readKey = controlKey(key, "Read")
        }

        fun request(
            method: String,
            path: String,
            cseq: Int,
            contentType: String? = null,
            extraHeaders: Map<String, String> = emptyMap(),
            body: ByteArray = byteArrayOf()
        ): RtspResponse {
            val header = buildString {
                append(method).append(' ').append(path).append(" RTSP/1.0\r\n")
                append("CSeq: ").append(cseq).append("\r\n")
                for ((k, v) in extraHeaders) {
                    append(k).append(": ").append(v).append("\r\n")
                }
                if (body.isNotEmpty()) {
                    if (contentType != null) append("Content-Type: ").append(contentType).append("\r\n")
                    append("Content-Length: ").append(body.size).append("\r\n")
                }
                append("\r\n")
            }.toByteArray(Charsets.US_ASCII)

            val payload = header + body
            val wk = writeKey
            if (wk == null) {
                rawOut.write(payload)
            } else {
                var offset = 0
                while (offset < payload.size) {
                    val size = minOf(1024, payload.size - offset)
                    val hdr = byteArrayOf(size.toByte(), (size shr 8).toByte())
                    val nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt(0).putLong(writeCounter++).array()
                    rawOut.write(hdr + crypt(Cipher.ENCRYPT_MODE, wk, nonce, hdr, payload.copyOfRange(offset, offset + size)))
                    offset += size
                }
            }
            rawOut.flush()
            return readEncryptedResponse()
        }

        private fun nextByte(): Int {
            val rk = readKey ?: return rawIn.readUnsignedByte()
            val buffered = plainBuffer.toByteArray()
            if (buffered.isEmpty()) {
                val hdr = ByteArray(2).also(rawIn::readFully)
                val size = (hdr[0].toInt() and 255) + ((hdr[1].toInt() and 255) shl 8)
                val nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt(0).putLong(readCounter++).array()
                val plain = crypt(Cipher.DECRYPT_MODE, rk, nonce, hdr, ByteArray(size + 16).also(rawIn::readFully))
                plainBuffer.write(plain)
            }
            val all = plainBuffer.toByteArray()
            val b = all[0].toInt() and 255
            plainBuffer.reset()
            if (all.size > 1) plainBuffer.write(all, 1, all.size - 1)
            return b
        }

        private fun readEncryptedResponse(): RtspResponse {
            val headerBytes = ByteArrayOutputStream()
            var tail = 0
            while (tail != 0x0d0a0d0a) {
                val b = nextByte()
                headerBytes.write(b)
                tail = (tail shl 8) or b
            }
            val lines = headerBytes.toString("US-ASCII").trimEnd().split("\r\n")
            val statusLine = lines.first()
            val headers = lines.drop(1).associate {
                it.substringBefore(':').lowercase() to it.substringAfter(':').trim()
            }
            val contentLength = headers["content-length"]?.toInt() ?: 0
            val body = ByteArray(contentLength) { nextByte().toByte() }
            return RtspResponse(statusLine, headers, body)
        }
    }

    private fun connectLoopback(port: Int): Socket =
        Socket(InetAddress.getLoopbackAddress(), port).apply {
            soTimeout = READ_TIMEOUT_MS
        }

    private fun sendRequest(
        socket: Socket,
        input: DataInputStream,
        method: String,
        path: String,
        cseq: Int,
        contentType: String? = null,
        body: ByteArray = byteArrayOf()
    ): RtspResponse {
        val header = buildString {
            append(method).append(' ').append(path).append(" RTSP/1.0\r\n")
            append("CSeq: ").append(cseq).append("\r\n")
            if (body.isNotEmpty()) {
                if (contentType != null) {
                    append("Content-Type: ").append(contentType).append("\r\n")
                }
                append("Content-Length: ").append(body.size).append("\r\n")
            }
            append("\r\n")
        }.toByteArray(Charsets.US_ASCII)

        val out = socket.getOutputStream()
        out.write(header)
        if (body.isNotEmpty()) out.write(body)
        out.flush()

        return readResponse(input)
    }

    private fun readResponse(input: DataInputStream): RtspResponse {
        val headerBytes = ByteArrayOutputStream()
        var tail = 0
        while (tail != 0x0d0a0d0a) {
            val b = input.readUnsignedByte()
            headerBytes.write(b)
            tail = (tail shl 8) or b
        }
        val lines = headerBytes.toString("US-ASCII").trimEnd().split("\r\n")
        val statusLine = lines.first()
        val headers = lines.drop(1).associate {
            it.substringBefore(':').lowercase() to it.substringAfter(':').trim()
        }
        val contentLength = headers["content-length"]?.toInt() ?: 0
        val body = ByteArray(contentLength)
        if (contentLength > 0) {
            input.readFully(body)
        }
        return RtspResponse(statusLine, headers, body)
    }

    private companion object {
        const val READ_TIMEOUT_MS = 5_000
    }
}
