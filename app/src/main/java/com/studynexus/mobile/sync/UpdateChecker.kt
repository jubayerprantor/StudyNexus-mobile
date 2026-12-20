package com.studynexus.mobile.sync

import com.studynexus.mobile.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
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
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/jubayerprantor/StudyNexus-mobile/releases/latest"
    const val RELEASES_PAGE = "https://github.com/jubayerprantor/StudyNexus-mobile/releases"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkLatest(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            throw IllegalStateException("GitHub returned HTTP $code")
        }
        val body = conn.inputStream.bufferedReader().readText()
        val obj = json.parseToJsonElement(body).jsonObject
        val tag = obj["tag_name"]?.jsonPrimitive?.content ?: ""
        val htmlUrl = obj["html_url"]?.jsonPrimitive?.content ?: RELEASES_PAGE
        val current = BuildConfig.VERSION_NAME
        val hasNewer = compareVersions(tag.removePrefix("v"), current.removePrefix("v")) > 0
        UpdateCheckResult(
            currentVersion = current,
            latestTag = tag.ifBlank { current },
            releaseUrl = htmlUrl,
            hasUpdate = hasNewer,
        )
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val len = maxOf(pa.size, pb.size)
        for (i in 0 until len) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
