package io.github.seancheung.airplayer.renderer

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class OutboundMediaPolicyTest {
    private fun testDns(resolve: (String) -> List<InetAddress>): Dns = object : Dns {
        override fun lookup(hostname: String) = resolve(hostname)
    }

    // ---- Initial URL authorization ----

    @Test
    fun internalLoopback_requiresExplicitTrustedFlagAndExactFormat() {
        // Default internalHlsProxy=false must reject even exact synthesized URLs.
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://localhost:7000/master.m3u8"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://127.0.0.1:7000/master.m3u8"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://[::1]:7000/master.m3u8"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("https://localhost:7000/master.m3u8"))

        // Trusted flag accepts only exact http://localhost:<port>/master.m3u8.
        val authorized = OutboundMediaPolicy.authorizeInitialPlay(
            raw = "http://localhost:7000/master.m3u8",
            internalHlsProxy = true,
        )
        assertNotNull(authorized)
        assertEquals("http://localhost:7000/master.m3u8", authorized!!.url)
        assertEquals(OutboundSessionMode.INTERNAL_HLS, authorized.policy.mode)
        assertEquals(7000, authorized.policy.internalLoopbackPort)

        assertEquals(
            "http://localhost:49152/master.m3u8",
            HlsVideoPlayer.sanitizeVideoUrl("http://localhost:49152/master.m3u8", internalHlsProxy = true),
        )

        // Even with internalHlsProxy=true, non-exact URLs are rejected.
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://127.0.0.1:7000/master.m3u8", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://[::1]:7000/master.m3u8", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("https://localhost:7000/master.m3u8", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://localhost/master.m3u8", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://localhost:7000/other.m3u8", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://localhost:7000/master.m3u8?x=1", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://localhost:7000/master.m3u8#frag", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://user:pass@localhost:7000/master.m3u8", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://localhost:07000/master.m3u8", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://localhost:70000/master.m3u8", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://localhost.:7000/master.m3u8", internalHlsProxy = true))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("https://cdn.example.com/movie.mp4", internalHlsProxy = true))
    }

    @Test
    fun publicPlayback_allowsHttpsOnlyAndRejectsCleartext() {
        assertEquals(
            "https://cdn.example.com/video.mp4?token=abc",
            HlsVideoPlayer.sanitizeVideoUrl("  https://cdn.example.com/video.mp4?token=abc  "),
        )
        assertNotNull(HlsVideoPlayer.sanitizeVideoUrl("https://93.184.216.34/video.mp4"))
        assertNotNull(HlsVideoPlayer.sanitizeVideoUrl("https://[2606:4700:4700::1111]/video.mp4"))

        // Public cleartext is always forbidden, even if senderIp equals the public IP.
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://cdn.example.com/video.mp4"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://93.184.216.34/video.mp4"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://93.184.216.34/video.mp4", senderIp = "93.184.216.34"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://[2606:4700:4700::1111]/video.mp4"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("https://user:pass@cdn.example.com/video.mp4"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("https://cdn.example.com\\@evil.com/video.mp4"))
    }

    @Test
    fun directLocalSender_allowsOnlyExactApprovedSenderIp() {
        // Without senderIp, LAN HTTP and HTTPS are both rejected.
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://192.168.1.50:8080/clip.mov"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("https://192.168.1.50:8443/clip.mov"))

        // Exact approved IPv4 sender allowed for HTTP and HTTPS.
        assertEquals(
            "http://192.168.1.50:8080/clip.mov",
            HlsVideoPlayer.sanitizeVideoUrl("http://192.168.1.50:8080/clip.mov", senderIp = "192.168.1.50"),
        )
        assertEquals(
            "https://192.168.1.50:8443/clip.mov",
            HlsVideoPlayer.sanitizeVideoUrl("https://192.168.1.50:8443/clip.mov", senderIp = "192.168.1.50"),
        )
        // Dual-stack IPv4-mapped peer address from getpeername().
        assertEquals(
            "http://192.168.1.50:8080/clip.mov",
            HlsVideoPlayer.sanitizeVideoUrl("http://192.168.1.50:8080/clip.mov", senderIp = "::ffff:192.168.1.50"),
        )
        // IPv6 ULA and link-local sender.
        assertNotNull(HlsVideoPlayer.sanitizeVideoUrl("http://[fd00::10]:8080/clip.mov", senderIp = "fd00::10"))
        assertNotNull(HlsVideoPlayer.sanitizeVideoUrl("http://[fe80::1234]:8080/clip.mov", senderIp = "fe80::1234"))
        // CGNAT and non-metadata IPv4 link-local peer.
        assertNotNull(HlsVideoPlayer.sanitizeVideoUrl("http://100.64.1.2:8080/clip.mov", senderIp = "100.64.1.2"))
        assertNotNull(HlsVideoPlayer.sanitizeVideoUrl("http://169.254.10.20:8080/clip.mov", senderIp = "169.254.10.20"))

        // Different IP, hostname, or disallowed senderIp values are rejected.
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://192.168.1.51:8080/clip.mov", senderIp = "192.168.1.50"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://iphone.local:8080/clip.mov", senderIp = "192.168.1.50"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://127.0.0.1:7000/master.m3u8", senderIp = "127.0.0.1"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://[::1]:7000/master.m3u8", senderIp = "::1"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://127.0.0.1:7000/master.m3u8", senderIp = "::ffff:127.0.0.1"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://169.254.169.254/latest/meta-data", senderIp = "169.254.169.254"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://169.254.170.2/v2/credentials", senderIp = "169.254.170.2"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://0.0.0.0:8080/clip.mov", senderIp = "0.0.0.0"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://224.0.0.1:8080/clip.mov", senderIp = "224.0.0.1"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://255.255.255.255:8080/clip.mov", senderIp = "255.255.255.255"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://192.168.1.50:8080/clip.mov", senderIp = "iphone.local"))
        assertNull(HlsVideoPlayer.sanitizeVideoUrl("http://[fe80::1235]:8080/clip.mov", senderIp = "fe80::1234"))
    }

    @Test
    fun nonNetworkSchemesAndControlChars_rejected() {
        val rejected = listOf(
            "",
            "   ",
            "file:///etc/passwd",
            "content://media/external/video/1",
            "asset:///secret.m3u8",
            "android.resource://local.iscreen.tv/raw/a",
            "data:application/x-mpegURL;base64,I0VYVE0zVQ==",
            "javascript:alert(1)",
            "https://example.com/v.mp4\r\nInjected: 1",
            "https://example.com/" + "a".repeat(9000),
        )
        for (url in rejected) {
            assertNull("Expected reject for $url", HlsVideoPlayer.sanitizeVideoUrl(url))
            assertNull("Expected reject (internal) for $url", HlsVideoPlayer.sanitizeVideoUrl(url, internalHlsProxy = true))
        }
    }

    // ---- IP parsing and IPv4/IPv6 classification ----

    @Test
    fun parseIpLiteral_isStrictAndDnsFree() {
        assertNotNull(OutboundMediaPolicy.parseIpLiteral("192.168.1.1"))
        assertNotNull(OutboundMediaPolicy.parseIpLiteral("2001:4860:4860::8888"))
        assertNotNull(OutboundMediaPolicy.parseIpLiteral("[fe80::1%wlan0]"))
        val mapped = OutboundMediaPolicy.parseIpLiteral("::ffff:192.168.1.50")
        assertNotNull(mapped)
        assertTrue(mapped!!.isIpv4)
        assertTrue(mapped.wasIpv4Mapped)
        assertEquals("192.168.1.50", mapped.formatCanonical())

        // Reject obfuscated / non-canonical IPv4 and malformed IPv6.
        assertNull(OutboundMediaPolicy.parseIpLiteral("0177.0.0.1"))
        assertNull(OutboundMediaPolicy.parseIpLiteral("127.1"))
        assertNull(OutboundMediaPolicy.parseIpLiteral("2130706433"))
        assertNull(OutboundMediaPolicy.parseIpLiteral("0x7f.0.0.1"))
        assertNull(OutboundMediaPolicy.parseIpLiteral("192.168.1.256"))
        assertNull(OutboundMediaPolicy.parseIpLiteral("192.168.1.1."))
        assertNull(OutboundMediaPolicy.parseIpLiteral("1::2::3"))
        assertNull(OutboundMediaPolicy.parseIpLiteral(":::"))
        assertNull(OutboundMediaPolicy.parseIpLiteral("1:2:3:4:5:6:7:8:9"))
        assertNull(OutboundMediaPolicy.parseIpLiteral("example.com"))
    }

    @Test
    fun isPublicIp_blocksAllSpecialIpv4AndIpv6Ranges() {
        val publicIps = listOf(
            "1.1.1.1",
            "8.8.8.8",
            "93.184.216.34",
            "2001:4860:4860::8888",
            "2606:4700:4700::1111",
        )
        for (s in publicIps) {
            val ip = OutboundMediaPolicy.parseIpLiteral(s)!!
            assertTrue("Expected public: $s", OutboundMediaPolicy.isPublicIp(ip))
        }

        val nonPublicIps = listOf(
            "0.0.0.0",
            "10.0.0.1",
            "100.64.0.1",
            "127.0.0.1",
            "169.254.169.254",
            "172.16.0.1",
            "192.0.0.1",
            "192.0.2.1",
            "192.88.99.1",
            "192.168.1.1",
            "198.18.0.1",
            "198.51.100.1",
            "203.0.113.1",
            "224.0.0.1",
            "240.0.0.1",
            "255.255.255.255",
            "::",
            "::1",
            "::127.0.0.1",
            "::ffff:127.0.0.1",
            "::ffff:93.184.216.34",
            "64:ff9b::127.0.0.1",
            "64:ff9b:1::1",
            "100::1",
            "2001::1",
            "2001:2::1",
            "2001:10::1",
            "2001:20::1",
            "2001:db8::1",
            "2002:7f00:1::",
            "fc00::1",
            "fd12:3456:789a::1",
            "fe80::1",
            "fec0::1",
            "ff02::1",
        )
        for (s in nonPublicIps) {
            val ip = OutboundMediaPolicy.parseIpLiteral(s)!!
            assertFalse("Expected non-public: $s", OutboundMediaPolicy.isPublicIp(ip))
        }
    }

    // ---- Session follow-up & redirect policies ----

    @Test
    fun internalHlsPolicy_guardsLoopbackPathsAndRedirects() {
        val policy = OutboundMediaPolicy.authorizeInitialPlay(
            "http://localhost:7000/master.m3u8",
            internalHlsProxy = true,
        )!!.policy

        assertTrue(policy.validateRequestUrl("http://localhost:7000/0.m3u8".toHttpUrl()))
        assertTrue(policy.validateRequestUrl("http://localhost:7000/seg/chunk1.ts".toHttpUrl()))
        assertTrue(policy.validateRequestUrl("https://cdn.example.com/seg1.ts".toHttpUrl()))

        // Relative playlist and segment paths resolved against master.m3u8 succeed.
        val master = "http://localhost:7000/master.m3u8".toHttpUrl()
        val allowedRelative = listOf(
            "0.m3u8",
            "variant/index.m3u8",
            "./sub.m3u8",
            "seg0.ts?seq=1",
            "/audio/a.m3u8",
        )
        for (rel in allowedRelative) {
            val resolved = master.resolve(rel)
            assertNotNull("Expected resolve for $rel", resolved)
            assertTrue("Expected allowed request for $rel", policy.validateRequestUrl(resolved!!))
            assertTrue("Expected allowed redirect for $rel", policy.validateRedirect(master, resolved))
        }
        val blockedRelative = listOf("server-info", "../playback-info", "%73erver-info", "play")
        for (rel in blockedRelative) {
            val resolved = master.resolve(rel)!!
            assertFalse("Expected blocked request for $rel", policy.validateRequestUrl(resolved))
            assertFalse("Expected blocked redirect for $rel", policy.validateRedirect(master, resolved))
        }

        assertFalse(policy.validateRequestUrl("http://localhost:8080/0.m3u8".toHttpUrl()))
        assertFalse(policy.validateRequestUrl("http://127.0.0.1:7000/0.m3u8".toHttpUrl()))
        assertFalse(policy.validateRequestUrl("http://localhost:7000/server-info".toHttpUrl()))
        assertFalse(policy.validateRequestUrl("http://localhost:7000/playback-info".toHttpUrl()))
        assertFalse(policy.validateRequestUrl("http://localhost:7000/%73erver-info".toHttpUrl()))
        assertFalse(policy.validateRequestUrl("http://localhost:7000/./server-info".toHttpUrl()))
        assertFalse(policy.validateRequestUrl("http://localhost:7000/play".toHttpUrl()))
        assertFalse(policy.validateRequestUrl("http://cdn.example.com/seg1.ts".toHttpUrl()))
        assertFalse(policy.validateRequestUrl("http://192.168.1.50:8080/seg1.ts".toHttpUrl()))
        assertFalse(policy.validateRequestUrl("https://192.168.1.50/seg1.ts".toHttpUrl()))

        // Redirect matrix.
        assertTrue(
            policy.validateRedirect(
                "http://localhost:7000/master.m3u8".toHttpUrl(),
                "http://localhost:7000/variant.m3u8".toHttpUrl(),
            ),
        )
        assertTrue(
            policy.validateRedirect(
                "http://localhost:7000/master.m3u8".toHttpUrl(),
                "https://cdn.example.com/variant.m3u8".toHttpUrl(),
            ),
        )
        assertFalse(
            policy.validateRedirect(
                "http://localhost:7000/master.m3u8".toHttpUrl(),
                "http://localhost:9000/admin".toHttpUrl(),
            ),
        )
        assertFalse(
            policy.validateRedirect(
                "http://localhost:7000/master.m3u8".toHttpUrl(),
                "http://cdn.example.com/cleartext.m3u8".toHttpUrl(),
            ),
        )
        assertFalse(
            policy.validateRedirect(
                "https://cdn.example.com/master.m3u8".toHttpUrl(),
                "http://localhost:7000/master.m3u8".toHttpUrl(),
            ),
        )
        assertFalse(
            policy.validateRedirect(
                "https://cdn.example.com/master.m3u8".toHttpUrl(),
                "http://cdn.example.com/master.m3u8".toHttpUrl(),
            ),
        )
    }

    @Test
    fun publicHttpsSession_neverGrantsApprovedSenderIp() {
        val policy = OutboundMediaPolicy.authorizeInitialPlay(
            raw = "https://cdn.example.com/master.m3u8",
            internalHlsProxy = false,
            senderIp = "192.168.1.50",
        )!!.policy

        assertEquals(OutboundSessionMode.PUBLIC_HTTPS_ONLY, policy.mode)
        assertFalse(policy.validateRequestUrl("http://192.168.1.50:8080/seg.ts".toHttpUrl()))
        assertFalse(policy.validateRequestUrl("https://192.168.1.50:8443/seg.ts".toHttpUrl()))
        assertFalse(
            policy.validateRedirect(
                "https://cdn.example.com/master.m3u8".toHttpUrl(),
                "https://192.168.1.50:8443/seg.ts".toHttpUrl(),
            ),
        )
    }

    @Test
    fun approvedSenderPolicy_preventsDowngradeAndCrossHostPivot() {
        val httpsSenderPolicy = OutboundMediaPolicy.authorizeInitialPlay(
            raw = "https://192.168.1.50:8443/master.m3u8",
            senderIp = "192.168.1.50",
        )!!.policy
        assertTrue(httpsSenderPolicy.validateRequestUrl("https://192.168.1.50:8443/seg.ts".toHttpUrl()))
        assertFalse(httpsSenderPolicy.validateRequestUrl("http://192.168.1.50:8080/seg.ts".toHttpUrl()))

        val httpSenderPolicy = OutboundMediaPolicy.authorizeInitialPlay(
            raw = "http://192.168.1.50:8080/master.m3u8",
            senderIp = "192.168.1.50",
        )!!.policy
        assertTrue(httpSenderPolicy.validateRequestUrl("http://192.168.1.50:8080/seg.ts".toHttpUrl()))
        assertTrue(httpSenderPolicy.validateRequestUrl("https://192.168.1.50:8443/seg.ts".toHttpUrl()))
        assertTrue(httpSenderPolicy.validateRequestUrl("https://cdn.example.com/seg.ts".toHttpUrl()))
        assertFalse(httpSenderPolicy.validateRequestUrl("http://192.168.1.51:8080/seg.ts".toHttpUrl()))
        assertFalse(httpSenderPolicy.validateRequestUrl("http://127.0.0.1:7000/master.m3u8".toHttpUrl()))
        assertFalse(httpSenderPolicy.validateRequestUrl("http://cdn.example.com/seg.ts".toHttpUrl()))
        assertFalse(
            httpSenderPolicy.validateRedirect(
                "https://192.168.1.50:8443/a.m3u8".toHttpUrl(),
                "http://192.168.1.50:8080/b.m3u8".toHttpUrl(),
            ),
        )
        assertFalse(
            httpSenderPolicy.validateRedirect(
                "https://cdn.example.com/a.m3u8".toHttpUrl(),
                "http://192.168.1.50:8080/b.m3u8".toHttpUrl(),
            ),
        )
    }

    // ---- DNS & Socket enforcement ----

    @Test
    fun guardedDns_blocksPrivateMixedAndLoopbackAndPinsLocalhost() {
        val publicPolicy = OutboundSessionPolicy(OutboundSessionMode.PUBLIC_HTTPS_ONLY)
        val dns = GuardedDns(
            publicPolicy,
            delegate = testDns { host ->
                when (host) {
                    "mixed.example.com" -> listOf(
                        InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34)),
                        InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1)),
                    )
                    "rebind6.example.com" -> listOf(
                        Inet6Address.getByAddress("rebind6.example.com", byteArrayOf(0xfe.toByte(), 0x80.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1), -1),
                    )
                    "good.example.com" -> listOf(
                        InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34)),
                    )
                    else -> throw UnknownHostException(host)
                }
            },
        )

        assertEquals(1, dns.lookup("good.example.com").size)
        assertThrowsUnknownHost { dns.lookup("mixed.example.com") }
        assertThrowsUnknownHost { dns.lookup("rebind6.example.com") }
        assertThrowsUnknownHost { dns.lookup("localhost") }
        assertThrowsUnknownHost { dns.lookup("evil.localhost") }
        assertThrowsUnknownHost { dns.lookup("127.0.0.1") }
        assertThrowsUnknownHost { dns.lookup("::1") }

        val delegateCalls = AtomicInteger(0)
        val internalPolicy = OutboundSessionPolicy(OutboundSessionMode.INTERNAL_HLS, internalLoopbackPort = 7000)
        val internalDns = GuardedDns(
            internalPolicy,
            delegate = testDns {
                delegateCalls.incrementAndGet()
                listOf(InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34)))
            },
        )
        val resolvedLocal = internalDns.lookup("localhost")
        assertEquals(0, delegateCalls.get())
        assertTrue(resolvedLocal.all { it.isLoopbackAddress })
    }

    @Test
    fun guardedSocketFactory_blocksDirectPublicWhenProxyRequiredAndUnauthorizedPorts() {
        val policy = OutboundSessionPolicy(
            mode = OutboundSessionMode.INTERNAL_HLS,
            internalLoopbackPort = 7000,
            requireProxyForPublic = true,
        )
        val pinnedProxy = ResolvedProxy(
            socks = false,
            socketAddress = InetSocketAddress(InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 10)), 7890),
        )
        val factory = GuardedSocketFactory(policy, proxyResolver = { pinnedProxy })

        // Unauthorized loopback port blocked.
        val s1 = factory.createSocket()
        assertThrowsIo {
            s1.connect(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), 8080), 500)
        }
        // Direct public IP blocked when proxy is configured.
        val s2 = factory.createSocket()
        assertThrowsIo {
            s2.connect(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34)), 443), 500)
        }
        // Hostname overload blocked.
        assertThrowsIo {
            factory.createSocket("example.com", 443)
        }
    }

    @Test
    fun guardedSocketFactory_allowsDirectLoopbackWithoutInvokingFailingProxyResolver() {
        val proxyCalls = AtomicInteger(0)
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val port = server.localPort
            val policy = OutboundSessionPolicy(
                mode = OutboundSessionMode.INTERNAL_HLS,
                internalLoopbackPort = port,
                requireProxyForPublic = true,
            )
            val factory = GuardedSocketFactory(
                policy = policy,
                proxyResolver = {
                    proxyCalls.incrementAndGet()
                    throw OutboundMediaException("Proxy DNS unavailable")
                },
            )
            val acceptThread = thread(isDaemon = true) {
                runCatching { server.accept().close() }
            }
            factory.createSocket().use { socket ->
                socket.connect(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port), 1000)
            }
            acceptThread.join(1000)
            assertEquals("Direct loopback must not invoke proxyResolver", 0, proxyCalls.get())
        }
    }

    @Test
    fun buildGuardedOkHttpClient_withUnresolvableProxy_stillServesInternalLoopback() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val port = server.localPort
            val serverThread = thread(isDaemon = true) {
                runCatching {
                    server.accept().use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        reader.readLine()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val body = "#EXTM3U\n"
                        val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                        sock.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        sock.getOutputStream().flush()
                    }
                }
            }
            val policy = OutboundMediaPolicy.authorizeInitialPlay(
                "http://localhost:$port/master.m3u8",
                internalHlsProxy = true,
            )!!.policy
            val client = OutboundMediaPolicy.buildGuardedOkHttpClient(
                policy = policy,
                proxyConfig = ProxyConfig(socks = false, host = "unresolvable.proxy.invalid", port = 8080),
                dns = testDns { throw UnknownHostException("Simulated proxy DNS failure") },
            )
            client.newCall(Request.Builder().url("http://localhost:$port/master.m3u8").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("#EXTM3U\n", resp.body?.string())
            }
            serverThread.join(1000)
        }
    }

    // ---- Proxy validation & anti-bypass ----

    @Test
    fun proxyConfigAndSelector_preventUnsafeBypasses() {
        assertTrue(ProxyConfig(false, "192.168.1.10", 7890).valid)
        assertTrue(ProxyConfig(true, "127.0.0.1", 10808).valid)
        assertTrue(ProxyConfig(false, "::1", 7890).valid)
        assertTrue(ProxyConfig(false, "proxy.example.com", 8080).valid)

        assertFalse(ProxyConfig(false, "", 7890).valid)
        assertFalse(ProxyConfig(false, "http://192.168.1.10", 7890).valid)
        assertFalse(ProxyConfig(false, "192.168.1.10:7890", 7890).valid)
        assertFalse(ProxyConfig(false, "user@proxy.example.com", 7890).valid)
        assertFalse(ProxyConfig(false, "proxy.example.com/path", 7890).valid)
        assertFalse(ProxyConfig(false, "0.0.0.0", 7890).valid)
        assertFalse(ProxyConfig(false, "169.254.169.254", 80).valid)
        assertFalse(ProxyConfig(false, "224.0.0.1", 7890).valid)
        assertFalse(ProxyConfig(false, "::ffff:127.0.0.1", 7890).valid)
        assertFalse(ProxyConfig(false, "proxy.example.com\r\n", 7890).valid)
        assertFalse(ProxyConfig(false, "192.168.1.10", 0).valid)

        val proxyAddr = InetSocketAddress(InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 10)), 7890)
        val policy = OutboundSessionPolicy(OutboundSessionMode.INTERNAL_HLS, internalLoopbackPort = 7000)
        val selector = GuardedProxySelector(policy) { ResolvedProxy(socks = false, socketAddress = proxyAddr) }

        // Exact internal loopback bypasses proxy.
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(URI("http://localhost:7000/master.m3u8")))
        // Arbitrary loopback port MUST NOT bypass proxy.
        assertEquals(Proxy.Type.HTTP, selector.select(URI("http://localhost:9999/secret")).single().type())
        assertEquals(Proxy.Type.HTTP, selector.select(URI("http://127.0.0.1:7000/master.m3u8")).single().type())
        // Public HTTPS routes through proxy.
        assertEquals(Proxy.Type.HTTP, selector.select(URI("https://cdn.example.com/seg.ts")).single().type())
        // Null URI fails closed instead of returning NO_PROXY.
        try {
            selector.select(null)
            fail("Expected IllegalArgumentException for null URI")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun validateAndPinProxy_rejectsDomainResolvingToLoopbackOrMetadata() {
        val loopbackDns = testDns { listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))) }
        val metadataDns = testDns { listOf(InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte()))) }
        assertThrowsIo {
            OutboundMediaPolicy.validateAndPinProxy(ProxyConfig(false, "proxy.example.com", 8080), loopbackDns)
        }
        assertThrowsIo {
            OutboundMediaPolicy.validateAndPinProxy(ProxyConfig(false, "proxy.example.com", 8080), metadataDns)
        }
    }

    // ---- Real OkHttp loopback redirect integration tests ----

    @Test
    fun okhttpClient_followsSameOriginLoopbackRedirectAndBlocksCrossPortRedirect() {
        val blockedServerHit = AtomicBoolean(false)
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { blockedServer ->
            blockedServer.soTimeout = 1500
            val blockedThread = thread(isDaemon = true) {
                runCatching {
                    blockedServer.accept().use {
                        blockedServerHit.set(true)
                    }
                }
            }

            ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { hlsServer ->
                val hlsPort = hlsServer.localPort
                val blockedPort = blockedServer.localPort
                val serverError = AtomicReference<Throwable?>(null)

                val serverThread = thread(isDaemon = true) {
                    runCatching {
                        repeat(3) {
                            hlsServer.accept().use { sock ->
                                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                                val requestLine = reader.readLine() ?: return@use
                                while (true) {
                                    val line = reader.readLine() ?: break
                                    if (line.isEmpty()) break
                                }
                                val path = requestLine.split(" ").getOrNull(1).orEmpty()
                                val response = when (path) {
                                    "/master.m3u8" ->
                                        "HTTP/1.1 302 Found\r\nLocation: /variant.m3u8\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                    "/variant.m3u8" -> {
                                        val body = "#EXTM3U\n"
                                        "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                                    }
                                    "/evil" ->
                                        "HTTP/1.1 302 Found\r\nLocation: http://localhost:$blockedPort/secret\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                    else ->
                                        "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                }
                                sock.getOutputStream().write(response.toByteArray(Charsets.UTF_8))
                                sock.getOutputStream().flush()
                            }
                        }
                    }.onFailure { serverError.set(it) }
                }

                val policy = OutboundMediaPolicy.authorizeInitialPlay(
                    "http://localhost:$hlsPort/master.m3u8",
                    internalHlsProxy = true,
                )!!.policy
                val client = OutboundMediaPolicy.buildGuardedOkHttpClient(policy)

                // Allowed same-origin loopback redirect succeeds.
                client.newCall(
                    Request.Builder().url("http://localhost:$hlsPort/master.m3u8").build(),
                ).execute().use { resp ->
                    assertEquals(200, resp.code)
                    assertEquals("#EXTM3U\n", resp.body?.string())
                }

                // Cross-port loopback redirect is blocked before touching blockedServer.
                assertThrowsIo {
                    client.newCall(
                        Request.Builder().url("http://localhost:$hlsPort/evil").build(),
                    ).execute().close()
                }
                assertFalse("Blocked loopback port must never receive a connection", blockedServerHit.get())

                serverThread.join(1000)
                blockedThread.join(200)
                assertNull(serverError.get())
            }
        }
    }

    private fun assertThrowsUnknownHost(block: () -> Unit) {
        try {
            block()
            fail("Expected UnknownHostException")
        } catch (_: UnknownHostException) {
            // expected
        }
    }

    private fun assertThrowsIo(block: () -> Unit) {
        try {
            block()
            fail("Expected IOException")
        } catch (_: IOException) {
            // expected
        }
    }
}
