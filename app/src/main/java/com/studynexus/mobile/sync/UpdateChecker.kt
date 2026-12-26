package com.studynexus.mobile.sync

import com.studynexus.mobile.data.UserFacingException
import com.studynexus.mobile.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

data class UpdateCheckResult(
    val currentVersion: String,
    val latestTag: String,
    val releaseUrl: String,
    val hasUpdate: Boolean,
)

object UpdateChecker {
    private const val RELEASES_API = "https://api.github.com/repos/jubayerprantor/StudyNexus-mobile/releases?per_page=30"
    const val RELEASES_PAGE = "https://github.com/jubayerprantor/StudyNexus-mobile/releases"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkLatest(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            throw UserFacingException("GitHub didn't answer as expected (error $code). Try again later.")
        }
        val body = GDriveSync.readText(conn.inputStream, maxBytes = 5 * 1024 * 1024)
        val current = BuildConfig.VERSION_NAME
        val releases = json.parseToJsonElement(body).jsonArray.map { it.jsonObject }
            .filter { it["draft"]?.jsonPrimitive?.booleanOrNull != true }
            .associateBy { it["tag_name"]?.jsonPrimitive?.content.orEmpty() }
        val tag = newestFor(current, releases.keys).orEmpty()
        val htmlUrl = releases[tag]?.get("html_url")?.jsonPrimitive?.content.let(::safeReleaseUrl)
        val hasNewer = tag.isNotEmpty() && compareVersions(tag, current) > 0
        UpdateCheckResult(
            currentVersion = current,
            latestTag = tag.ifBlank { current },
            releaseUrl = htmlUrl,
            hasUpdate = hasNewer,
        )
    }

    /** Only this project's own releases are opened, whatever the answer says. */
    internal fun safeReleaseUrl(url: String?): String = url?.takeIf { it.startsWith("$RELEASES_PAGE/") } ?: RELEASES_PAGE

    /** The newest release for someone on [current]. Betas are only offered to people on a beta. */
    internal fun newestFor(current: String, tags: Collection<String>): String? =
        tags.filter { VERSION.matches(it) && ('-' in current || '-' !in it) }.maxWithOrNull(::compareVersions)

    /** Semantic versioning order: 0.1.0-beta.2 < 0.1.0-beta.10 < 0.1.0-rc.1 < 0.1.0. */
    internal fun compareVersions(a: String, b: String): Int {
        fun numbers(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val (na, nb) = numbers(a) to numbers(b)
        for (i in 0 until maxOf(na.size, nb.size)) {
            val order = na.getOrElse(i) { 0 }.compareTo(nb.getOrElse(i) { 0 })
            if (order != 0) return order
        }

        val pa = a.substringAfter('-', "")
        val pb = b.substringAfter('-', "")
        if (pa.isEmpty() || pb.isEmpty()) return pb.length.compareTo(pa.length)
        val (ia, ib) = pa.split('.') to pb.split('.')
        for (i in 0 until minOf(ia.size, ib.size)) {
            val (x, y) = ia[i].toIntOrNull() to ib[i].toIntOrNull()
            val order = when {
                x != null && y != null -> x.compareTo(y)
                x != null -> -1
                y != null -> 1
                else -> ia[i].compareTo(ib[i])
            }
            if (order != 0) return order
        }
        return ia.size.compareTo(ib.size)
    }

    private val VERSION = Regex("v?\\d+(\\.\\d+)*(-[0-9A-Za-z.-]+)?")
}
