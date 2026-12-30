package io.github.seancheung.airplayer.renderer

import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

internal class OutboundMediaException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

/**
 * Normalized, DNS-free representation of a numeric IPv4 or IPv6 literal.
 * IPv4-mapped IPv6 literals (`::ffff:0:0/96`) are unwrapped to their 4-byte IPv4 value
 * with [wasIpv4Mapped] set so callers can both match dual-stack peer addresses and reject
 * non-canonical mapped literals for public traffic.
 */
internal class ParsedIp(
    val bytes: ByteArray,
    val scopeId: String? = null,
    val wasIpv4Mapped: Boolean = false,
) {
    val isIpv4: Boolean get() = bytes.size == 4
    val isIpv6: Boolean get() = bytes.size == 16

    fun sameAddress(other: ParsedIp): Boolean {
        if (!bytes.contentEquals(other.bytes)) return false
        if (scopeId != null && other.scopeId != null && scopeId != other.scopeId) return false
        return true
    }

    fun toInetAddress(originalHost: String? = null): InetAddress {
        return if (isIpv4) {
            if (originalHost != null) InetAddress.getByAddress(originalHost, bytes)
            else InetAddress.getByAddress(bytes)
        } else {
            val host = originalHost ?: formatCanonical()
            val scope = scopeId
            if (scope == null) {
                Inet6Address.getByAddress(host, bytes, -1)
            } else {
                val numericScope = scope.toIntOrNull()
                if (numericScope != null && numericScope >= 0) {
                    Inet6Address.getByAddress(host, bytes, numericScope)
                } else {
                    val nif = runCatching { NetworkInterface.getByName(scope) }.getOrNull()
                    if (nif != null) Inet6Address.getByAddress(host, bytes, nif)
                    else Inet6Address.getByAddress(host, bytes, -1)
                }
            }
        }
    }

    fun formatCanonical(): String = if (isIpv4) {
        bytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
    } else {
        (0 until 16 step 2).joinToString(":") { i ->
            val v = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
            v.toString(16)
        }
    }

    override fun equals(other: Any?): Boolean =
        other is ParsedIp &&
            bytes.contentEquals(other.bytes) &&
            scopeId == other.scopeId &&
            wasIpv4Mapped == other.wasIpv4Mapped

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + (scopeId?.hashCode() ?: 0)
        result = 31 * result + wasIpv4Mapped.hashCode()
        return result
    }
}

internal data class AuthorizedMedia(
    val url: String,
    val parsedUrl: HttpUrl,
    val policy: OutboundSessionPolicy,
)

internal data class ResolvedProxy(
    val socks: Boolean,
    val socketAddress: InetSocketAddress,
) {
    fun toJavaProxy(): Proxy = Proxy(
        if (socks) Proxy.Type.SOCKS else Proxy.Type.HTTP,
        socketAddress,
    )
}

internal enum class OutboundSessionMode {
    INTERNAL_HLS,
    APPROVED_SENDER,
    PUBLIC_HTTPS_ONLY,
}

/**
 * Immutable per-session outbound media policy governing initial URL acceptance,
 * follow-up playlist/segment/key fetches, redirects, DNS resolution, proxy routing,
 * and actual TCP socket connections.
 */
internal data class OutboundSessionPolicy(
    val mode: OutboundSessionMode,
    val internalLoopbackPort: Int? = null,
    val approvedSenderIp: ParsedIp? = null,
    val allowSenderCleartext: Boolean = false,
    val requireProxyForPublic: Boolean = false,
) {
    fun isExactInternalLoopbackUrl(url: HttpUrl): Boolean {
        if (mode != OutboundSessionMode.INTERNAL_HLS) return false
        val expectedPort = internalLoopbackPort ?: return false
        if (url.scheme != "http") return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        if (url.host != "localhost") return false
        if (url.port != expectedPort) return false
        return OutboundMediaPolicy.isAllowedLoopbackPath(url)
    }

    fun isExactInternalLoopbackUri(uri: URI): Boolean {
        val url = uri.toString().toHttpUrlOrNull() ?: return false
        return isExactInternalLoopbackUrl(url)
    }

    fun isApprovedSenderUrl(url: HttpUrl): Boolean {
        if (mode != OutboundSessionMode.APPROVED_SENDER) return false
        val sender = approvedSenderIp ?: return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        val scheme = url.scheme
        if (scheme != "https" && !(scheme == "http" && allowSenderCleartext)) return false
        val hostIp = OutboundMediaPolicy.parseIpLiteral(url.host) ?: return false
        if (!hostIp.sameAddress(sender)) return false
        return true
    }

    fun isApprovedSenderUri(uri: URI): Boolean {
        val url = uri.toString().toHttpUrlOrNull() ?: return false
        return isApprovedSenderUrl(url)
    }

    fun isPublicHttpsUrl(url: HttpUrl): Boolean {
        if (url.scheme != "https") return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        val host = url.host
        if (host.isBlank()) return false
        if (OutboundMediaPolicy.isLocalHostname(host)) return false
        val literal = OutboundMediaPolicy.parseIpLiteral(host)
        if (literal != null) {
            return OutboundMediaPolicy.isPublicIp(literal)
        }
        return true
    }

    fun requiresTlsFor(url: HttpUrl): Boolean =
        !isExactInternalLoopbackUrl(url) && !(isApprovedSenderUrl(url) && allowSenderCleartext)

    fun validateRequestUrl(url: HttpUrl): Boolean {
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        if (url.port !in 1..65535) return false
        return when (mode) {
            OutboundSessionMode.INTERNAL_HLS ->
                isExactInternalLoopbackUrl(url) || isPublicHttpsUrl(url)
            OutboundSessionMode.APPROVED_SENDER ->
                isApprovedSenderUrl(url) || isPublicHttpsUrl(url)
            OutboundSessionMode.PUBLIC_HTTPS_ONLY ->
                isPublicHttpsUrl(url)
        }
    }

    fun validateRedirect(from: HttpUrl, to: HttpUrl): Boolean {
        // Never allow protocol downgrade (e.g. HTTPS -> HTTP) in any mode.
        if (from.isHttps && !to.isHttps) return false
        if (!validateRequestUrl(to)) return false

        val fromZone = zoneOf(from) ?: return false
        val toZone = zoneOf(to) ?: return false
        return when (fromZone) {
            UrlZone.INTERNAL_LOOPBACK -> toZone == UrlZone.INTERNAL_LOOPBACK || toZone == UrlZone.PUBLIC_HTTPS
            UrlZone.APPROVED_SENDER -> toZone == UrlZone.APPROVED_SENDER || toZone == UrlZone.PUBLIC_HTTPS
            UrlZone.PUBLIC_HTTPS -> toZone == UrlZone.PUBLIC_HTTPS
        }
    }

    fun shouldBypassProxy(url: HttpUrl): Boolean =
        isExactInternalLoopbackUrl(url) || isApprovedSenderUrl(url)

    fun shouldBypassProxy(uri: URI): Boolean =
        isExactInternalLoopbackUri(uri) || isApprovedSenderUri(uri)

    fun isAllowedDirectConnection(address: InetAddress, port: Int): Boolean {
        if (port !in 1..65535) return false
        val parsed = OutboundMediaPolicy.fromInetAddress(address)
        if (mode == OutboundSessionMode.INTERNAL_HLS &&
            port == internalLoopbackPort &&
            !parsed.wasIpv4Mapped &&
            OutboundMediaPolicy.isLoopbackIp(parsed)
        ) {
            return true
        }
        if (mode == OutboundSessionMode.APPROVED_SENDER &&
            approvedSenderIp != null &&
            parsed.sameAddress(approvedSenderIp)
        ) {
            return true
        }
        if (requireProxyForPublic) return false
        return OutboundMediaPolicy.isPublicIp(parsed)
    }

    fun resolveAllowedAddresses(hostname: String, delegate: Dns): List<InetAddress> {
        val trimmed = hostname.trim()
        if (trimmed.isEmpty()) throw UnknownHostException("Empty host")

        if (mode == OutboundSessionMode.INTERNAL_HLS && trimmed == "localhost") {
            return listOf(
                InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1)),
                Inet6Address.getByAddress("localhost", IPV6_LOOPBACK_BYTES.copyOf(), -1),
            )
        }

        val literal = OutboundMediaPolicy.parseIpLiteral(trimmed)
        if (literal != null) {
            if (mode == OutboundSessionMode.APPROVED_SENDER &&
                approvedSenderIp != null &&
                literal.sameAddress(approvedSenderIp)
            ) {
                return listOf(approvedSenderIp.toInetAddress(trimmed))
            }
            if (OutboundMediaPolicy.isPublicIp(literal)) {
                return listOf(literal.toInetAddress(trimmed))
            }
            throw UnknownHostException("Blocked non-public IP address")
        }

        if (OutboundMediaPolicy.isLocalHostname(trimmed)) {
            throw UnknownHostException("Blocked loopback hostname")
        }

        val resolved = delegate.lookup(trimmed)
        if (resolved.isEmpty()) {
            throw UnknownHostException("No addresses resolved")
        }
        // Reject the entire answer if ANY record resolves to a non-public address
        // (prevents mixed public/private split-horizon and rebinding fallback).
        for (addr in resolved) {
            val parsed = OutboundMediaPolicy.fromInetAddress(addr)
            if (!OutboundMediaPolicy.isPublicIp(parsed)) {
                throw UnknownHostException("Blocked resolved non-public IP address")
            }
        }
        return resolved.toList()
    }

    fun withProxyRequired(required: Boolean): OutboundSessionPolicy =
        if (requireProxyForPublic == required) this else copy(requireProxyForPublic = required)

    private fun zoneOf(url: HttpUrl): UrlZone? = when {
        isExactInternalLoopbackUrl(url) -> UrlZone.INTERNAL_LOOPBACK
        isApprovedSenderUrl(url) -> UrlZone.APPROVED_SENDER
        isPublicHttpsUrl(url) -> UrlZone.PUBLIC_HTTPS
        else -> null
    }

    private enum class UrlZone {
        INTERNAL_LOOPBACK,
        APPROVED_SENDER,
        PUBLIC_HTTPS,
    }

    private companion object {
        val IPV6_LOOPBACK_BYTES = byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1)
    }
}

internal object OutboundMediaPolicy {
    internal const val MAX_URL_LENGTH = 8192
    internal const val MAX_HOST_LENGTH = 253
    internal const val MAX_REDIRECTS = 5

    private val INTERNAL_MASTER_URL_REGEX =
        Regex("^http://localhost:([1-9][0-9]{0,4})/master\\.m3u8$")

    private val BLOCKED_LOOPBACK_PATHS = setOf(
        "/play",
        "/stop",
        "/scrub",
        "/rate",
        "/photo",
        "/playback-info",
        "/server-info",
        "/info",
        "/pair-pin-start",
        "/pair-setup",
        "/pair-setup-pin",
        "/pair-verify",
        "/fp-setup",
        "/reverse",
        "/feedback",
        "/setproperty",
        "/getproperty",
        "/action",
        "/stream",
        "/command",
        "/audiomode",
        "/volume",
    )

    private val SCOPE_REGEX = Regex("^[A-Za-z0-9_.-]{1,64}$")

    /**
     * Authorizes an initial playback URL and constructs its immutable [OutboundSessionPolicy].
     *
     * - [internalHlsProxy] must ONLY be `true` when the native AirPlay receiver itself
     *   synthesized the reverse-channel loopback HLS URL (`http://localhost:<port>/master.m3u8`).
     *   Loopback URLs are rejected when [internalHlsProxy] is `false`.
     * - [senderIp] is the exact peer IP literal reported by native for the active AirPlay sender.
     *   Direct local HTTP(S) is allowed only when [internalHlsProxy] is `false` and the URL host
     *   is a numeric IP literal matching a valid non-loopback local unicast [senderIp].
     * - Public HTTPS direct playback is allowed regardless of [senderIp]; when selected, its
     *   session policy stays [OutboundSessionMode.PUBLIC_HTTPS_ONLY] and never grants access to
     *   [senderIp] or loopback.
     * - Public cleartext HTTP is always rejected.
     */
    fun authorizeInitialPlay(
        raw: String,
        internalHlsProxy: Boolean = false,
        senderIp: String? = null,
    ): AuthorizedMedia? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return null
        if (trimmed.any { it.isISOControl() }) return null
        if (hasBackslashBeforePathEnd(trimmed)) return null

        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        if (parsed.host.isBlank() || parsed.port !in 1..65535) return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null

        if (internalHlsProxy) {
            val match = INTERNAL_MASTER_URL_REGEX.matchEntire(trimmed) ?: return null
            val port = match.groupValues[1].toIntOrNull() ?: return null
            if (port !in 1..65535 || parsed.port != port) return null
            if (parsed.encodedQuery != null || parsed.encodedFragment != null) return null
            val policy = OutboundSessionPolicy(
                mode = OutboundSessionMode.INTERNAL_HLS,
                internalLoopbackPort = port,
            )
            return AuthorizedMedia(parsed.toString(), parsed, policy)
        }

        // Non-internal requests: reject loopback unconditionally.
        if (isLocalHostname(parsed.host)) return null

        val hostIp = parseIpLiteral(parsed.host)
        if (hostIp != null) {
            // Check exact approved sender IP for local direct HTTP(S).
            val approvedSender = parseApprovedSenderIp(senderIp)
            if (approvedSender != null && hostIp.sameAddress(approvedSender)) {
                val policy = OutboundSessionPolicy(
                    mode = OutboundSessionMode.APPROVED_SENDER,
                    approvedSenderIp = approvedSender,
                    allowSenderCleartext = parsed.scheme == "http",
                )
                return AuthorizedMedia(parsed.toString(), parsed, policy)
            }
            // Otherwise allow only public HTTPS literal IPs (no public cleartext, no private LAN).
            if (parsed.scheme == "https" && isPublicIp(hostIp)) {
                return AuthorizedMedia(
                    parsed.toString(),
                    parsed,
                    OutboundSessionPolicy(mode = OutboundSessionMode.PUBLIC_HTTPS_ONLY),
                )
            }
            return null
        }

        // Domain name: public HTTPS only (DNS-enforced at resolution & connect time).
        if (parsed.scheme != "https") return null
        return AuthorizedMedia(
            parsed.toString(),
            parsed,
            OutboundSessionPolicy(mode = OutboundSessionMode.PUBLIC_HTTPS_ONLY),
        )
    }

    /**
     * Parses and validates an approved sender IP literal without DNS lookup.
     * Accepts only non-loopback, non-unspecified, non-multicast, non-broadcast,
     * non-metadata local unicast IPv4/IPv6 addresses.
     */
    fun parseApprovedSenderIp(rawSenderIp: String?): ParsedIp? {
        if (rawSenderIp == null) return null
        val trimmed = rawSenderIp.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isISOControl() || it.isWhitespace() }) return null
        val parsed = parseIpLiteral(trimmed) ?: return null
        if (!isAllowedLocalSenderIp(parsed)) return null
        return if (parsed.wasIpv4Mapped) ParsedIp(parsed.bytes, scopeId = null, wasIpv4Mapped = false) else parsed
    }

    fun validateProxyHost(rawHost: String): Boolean {
        if (rawHost.any { it.isISOControl() }) return false
        val host = rawHost.trim()
        if (host.isEmpty() || host.length > MAX_HOST_LENGTH) return false
        if (host.any { it.isISOControl() || it.isWhitespace() }) return false
        val unbracketed = stripOptionalIpv6Brackets(host) ?: return false
        if (unbracketed.any {
                it == '/' || it == '\\' || it == '?' || it == '#' || it == '@' || it == '[' || it == ']'
            }
        ) {
            return false
        }
        val ip = parseIpLiteral(unbracketed)
        if (ip != null) {
            return isAllowedProxyIp(ip, allowLoopback = true)
        }
        // Reject arbitrary colons in non-IP hostnames (e.g. accidentally pasting host:port).
        if (':' in unbracketed) return false
        return true
    }

    fun validateAndPinProxy(cfg: ProxyConfig, delegate: Dns = Dns.SYSTEM): ResolvedProxy {
        if (!cfg.valid) throw OutboundMediaException("Invalid proxy configuration")
        val host = stripOptionalIpv6Brackets(cfg.host.trim())
            ?: throw OutboundMediaException("Invalid proxy host")

        val literal = parseIpLiteral(host)
        if (literal != null) {
            if (!isAllowedProxyIp(literal, allowLoopback = true)) {
                throw OutboundMediaException("Blocked unsafe proxy IP address")
            }
            return ResolvedProxy(cfg.socks, InetSocketAddress(literal.toInetAddress(host), cfg.port))
        }

        if (host.equals("localhost", ignoreCase = true)) {
            val loopback = InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1))
            return ResolvedProxy(cfg.socks, InetSocketAddress(loopback, cfg.port))
        }

        val resolved = try {
            delegate.lookup(host)
        } catch (e: IOException) {
            throw OutboundMediaException("Failed to resolve proxy host", e)
        }
        if (resolved.isEmpty()) {
            throw OutboundMediaException("Proxy host resolved to no addresses")
        }
        for (addr in resolved) {
            val parsed = fromInetAddress(addr)
            if (!isAllowedProxyIp(parsed, allowLoopback = false)) {
                throw OutboundMediaException("Blocked unsafe resolved proxy IP address")
            }
        }
        return ResolvedProxy(cfg.socks, InetSocketAddress(resolved.first(), cfg.port))
    }

    fun isLocalHostname(host: String): Boolean {
        val normalized = host.lowercase()
        return normalized == "localhost" ||
            normalized == "localhost." ||
            normalized.endsWith(".localhost") ||
            normalized.endsWith(".localhost.")
    }

    internal fun isAllowedLoopbackPath(url: HttpUrl): Boolean {
        val rawPath = url.encodedPath
        if (rawPath.any { it.isISOControl() || it == '\\' }) return false
        val segments = url.pathSegments
        for (seg in segments) {
            if (seg == "." || seg == ".." || seg.any { it.isISOControl() || it == '\\' || it == '/' }) {
                return false
            }
        }
        // Build decoded lowercase path without trailing slash to block control endpoints.
        val decoded = if (segments.isEmpty()) "/" else "/" + segments.joinToString("/")
        val normalized = decoded.trimEnd('/').lowercase().ifEmpty { "/" }
        if (normalized in BLOCKED_LOOPBACK_PATHS) return false
        return true
    }

    fun fromInetAddress(address: InetAddress): ParsedIp {
        val raw = address.address
        val scope = if (address is Inet6Address) {
            val nif = address.scopedInterface
            when {
                nif != null -> nif.name
                address.scopeId > 0 -> address.scopeId.toString()
                else -> null
            }
        } else null
        if (raw.size == 16 && isIpv4MappedBytes(raw)) {
            return ParsedIp(raw.copyOfRange(12, 16), scopeId = null, wasIpv4Mapped = true)
        }
        return ParsedIp(raw, scopeId = scope, wasIpv4Mapped = false)
    }

    /**
     * Strict zero-DNS numeric IPv4/IPv6 literal parser.
     * Rejects octal/hex/short IPv4 encodings, trailing dots, invalid scopes, and malformed IPv6.
     */
    fun parseIpLiteral(raw: String): ParsedIp? {
        if (raw.isEmpty()) return null
        val unbracketed = stripOptionalIpv6Brackets(raw) ?: return null
        if (unbracketed.isEmpty()) return null

        // If ':' is absent, parse strictly as dotted-quad IPv4.
        if (':' !in unbracketed) {
            val v4 = parseStrictIpv4(unbracketed) ?: return null
            return ParsedIp(v4)
        }

        // Split optional IPv6 scope ID (%wlan0).
        val scopeIdx = unbracketed.indexOf('%')
        val addrPart: String
        val scopeId: String?
        if (scopeIdx >= 0) {
            if (unbracketed.indexOf('%', scopeIdx + 1) >= 0) return null
            addrPart = unbracketed.substring(0, scopeIdx)
            scopeId = unbracketed.substring(scopeIdx + 1)
            if (!SCOPE_REGEX.matches(scopeId)) return null
        } else {
            addrPart = unbracketed
            scopeId = null
        }

        val v6 = parseStrictIpv6(addrPart) ?: return null
        if (isIpv4MappedBytes(v6)) {
            return ParsedIp(v6.copyOfRange(12, 16), scopeId = null, wasIpv4Mapped = true)
        }
        return ParsedIp(v6, scopeId = scopeId, wasIpv4Mapped = false)
    }

    fun isPublicAddress(address: InetAddress): Boolean = isPublicIp(fromInetAddress(address))

    fun isPublicIp(ip: ParsedIp): Boolean {
        if (ip.wasIpv4Mapped) return false
        return if (ip.isIpv4) isPublicIpv4(ip.bytes) else isPublicIpv6(ip.bytes)
    }

    fun isLoopbackIp(ip: ParsedIp): Boolean = if (ip.isIpv4) {
        (ip.bytes[0].toInt() and 0xFF) == 127
    } else {
        isIpv6Loopback(ip.bytes)
    }

    private fun isAllowedLocalSenderIp(ip: ParsedIp): Boolean {
        if (ip.isIpv4) {
            val b0 = ip.bytes[0].toInt() and 0xFF
            val b1 = ip.bytes[1].toInt() and 0xFF
            val b2 = ip.bytes[2].toInt() and 0xFF
            val b3 = ip.bytes[3].toInt() and 0xFF
            // Block cloud metadata endpoints inside link-local range.
            if (b0 == 169 && b1 == 254 &&
                ((b2 == 169 && b3 == 254) || (b2 == 170 && b3 == 2))
            ) {
                return false
            }
            return b0 == 10 ||                                // 10.0.0.0/8 (RFC 1918)
                (b0 == 172 && b1 in 16..31) ||                // 172.16.0.0/12 (RFC 1918)
                (b0 == 192 && b1 == 168) ||                   // 192.168.0.0/16 (RFC 1918)
                (b0 == 100 && b1 in 64..127) ||               // 100.64.0.0/10 (RFC 6598 CGNAT)
                (b0 == 169 && b1 == 254)                      // 169.254.0.0/16 (link-local peer)
        } else {
            val b0 = ip.bytes[0].toInt() and 0xFF
            val b1 = ip.bytes[1].toInt() and 0xFF
            return (b0 and 0xFE) == 0xFC ||                   // fc00::/7 (ULA)
                (b0 == 0xFE && (b1 and 0xC0) == 0x80)         // fe80::/10 (link-local)
        }
    }

    private fun isAllowedProxyIp(ip: ParsedIp, allowLoopback: Boolean): Boolean {
        if (ip.wasIpv4Mapped) return false
        if (isPublicIp(ip)) return true
        if (isLoopbackIp(ip)) return allowLoopback
        if (ip.isIpv4) {
            val b0 = ip.bytes[0].toInt() and 0xFF
            val b1 = ip.bytes[1].toInt() and 0xFF
            val b2 = ip.bytes[2].toInt() and 0xFF
            val b3 = ip.bytes[3].toInt() and 0xFF
            if (b0 == 169 && b1 == 254 &&
                ((b2 == 169 && b3 == 254) || (b2 == 170 && b3 == 2))
            ) {
                return false
            }
            return b0 == 10 ||
                (b0 == 172 && b1 in 16..31) ||
                (b0 == 192 && b1 == 168) ||
                (b0 == 100 && b1 in 64..127)
        } else {
            if (ip.wasIpv4Mapped) return false
            val b0 = ip.bytes[0].toInt() and 0xFF
            return (b0 and 0xFE) == 0xFC // fc00::/7 (ULA)
        }
    }

    private fun isPublicIpv4(bytes: ByteArray): Boolean {
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        return when {
            b0 == 0 -> false                                  // 0.0.0.0/8 (unspecified / this network)
            b0 == 10 -> false                                 // 10.0.0.0/8 (RFC 1918)
            b0 == 100 && b1 in 64..127 -> false               // 100.64.0.0/10 (CGNAT)
            b0 == 127 -> false                                // 127.0.0.0/8 (loopback)
            b0 == 169 && b1 == 254 -> false                   // 169.254.0.0/16 (link-local / metadata)
            b0 == 172 && b1 in 16..31 -> false                // 172.16.0.0/12 (RFC 1918)
            b0 == 192 && b1 == 0 && b2 == 0 -> false          // 192.0.0.0/24 (IETF protocol)
            b0 == 192 && b1 == 0 && b2 == 2 -> false          // 192.0.2.0/24 (TEST-NET-1)
            b0 == 192 && b1 == 88 && b2 == 99 -> false        // 192.88.99.0/24 (deprecated 6to4 relay)
            b0 == 192 && b1 == 168 -> false                   // 192.168.0.0/16 (RFC 1918)
            b0 == 198 && (b1 == 18 || b1 == 19) -> false      // 198.18.0.0/15 (benchmarking)
            b0 == 198 && b1 == 51 && b2 == 100 -> false       // 198.51.100.0/24 (TEST-NET-2)
            b0 == 203 && b1 == 0 && b2 == 113 -> false        // 203.0.113.0/24 (TEST-NET-3)
            b0 >= 224 -> false                                // 224.0.0.0/4 multicast + 240.0.0.0/4 reserved/broadcast
            else -> true
        }
    }

    private fun isPublicIpv6(bytes: ByteArray): Boolean {
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        // Allow only Global Unicast 2000::/3 minus special-use sub-ranges.
        // This implicitly rejects ::/128, ::1/128, ::/96, ::ffff:0:0/96, 64:ff9b::/96,
        // 64:ff9b:1::/48, 100::/64, fc00::/7, fe80::/10, fec0::/10, ff00::/8, etc.
        if ((b0 and 0xE0) != 0x20) return false
        if (b0 == 0x20 && b1 == 0x01) {
            // 2001::/32 (Teredo)
            if (b2 == 0x00 && b3 == 0x00) return false
            // 2001:2::/48 (benchmarking)
            if (b2 == 0x00 && b3 == 0x02 && bytes[4].toInt() == 0 && bytes[5].toInt() == 0) return false
            // 2001:10::/28 (ORCHID) and 2001:20::/28 (ORCHIDv2)
            if (b2 == 0x00 && ((b3 and 0xF0) == 0x10 || (b3 and 0xF0) == 0x20)) return false
            // 2001:db8::/32 (documentation)
            if (b2 == 0x0D && b3 == 0xB8) return false
        }
        // 2002::/16 (6to4 — embeds arbitrary IPv4)
        if (b0 == 0x20 && b1 == 0x02) return false
        return true
    }

    private fun isIpv6Loopback(bytes: ByteArray): Boolean {
        for (i in 0 until 15) {
            if (bytes[i].toInt() != 0) return false
        }
        return bytes[15].toInt() == 1
    }

    private fun isIpv4MappedBytes(bytes: ByteArray): Boolean {
        for (i in 0 until 10) {
            if (bytes[i].toInt() != 0) return false
        }
        return (bytes[10].toInt() and 0xFF) == 0xFF && (bytes[11].toInt() and 0xFF) == 0xFF
    }

    private fun stripOptionalIpv6Brackets(raw: String): String? {
        if (!raw.startsWith("[") && !raw.endsWith("]")) return raw
        if (raw.startsWith("[") && raw.endsWith("]") && raw.length > 2) {
            val inner = raw.substring(1, raw.length - 1)
            if ('[' in inner || ']' in inner) return null
            return inner
        }
        return null
    }

    internal fun hasBackslashBeforePathEnd(raw: String): Boolean {
        for (ch in raw) {
            if (ch == '?' || ch == '#') return false
            if (ch == '\\') return true
        }
        return false
    }

    private fun parseStrictIpv4(s: String): ByteArray? {
        val parts = s.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0 until 4) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3) return null
            if (p.length > 1 && p[0] == '0') return null // reject octal/leading zeros
            var value = 0
            for (ch in p) {
                if (ch !in '0'..'9') return null
                value = value * 10 + (ch - '0')
            }
            if (value > 255) return null
            out[i] = value.toByte()
        }
        return out
    }

    private fun parseStrictIpv6(s: String): ByteArray? {
        if (s.isEmpty() || s.length > 45) return null
        val doubleColon = s.indexOf("::")
        if (doubleColon >= 0 && s.indexOf("::", doubleColon + 1) >= 0) return null

        val leftStr = if (doubleColon >= 0) s.substring(0, doubleColon) else s
        val rightStr = if (doubleColon >= 0) s.substring(doubleColon + 2) else null

        val leftGroups = if (leftStr.isEmpty()) emptyList() else leftStr.split(':')
        val rightGroups = if (rightStr.isNullOrEmpty()) emptyList() else rightStr.split(':')

        // Only the very last group may be an embedded dotted-quad IPv4 address.
        val tailList = if (rightStr != null) rightGroups else leftGroups
        var embeddedV4: ByteArray? = null
        val effectiveLeft: List<String>
        val effectiveRight: List<String>
        if (tailList.isNotEmpty() && '.' in tailList.last()) {
            embeddedV4 = parseStrictIpv4(tailList.last()) ?: return null
            if (rightStr != null) {
                effectiveLeft = leftGroups
                effectiveRight = rightGroups.dropLast(1)
            } else {
                effectiveLeft = leftGroups.dropLast(1)
                effectiveRight = emptyList()
            }
        } else {
            effectiveLeft = leftGroups
            effectiveRight = rightGroups
        }

        val totalGroups = if (embeddedV4 != null) 6 else 8
        val parsedCount = effectiveLeft.size + effectiveRight.size
        if (doubleColon >= 0) {
            if (parsedCount >= totalGroups) return null
        } else {
            if (parsedCount != totalGroups) return null
        }

        val out = ByteArray(16)
        var byteIdx = 0
        for (g in effectiveLeft) {
            val v = parseHextet(g) ?: return null
            out[byteIdx++] = ((v ushr 8) and 0xFF).toByte()
            out[byteIdx++] = (v and 0xFF).toByte()
        }
        if (doubleColon >= 0) {
            val zeroGroups = totalGroups - parsedCount
            byteIdx += zeroGroups * 2
        }
        for (g in effectiveRight) {
            val v = parseHextet(g) ?: return null
            out[byteIdx++] = ((v ushr 8) and 0xFF).toByte()
            out[byteIdx++] = (v and 0xFF).toByte()
        }
        if (embeddedV4 != null) {
            System.arraycopy(embeddedV4, 0, out, 12, 4)
        }
        return out
    }

    private fun parseHextet(s: String): Int? {
        if (s.isEmpty() || s.length > 4) return null
        var value = 0
        for (ch in s) {
            val digit = when (ch) {
                in '0'..'9' -> ch - '0'
                in 'a'..'f' -> ch - 'a' + 10
                in 'A'..'F' -> ch - 'A' + 10
                else -> return null
            }
            value = (value shl 4) or digit
        }
        return value
    }

    fun buildGuardedOkHttpClient(
        policy: OutboundSessionPolicy,
        proxyConfig: ProxyConfig? = null,
        dns: Dns = Dns.SYSTEM,
        socketFactory: SocketFactory = SocketFactory.getDefault(),
        connectTimeoutSec: Long = 30,
        readTimeoutSec: Long = 30,
    ): OkHttpClient {
        val effectivePolicy = policy.withProxyRequired(proxyConfig != null)
        val proxyResolver: (() -> ResolvedProxy)? = if (proxyConfig != null) {
            val cached = lazy { validateAndPinProxy(proxyConfig, dns) }
            val resolve: () -> ResolvedProxy = { cached.value }
            resolve
        } else {
            null
        }

        val builder = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .cache(null)
            .dns(GuardedDns(effectivePolicy, dns))
            .socketFactory(GuardedSocketFactory(effectivePolicy, proxyResolver, socketFactory))
            .addInterceptor(OutboundRedirectInterceptor(effectivePolicy, proxyResolver))
            .addNetworkInterceptor(OutboundNetworkInterceptor(effectivePolicy, proxyResolver))

        if (effectivePolicy.mode == OutboundSessionMode.PUBLIC_HTTPS_ONLY) {
            // Physically disallow CLEARTEXT at the OkHttp transport layer.
            builder.connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
        }

        if (proxyResolver != null) {
            builder.proxySelector(GuardedProxySelector(effectivePolicy, proxyResolver))
        } else {
            builder.proxy(Proxy.NO_PROXY)
        }

        return builder.build()
    }
}

internal class GuardedDns(
    private val policy: OutboundSessionPolicy,
    private val delegate: Dns = Dns.SYSTEM,
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        policy.resolveAllowedAddresses(hostname, delegate)
}

internal class GuardedProxySelector(
    private val policy: OutboundSessionPolicy,
    private val proxyResolver: () -> ResolvedProxy,
) : ProxySelector() {
    override fun select(uri: URI?): MutableList<Proxy> {
        if (uri == null) {
            throw IllegalArgumentException("Blocked null proxy URI")
        }
        return if (policy.shouldBypassProxy(uri)) {
            mutableListOf(Proxy.NO_PROXY)
        } else {
            mutableListOf(proxyResolver().toJavaProxy())
        }
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {}
}

internal class GuardedSocketFactory(
    private val policy: OutboundSessionPolicy,
    private val proxyResolver: (() -> ResolvedProxy)? = null,
    private val delegate: SocketFactory = SocketFactory.getDefault(),
) : SocketFactory() {

    override fun createSocket(): Socket = GuardedSocket()

    override fun createSocket(host: String, port: Int): Socket {
        throw OutboundMediaException("Direct hostname socket creation blocked")
    }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket {
        throw OutboundMediaException("Direct hostname socket creation blocked")
    }

    override fun createSocket(address: InetAddress, port: Int): Socket {
        verifyDestination(address, port)
        return delegate.createSocket(address, port)
    }

    override fun createSocket(
        address: InetAddress,
        port: Int,
        localAddress: InetAddress,
        localPort: Int,
    ): Socket {
        verifyDestination(address, port)
        return delegate.createSocket(address, port, localAddress, localPort)
    }

    private fun verifyDestination(address: InetAddress?, port: Int) {
        if (address == null || port !in 1..65535) {
            throw OutboundMediaException("Blocked unresolved or invalid socket destination")
        }
        // Check direct allowlist first so internal loopback / approved sender sockets
        // never fail due to an unresolvable or invalid optional proxy.
        if (policy.isAllowedDirectConnection(address, port)) {
            return
        }
        val pinnedProxy = proxyResolver?.invoke()?.socketAddress
        if (pinnedProxy != null && sameSocketAddress(address, port, pinnedProxy)) {
            return
        }
        throw OutboundMediaException("Blocked outbound socket connection")
    }

    private inner class GuardedSocket : Socket() {
        override fun connect(endpoint: SocketAddress?) = connect(endpoint, 0)

        override fun connect(endpoint: SocketAddress?, timeout: Int) {
            val inetEndpoint = endpoint as? InetSocketAddress
                ?: throw OutboundMediaException("Blocked non-INET socket destination")
            verifyDestination(inetEndpoint.address, inetEndpoint.port)
            super.connect(endpoint, timeout)
        }
    }
}

private fun sameSocketAddress(address: InetAddress, port: Int, target: InetSocketAddress): Boolean {
    if (port != target.port) return false
    val targetAddr = target.address ?: return false
    return OutboundMediaPolicy.fromInetAddress(address)
        .sameAddress(OutboundMediaPolicy.fromInetAddress(targetAddr))
}

internal class OutboundRedirectInterceptor(
    private val policy: OutboundSessionPolicy,
    private val proxyResolver: (() -> ResolvedProxy)? = null,
    private val maxRedirects: Int = OutboundMediaPolicy.MAX_REDIRECTS,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        if (!policy.validateRequestUrl(request.url)) {
            throw OutboundMediaException("Blocked outbound media URL")
        }
        if (proxyResolver != null && !policy.shouldBypassProxy(request.url)) {
            // Resolve and pin proxy eagerly on the OkHttp background thread (fail-closed).
            proxyResolver.invoke()
        }

        var redirects = 0
        while (true) {
            val response = chain.proceed(request)
            if (response.code !in REDIRECT_CODES) {
                return response
            }
            val location = response.header("Location") ?: return response
            if (location.length > OutboundMediaPolicy.MAX_URL_LENGTH ||
                location.any { it.isISOControl() } ||
                OutboundMediaPolicy.hasBackslashBeforePathEnd(location)
            ) {
                response.close()
                throw OutboundMediaException("Blocked invalid redirect Location")
            }
            if (++redirects > maxRedirects) {
                response.close()
                throw OutboundMediaException("Too many redirects")
            }
            val fromUrl = request.url
            val nextUrl = fromUrl.resolve(location)
            if (nextUrl == null || !policy.validateRedirect(fromUrl, nextUrl)) {
                response.close()
                throw OutboundMediaException("Blocked unsafe redirect target")
            }
            if (proxyResolver != null && !policy.shouldBypassProxy(nextUrl)) {
                proxyResolver.invoke()
            }

            val reqBuilder = request.newBuilder().url(nextUrl)
            if (!sameOrigin(fromUrl, nextUrl)) {
                reqBuilder.removeHeader("Authorization")
                reqBuilder.removeHeader("Proxy-Authorization")
                reqBuilder.removeHeader("Cookie")
            }
            val method = request.method
            if (response.code == 303 && method != "HEAD") {
                reqBuilder.method("GET", null)
            } else if ((response.code == 301 || response.code == 302) && method == "POST") {
                reqBuilder.method("GET", null)
            }
            response.close()
            request = reqBuilder.build()
        }
    }

    private fun sameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.scheme == b.scheme && a.host == b.host && a.port == b.port

    private companion object {
        val REDIRECT_CODES = setOf(300, 301, 302, 303, 307, 308)
    }
}

internal class OutboundNetworkInterceptor(
    private val policy: OutboundSessionPolicy,
    private val proxyResolver: (() -> ResolvedProxy)? = null,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (!policy.validateRequestUrl(url)) {
            throw OutboundMediaException("Blocked outbound media request on wire")
        }
        val connection = chain.connection()
        if (connection != null) {
            val route = connection.route()
            val remote = route.socketAddress
            val remoteAddr = remote.address
                ?: throw OutboundMediaException("Blocked unresolved connection address")
            if (route.proxy.type() == Proxy.Type.DIRECT) {
                if (!policy.isAllowedDirectConnection(remoteAddr, remote.port)) {
                    throw OutboundMediaException("Blocked direct connection to unauthorized address")
                }
                if (policy.requireProxyForPublic && !policy.shouldBypassProxy(url)) {
                    throw OutboundMediaException("Blocked direct bypass of configured proxy")
                }
            } else {
                val pinned = proxyResolver?.invoke()?.socketAddress
                    ?: throw OutboundMediaException("Blocked unexpected proxy route")
                val routeProxyAddr = route.proxy.address() as? InetSocketAddress
                    ?: throw OutboundMediaException("Blocked unresolved proxy route")
                val proxyIp = routeProxyAddr.address
                    ?: throw OutboundMediaException("Blocked unresolved proxy address")
                if (!sameSocketAddress(proxyIp, routeProxyAddr.port, pinned)) {
                    throw OutboundMediaException("Blocked connection to unapproved proxy")
                }
                // For HTTP proxies, route.socketAddress is the proxy itself.
                // For SOCKS proxies, route.socketAddress is the resolved target host.
                if (route.proxy.type() == Proxy.Type.HTTP) {
                    if (!sameSocketAddress(remoteAddr, remote.port, pinned)) {
                        throw OutboundMediaException("Blocked HTTP proxy destination mismatch")
                    }
                } else {
                    val targetParsed = OutboundMediaPolicy.fromInetAddress(remoteAddr)
                    if (!OutboundMediaPolicy.isPublicIp(targetParsed)) {
                        throw OutboundMediaException("Blocked non-public SOCKS proxy target")
                    }
                }
            }
            if (policy.requiresTlsFor(url) && (!url.isHttps || connection.handshake() == null)) {
                throw OutboundMediaException("Blocked cleartext transport for HTTPS media")
            }
        }
        return chain.proceed(request)
    }
}
