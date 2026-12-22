package com.studynexus.mobile.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URL

object SafeIcsFetcher {
    const val MAX_ICS_BYTES = 5 * 1024 * 1024
    private const val MAX_REDIRECTS = 5
    private const val TIMEOUT_MS = 15_000

    fun normalizeAndValidateIcsUrl(raw: String): URI {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "Calendar URL cannot be empty." }
        val lower = trimmed.lowercase()
        val candidate = when {
            lower.startsWith("webcal://") -> "https://${trimmed.substring(9)}"
            lower.startsWith("https://") -> trimmed
            else -> throw IllegalArgumentException("Calendar URL must use https:// or webcal://.")
        }
        val uri = runCatching { URI(candidate) }.getOrElse {
            throw IllegalArgumentException("Invalid calendar URL.")
        }
        require(uri.scheme.equals("https", ignoreCase = true)) { "Calendar URL must use https://." }
        val host = uri.host?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Calendar URL is missing a host.")
        require(uri.userInfo == null) { "Calendar URL cannot contain credentials." }
        validatePublicHost(host)
        return uri
    }

    internal fun validatePublicHost(host: String) {
        val lower = host.lowercase()
        if (lower == "localhost" || lower.endsWith(".localhost") || lower.endsWith(".local")) {
            throw IllegalArgumentException("Localhost and local network hosts are blocked.")
        }
        val addresses = runCatching { InetAddress.getAllByName(host) }.getOrElse {
            throw IllegalArgumentException("Could not resolve calendar host.")
        }
        if (addresses.isEmpty() || addresses.any { isDisallowedIp(it) }) {
            throw IllegalArgumentException("Private, loopback, or link-local IP addresses are blocked.")
        }
    }

    internal fun isDisallowedIp(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return true
        }
        val bytes = addr.address
        if (addr is Inet4Address && bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0) return true // 0.0.0.0/8
            if (b0 == 100 && b1 in 64..127) return true // 100.64.0.0/10 CGNAT
        }
        if (addr is Inet6Address && bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            if ((b0 and 0xFE) == 0xFC) return true // fc00::/7 unique local
        }
        return false
    }

    fun readInputStreamWithCap(stream: InputStream, maxBytes: Int = MAX_ICS_BYTES): String {
        val buf = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException("Calendar feed exceeds ${maxBytes / (1024 * 1024)} MB limit.")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray().toString(Charsets.UTF_8)
    }

    suspend fun fetch(rawUrl: String): String = withContext(Dispatchers.IO) {
        var currentUri = normalizeAndValidateIcsUrl(rawUrl)
        var redirects = 0

        while (true) {
            val conn = (URL(currentUri.toString()).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", "StudyNexusMobile/0.1")
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IllegalStateException("Redirect missing Location header.")
                redirects++
                if (redirects > MAX_REDIRECTS) throw IllegalStateException("Too many redirects.")
                val nextUri = currentUri.resolve(location)
                if (!nextUri.scheme.equals("https", ignoreCase = true)) {
                    throw IllegalArgumentException("Redirect target must use https://.")
                }
                val nextHost = nextUri.host?.takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException("Redirect target missing host.")
                validatePublicHost(nextHost)
                currentUri = nextUri
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IllegalStateException("Calendar server returned HTTP $code.")
            }
            if (conn.contentLengthLong > MAX_ICS_BYTES) {
                conn.disconnect()
                throw IllegalArgumentException("Calendar feed exceeds 5 MB limit.")
            }
            return@withContext conn.inputStream.use { readInputStreamWithCap(it, MAX_ICS_BYTES) }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }
}
