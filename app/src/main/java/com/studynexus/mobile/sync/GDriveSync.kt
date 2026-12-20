package com.studynexus.mobile.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.studynexus.mobile.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Google Drive (`drive.appdata`) OAuth 2.0 PKCE + `.json.gz` snapshot sync.
 * Never syncs live SQLite WAL files directly — always exports/restores `studynexus-desktop-1.0` JSON.
 */
class GDriveSync(private val context: Context) {
    private val prefs = context.getSharedPreferences("studynexus_gdrive_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val refreshMutex = Mutex()

    private val _isConnected = MutableStateFlow(hasStoredTokens())
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _lastSyncStatus = MutableStateFlow<String?>(null)
    val lastSyncStatus: StateFlow<String?> = _lastSyncStatus.asStateFlow()

    private val _lastSyncedAt = MutableStateFlow(prefs.getString(KEY_LAST_SYNCED_AT, null))
    val lastSyncedAt: StateFlow<String?> = _lastSyncedAt.asStateFlow()

    data class DriveSnapshotMeta(
        val id: String,
        val name: String,
        val modifiedTime: String?,
        val sizeBytes: Long?,
    ) {
        val platformLabel: String
            get() = when {
                name.endsWith("-android$SNAPSHOT_EXT") -> "Android"
                name.endsWith("-desktop$SNAPSHOT_EXT") -> "Desktop"
                else -> "Snapshot"
            }
    }

    fun isConfigured(): Boolean = BuildConfig.GDRIVE_CLIENT_ID.isNotBlank()

    fun beginConnect(contextForLaunch: Context) {
        val clientId = BuildConfig.GDRIVE_CLIENT_ID.trim()
        require(clientId.isNotEmpty()) {
            "GDRIVE_CLIENT_ID is not configured in this build."
        }
        val verifier = generateCodeVerifier()
        val challenge = sha256Challenge(verifier)
        prefs.edit().putString(KEY_PKCE_VERIFIER, verifier).apply()

        val authUri = Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", SCOPE_APPDATA)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .build()

        val intent = Intent(Intent.ACTION_VIEW, authUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        contextForLaunch.startActivity(intent)
    }

    suspend fun handleOAuthRedirect(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        if (uri.scheme != "com.studynexus.mobile" && !(uri.scheme == "studynexus" && uri.host == "oauth2redirect")) {
            return@withContext false
        }
        val error = uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            _lastSyncStatus.value = "Google Drive sign-in cancelled ($error). Use local JSON export/import."
            return@withContext true
        }
        val code = uri.getQueryParameter("code") ?: return@withContext false
        val verifier = prefs.getString(KEY_PKCE_VERIFIER, null) ?: return@withContext false
        val clientId = BuildConfig.GDRIVE_CLIENT_ID.trim()

        val body = listOf(
            "client_id" to clientId,
            "code" to code,
            "code_verifier" to verifier,
            "grant_type" to "authorization_code",
            "redirect_uri" to REDIRECT_URI,
        ).joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

        val tokenResp = postForm("https://oauth2.googleapis.com/token", body)
        val parsed = json.decodeFromString<TokenResponse>(tokenResp)
        storeTokens(parsed)
        _lastSyncStatus.value = "Connected to Google Drive (drive.appdata)."
        true
    }

    suspend fun uploadSnapshot(backupJson: String) = withContext(Dispatchers.IO) {
        val token = getValidAccessToken()
        val gzBytes = gzipCompress(backupJson.toByteArray(Charsets.UTF_8))
        val stamp = java.time.format.DateTimeFormatter
            .ofPattern("yyyyMMdd-HHmmss")
            .withZone(java.time.ZoneOffset.UTC)
            .format(java.time.Instant.now())
        val filename = "${BACKUP_PREFIX}${stamp}-android$SNAPSHOT_EXT"

        val boundary = "studynexus_boundary_${System.currentTimeMillis()}"
        val metadata = """{"name":"$filename","parents":["appDataFolder"]}"""

        val out = ByteArrayOutputStream()
        out.write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n".toByteArray())
        out.write("--$boundary\r\nContent-Type: application/gzip\r\n\r\n".toByteArray())
        out.write(gzBytes)
        out.write("\r\n--$boundary--\r\n".toByteArray())

        val conn = openHttp(
            url = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart",
            method = "POST",
            token = token,
        ).apply {
            doOutput = true
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        }
        conn.outputStream.use { it.write(out.toByteArray()) }
        val code = conn.responseCode
        if (code == 401) {
            clearAuthOnRevoked()
            throw IllegalStateException("Google Drive session expired (HTTP 401). Reconnect Google Drive.")
        }
        if (code !in 200..299) {
            throw IllegalStateException("Drive upload failed (HTTP $code)")
        }
        val nowIso = java.time.Instant.now().toString()
        prefs.edit().putString(KEY_LAST_SYNCED_AT, nowIso).apply()
        _lastSyncedAt.value = nowIso
        _lastSyncStatus.value = "Uploaded $filename (${gzBytes.size / 1024} KB) to Drive."
    }

    suspend fun listSnapshots(limit: Int = 10): List<DriveSnapshotMeta> = withContext(Dispatchers.IO) {
        val token = getValidAccessToken()
        val orderBy = URLEncoder.encode("modifiedTime desc", "UTF-8")
        val fields = URLEncoder.encode("files(id,name,modifiedTime,size)", "UTF-8")
        val url = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=$fields&orderBy=$orderBy&pageSize=$limit"
        val conn = openHttp(url = url, method = "GET", token = token)
        val code = conn.responseCode
        if (code == 401) {
            clearAuthOnRevoked()
            throw IllegalStateException("Google Drive session expired (HTTP 401). Reconnect Google Drive.")
        }
        if (code !in 200..299) {
            throw IllegalStateException("Drive list failed (HTTP $code)")
        }
        val body = conn.inputStream.bufferedReader().readText()
        val files = json.parseToJsonElement(body).jsonObject["files"]?.jsonArray ?: return@withContext emptyList()
        files.mapNotNull { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            if (!isSupportedSnapshotFilename(name)) {
                return@mapNotNull null
            }
            val mod = obj["modifiedTime"]?.jsonPrimitive?.content
            val size = obj["size"]?.jsonPrimitive?.content?.toLongOrNull()
            DriveSnapshotMeta(id, name, mod, size)
        }
    }

    suspend fun downloadSnapshotById(fileId: String, fileName: String): String = withContext(Dispatchers.IO) {
        val token = getValidAccessToken()
        val conn = openHttp(
            url = "https://www.googleapis.com/drive/v3/files/$fileId?alt=media",
            method = "GET",
            token = token,
        )
        val code = conn.responseCode
        if (code == 401) {
            clearAuthOnRevoked()
            throw IllegalStateException("Google Drive session expired (HTTP 401). Reconnect Google Drive.")
        }
        if (code !in 200..299) {
            throw IllegalStateException("Drive download failed (HTTP $code)")
        }
        val bytes = conn.inputStream.use { it.readBytes() }
        val jsonText = gzipDecompress(bytes).toString(Charsets.UTF_8)
        val nowIso = java.time.Instant.now().toString()
        prefs.edit().putString(KEY_LAST_SYNCED_AT, nowIso).apply()
        _lastSyncedAt.value = nowIso
        _lastSyncStatus.value = "Downloaded $fileName from Drive."
        jsonText
    }

    suspend fun downloadLatestSnapshot(): String = withContext(Dispatchers.IO) {
        val token = getValidAccessToken()
        val (fileId, fileName) = findLatestSnapshotFile(token)
            ?: throw IllegalStateException("No snapshot found in Drive appDataFolder. Ensure Mobile uses the same Google Cloud Project as Desktop.")
        downloadSnapshotById(fileId, fileName)
    }

    fun savePreRestoreSafetyBackup(rawJson: String) {
        val file = File(context.filesDir, SAFETY_BACKUP_FILE)
        val gz = gzipCompress(rawJson.toByteArray(Charsets.UTF_8))
        file.writeBytes(gz)
        prefs.edit().putString(KEY_SAFETY_BACKUP_AT, java.time.Instant.now().toString()).apply()
    }

    fun hasPreRestoreSafetyBackup(): Boolean =
        File(context.filesDir, SAFETY_BACKUP_FILE).exists()

    fun preRestoreSafetyTimestamp(): String? =
        prefs.getString(KEY_SAFETY_BACKUP_AT, null)

    fun loadPreRestoreSafetyBackup(): String {
        val file = File(context.filesDir, SAFETY_BACKUP_FILE)
        require(file.exists()) { "No pre-restore safety backup found." }
        return gzipDecompress(file.readBytes()).toString(Charsets.UTF_8)
    }

    fun disconnect() {
        prefs.edit().clear().apply()
        _isConnected.value = false
        _lastSyncedAt.value = null
        _lastSyncStatus.value = "Disconnected Google Drive."
    }

    private fun findLatestSnapshotFile(token: String): Pair<String, String>? {
        val orderBy = URLEncoder.encode("modifiedTime desc", "UTF-8")
        val url = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=files(id,name)&orderBy=$orderBy&pageSize=20"
        val conn = openHttp(url = url, method = "GET", token = token)
        if (conn.responseCode == 401) {
            clearAuthOnRevoked()
            throw IllegalStateException("Google Drive session expired (HTTP 401). Reconnect Google Drive.")
        }
        if (conn.responseCode !in 200..299) return null
        val body = conn.inputStream.bufferedReader().readText()
        val files = json.parseToJsonElement(body).jsonObject["files"]?.jsonArray ?: return null
        for (el in files) {
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.content ?: continue
            val name = obj["name"]?.jsonPrimitive?.content ?: continue
            if (isSupportedSnapshotFilename(name)) {
                return id to name
            }
        }
        return null
    }

    private suspend fun getValidAccessToken(): String = refreshMutex.withLock {
        val access = prefs.getString(KEY_ACCESS_TOKEN, null)
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        if (!access.isNullOrBlank() && System.currentTimeMillis() < expiresAt) {
            return@withLock access
        }
        val refresh = prefs.getString(KEY_REFRESH_TOKEN, null)
            ?: throw IllegalStateException("Not connected to Google Drive.")
        val clientId = BuildConfig.GDRIVE_CLIENT_ID.trim()
        val body = "client_id=${URLEncoder.encode(clientId, "UTF-8")}&refresh_token=${URLEncoder.encode(refresh, "UTF-8")}&grant_type=refresh_token"
        val resp = postForm("https://oauth2.googleapis.com/token", body)
        val parsed = json.decodeFromString<TokenResponse>(resp)
        storeTokens(parsed)
        parsed.accessToken
    }

    private fun clearAuthOnRevoked() {
        prefs.edit().clear().apply()
        _isConnected.value = false
        _lastSyncedAt.value = null
        _lastSyncStatus.value = "Google Drive access revoked or expired. Please reconnect."
    }

    private fun openHttp(url: String, method: String, token: String? = null): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
        }
    }

    private fun storeTokens(resp: TokenResponse) {
        val expiresAt = System.currentTimeMillis() + ((resp.expiresIn - 60L).coerceAtLeast(60L) * 1000L)
        prefs.edit().apply {
            putString(KEY_ACCESS_TOKEN, resp.accessToken)
            if (!resp.refreshToken.isNullOrBlank()) {
                putString(KEY_REFRESH_TOKEN, resp.refreshToken)
            }
            putLong(KEY_EXPIRES_AT, expiresAt)
        }.apply()
        _isConnected.value = true
    }

    private fun hasStoredTokens(): Boolean {
        return !prefs.getString(KEY_ACCESS_TOKEN, null).isNullOrBlank() ||
            !prefs.getString(KEY_REFRESH_TOKEN, null).isNullOrBlank()
    }

    private fun postForm(endpoint: String, body: String): String {
        val conn = openHttp(url = endpoint, method = "POST").apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val errBody = runCatching { conn.errorStream?.bufferedReader()?.readText().orEmpty() }.getOrDefault("")
            if (code == 401 || (code == 400 && errBody.contains("invalid_grant", ignoreCase = true))) {
                clearAuthOnRevoked()
            }
            throw IllegalStateException("OAuth token request failed (HTTP $code)")
        }
        return conn.inputStream.bufferedReader().readText()
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun sha256Challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun gzipCompress(raw: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(raw) }
        return bos.toByteArray()
    }

    private fun gzipDecompress(gz: ByteArray): ByteArray {
        return GZIPInputStream(ByteArrayInputStream(gz)).use { it.readBytes() }
    }

    @Serializable
    private data class TokenResponse(
        val access_token: String,
        val refresh_token: String? = null,
        val expires_in: Long = 3600L,
    ) {
        val accessToken: String get() = access_token
        val refreshToken: String? get() = refresh_token
        val expiresIn: Long get() = expires_in
    }

    companion object {
        private fun isSupportedSnapshotFilename(name: String): Boolean {
            return (name.startsWith(BACKUP_PREFIX) || name.startsWith(LEGACY_SNAPSHOT_PREFIX)) &&
                name.endsWith(SNAPSHOT_EXT)
        }

        private const val REDIRECT_URI = "com.studynexus.mobile:/oauth2redirect"
        private const val SCOPE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
        private const val BACKUP_PREFIX = "sn-backup-"
        private const val LEGACY_SNAPSHOT_PREFIX = "studynexus-snapshot-"
        private const val SNAPSHOT_EXT = ".json.gz"
        private const val KEY_PKCE_VERIFIER = "pkce_verifier"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_LAST_SYNCED_AT = "last_synced_at"
        private const val KEY_SAFETY_BACKUP_AT = "safety_backup_at"
        private const val SAFETY_BACKUP_FILE = "pre_restore_safety.json.gz"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
    }
}
