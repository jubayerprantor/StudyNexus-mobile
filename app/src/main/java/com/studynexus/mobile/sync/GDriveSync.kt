package com.studynexus.mobile.sync

import java.security.GeneralSecurityException
import com.studynexus.mobile.data.userMessage
import com.studynexus.mobile.data.UserFacingException
import com.studynexus.mobile.data.AppLogger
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
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Google Drive (`drive.appdata`) OAuth 2.0 PKCE + `.json.gz` snapshot sync.
 * Never syncs live SQLite WAL files directly — always exports/restores `studynexus-desktop-1.0` JSON.
 */
class GDriveSync internal constructor(
    private val context: Context,
    private val clientId: String,
    box: SecretBox,
    /** Sends a form and returns the status code and the answer. */
    private val sendForm: (endpoint: String, body: String) -> Pair<Int, String>,
) {
    constructor(context: Context) : this(context, BuildConfig.GDRIVE_CLIENT_ID.trim(), KeystoreSecretBox(), ::sendFormOverHttp)

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val tokens = DriveTokenStore(prefs, box)
    private val pendingSignIn = PendingSignIn(prefs)
    private val json = Json { ignoreUnknownKeys = true }
    private val refreshMutex = Mutex()

    private val _isConnected = MutableStateFlow(tokens.hasTokens)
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
                else -> "Older version"
            }
    }

    fun isConfigured(): Boolean = clientId.isNotEmpty()

    /** Encrypts a sign-in that an earlier version stored as plain text. */
    suspend fun protectStoredSignIn() = withContext(Dispatchers.IO) {
        runCatching { tokens.encryptOldTokens() }
            .onFailure { AppLogger.error(context, "Drive", "Encrypting the stored sign-in failed: ${it.javaClass.simpleName}") }
        Unit
    }

    fun beginConnect(contextForLaunch: Context) {
        contextForLaunch.startActivity(Intent(Intent.ACTION_VIEW, startSignIn()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The Google page to sign in on. */
    internal fun startSignIn(): Uri {
        if (!isConfigured()) throw UserFacingException("Google Drive isn't available in this build.")
        val started = pendingSignIn.start()
        return Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", SCOPE_APPDATA)
            .appendQueryParameter("code_challenge", sha256Challenge(started.verifier))
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .appendQueryParameter("state", started.state)
            .build()
    }

    /**
     * Finishes a sign-in with the link Google returns to. Links that don't belong to the sign-in started here
     * change nothing.
     *
     * @return whether the link was the answer to that sign-in
     */
    suspend fun handleOAuthRedirect(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        if (!uri.isHierarchical || uri.scheme != REDIRECT_SCHEME || uri.path != REDIRECT_PATH) return@withContext false
        val verifier = runCatching { pendingSignIn.finish(uri.getQueryParameter("state")) }.getOrNull() ?: return@withContext false
        val code = uri.getQueryParameter("code")
        if (code.isNullOrBlank()) {
            _lastSyncStatus.value = "Google Drive wasn't connected. The sign-in was cancelled."
            return@withContext true
        }
        runCatching {
            val (status, answer) = sendForm(
                TOKEN_ENDPOINT,
                formOf(
                    "client_id" to clientId,
                    "code" to code,
                    "code_verifier" to verifier,
                    "grant_type" to "authorization_code",
                    "redirect_uri" to REDIRECT_URI,
                ),
            )
            // An existing connection stays as it is.
            if (status !in 200..299) throw UserFacingException("Google didn't accept the sign-in (error $status). Try again.")
            storeTokens(json.decodeFromString<TokenResponse>(answer))
        }.onSuccess {
            _lastSyncStatus.value = "Google Drive is connected."
        }.onFailure { err ->
            AppLogger.error(context, "Drive", "Sign-in failed: ${err.javaClass.simpleName}")
            _lastSyncStatus.value = "Google Drive wasn't connected. " +
                if (err is GeneralSecurityException) "This phone couldn't store the sign-in safely." else err.userMessage()
        }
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
            throw UserFacingException(RECONNECT)
        }
        if (code !in 200..299) {
            throw UserFacingException("Google Drive didn't accept the backup (error $code).")
        }
        val nowIso = java.time.Instant.now().toString()
        prefs.edit().putString(KEY_LAST_SYNCED_AT, nowIso).apply()
        _lastSyncedAt.value = nowIso
        runCatching { pruneOldAndroidSnapshots(token) }
        _lastSyncStatus.value = "Backup saved to Google Drive."
    }

    suspend fun listSnapshots(limit: Int = 15): List<DriveSnapshotMeta> = withContext(Dispatchers.IO) {
        val token = getValidAccessToken()
        val orderBy = URLEncoder.encode("modifiedTime desc", "UTF-8")
        val fields = URLEncoder.encode("files(id,name,modifiedTime,size)", "UTF-8")
        val url = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=$fields&orderBy=$orderBy&pageSize=$limit"
        val conn = openHttp(url = url, method = "GET", token = token)
        val code = conn.responseCode
        if (code == 401) {
            clearAuthOnRevoked()
            throw UserFacingException(RECONNECT)
        }
        if (code !in 200..299) {
            throw UserFacingException("Google Drive didn't answer as expected (error $code).")
        }
        val body = readText(conn.inputStream)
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

    suspend fun downloadSnapshotById(fileId: String): String = withContext(Dispatchers.IO) {
        val safeId = validateDriveFileId(fileId.trim())
        val token = getValidAccessToken()
        val conn = openHttp(
            url = "https://www.googleapis.com/drive/v3/files/$safeId?alt=media",
            method = "GET",
            token = token,
        )
        val code = conn.responseCode
        if (code == 401) {
            clearAuthOnRevoked()
            throw UserFacingException(RECONNECT)
        }
        if (code !in 200..299) {
            throw UserFacingException("Google Drive didn't send the backup (error $code).")
        }
        val contentLen = conn.contentLengthLong
        if (contentLen > MAX_COMPRESSED_SNAPSHOT_BYTES) {
            throw UserFacingException("This backup is too large to open.")
        }
        val jsonText = conn.inputStream.use { stream ->
            safeGzipDecompress(stream).toString(Charsets.UTF_8)
        }
        val nowIso = Instant.now().toString()
        prefs.edit().putString(KEY_LAST_SYNCED_AT, nowIso).apply()
        _lastSyncedAt.value = nowIso
        _lastSyncStatus.value = null
        jsonText
    }

    fun savePreRestoreSafetyBackup(rawJson: String) {
        val dir = File(context.filesDir, SAFETY_BACKUP_DIR).apply { mkdirs() }
        val stamp = SAFETY_STAMP_FMT.format(Instant.now())
        val filename = "$SAFETY_BACKUP_PREFIX$stamp$SNAPSHOT_EXT"
        val target = File(dir, filename)
        val tmp = File(dir, ".$filename.tmp")
        val gz = gzipCompress(rawJson.toByteArray(Charsets.UTF_8))
        tmp.writeBytes(gz)
        if (!tmp.renameTo(target)) {
            target.writeBytes(gz)
            tmp.delete()
        }
        rotateSafetyBackupFiles(dir, SAFETY_ROTATION_KEEP)
        prefs.edit().putString(KEY_SAFETY_BACKUP_AT, Instant.now().toString()).apply()
    }

    private fun latestSafetyBackupFile(): File? {
        val dir = File(context.filesDir, SAFETY_BACKUP_DIR)
        val newestRotated = listSafetyBackupFiles(dir).firstOrNull()
        if (newestRotated != null) return newestRotated
        val legacy = File(context.filesDir, LEGACY_SAFETY_BACKUP_FILE)
        return legacy.takeIf { it.exists() }
    }

    fun hasPreRestoreSafetyBackup(): Boolean = latestSafetyBackupFile() != null

    fun preRestoreSafetyTimestamp(): String? {
        val newest = latestSafetyBackupFile()
        if (newest != null && newest.name.startsWith(SAFETY_BACKUP_PREFIX)) {
            val stamp = newest.name.removePrefix(SAFETY_BACKUP_PREFIX).removeSuffix(SNAPSHOT_EXT)
            if (stamp.length == 15) {
                return "${stamp.substring(0, 4)}-${stamp.substring(4, 6)}-${stamp.substring(6, 8)} ${stamp.substring(9, 11)}:${stamp.substring(11, 13)}:${stamp.substring(13, 15)}"
            }
        }
        return prefs.getString(KEY_SAFETY_BACKUP_AT, null)
    }

    fun loadPreRestoreSafetyBackup(): String {
        val file = latestSafetyBackupFile() ?: throw UserFacingException("There is nothing to undo.")
        return file.inputStream().use { safeGzipDecompress(it) }.toString(Charsets.UTF_8)
    }

    suspend fun revokeAndDisconnect() = withContext(Dispatchers.IO) {
        val refresh = runCatching { tokens.refreshToken() }.getOrNull()
        if (!refresh.isNullOrBlank()) {
            runCatching {
                val body = "token=${URLEncoder.encode(refresh, "UTF-8")}"
                val conn = openHttp(url = "https://oauth2.googleapis.com/revoke", method = "POST").apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            }
        }
        disconnect()
    }

    fun disconnect() {
        prefs.edit().clear().apply()
        _isConnected.value = false
        _lastSyncedAt.value = null
        _lastSyncStatus.value = "Google Drive is disconnected. Backups already there stay there."
    }

    private fun pruneOldAndroidSnapshots(token: String) {
        val orderBy = URLEncoder.encode("modifiedTime desc", "UTF-8")
        val url = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=files(id,name,modifiedTime,size)&orderBy=$orderBy&pageSize=30"
        val conn = openHttp(url = url, method = "GET", token = token)
        if (conn.responseCode !in 200..299) return
        val body = readText(conn.inputStream)
        val files = json.parseToJsonElement(body).jsonObject["files"]?.jsonArray ?: return
        val parsed = files.mapNotNull { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            DriveSnapshotMeta(id, name, obj["modifiedTime"]?.jsonPrimitive?.content, obj["size"]?.jsonPrimitive?.content?.toLongOrNull())
        }
        selectAndroidSnapshotIdsToPrune(parsed, MAX_ANDROID_DRIVE_SNAPSHOTS).forEach { id ->
            runCatching {
                val safeId = validateDriveFileId(id)
                val delConn = openHttp(
                    url = "https://www.googleapis.com/drive/v3/files/$safeId",
                    method = "DELETE",
                    token = token,
                )
                delConn.responseCode
            }
        }
    }

    private suspend fun getValidAccessToken(): String = refreshMutex.withLock {
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        val (access, refresh) = try {
            tokens.accessToken() to tokens.refreshToken()
        } catch (e: GeneralSecurityException) {
            // Android can lose the key, for example after a system update. The connection is kept for another try.
            throw UserFacingException("The saved Google sign-in can't be read. Disconnect Google Drive and connect it again.", e)
        }
        if (!access.isNullOrBlank() && System.currentTimeMillis() < expiresAt) {
            return@withLock access
        }
        if (refresh == null) throw UserFacingException("Google Drive isn't connected.")
        val (status, answer) = sendForm(
            TOKEN_ENDPOINT,
            formOf("client_id" to clientId, "refresh_token" to refresh, "grant_type" to "refresh_token"),
        )
        if (status == 401 || (status == 400 && answer.contains("invalid_grant", ignoreCase = true))) {
            clearAuthOnRevoked()
            throw UserFacingException(RECONNECT)
        }
        if (status !in 200..299) throw UserFacingException("Google didn't answer as expected (error $status). Try again later.")
        val parsed = json.decodeFromString<TokenResponse>(answer)
        storeTokens(parsed)
        parsed.accessToken
    }

    private fun clearAuthOnRevoked() {
        prefs.edit().clear().apply()
        _isConnected.value = false
        _lastSyncedAt.value = null
        _lastSyncStatus.value = RECONNECT
    }

    private fun storeTokens(resp: TokenResponse) {
        val expiresAt = System.currentTimeMillis() + ((resp.expiresIn - 60L).coerceAtLeast(60L) * 1000L)
        tokens.save(resp.accessToken, resp.refreshToken)
        prefs.edit().putLong(KEY_EXPIRES_AT, expiresAt).apply()
        _isConnected.value = true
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

        internal const val MAX_COMPRESSED_SNAPSHOT_BYTES = 25 * 1024 * 1024
        internal const val MAX_DECOMPRESSED_SNAPSHOT_BYTES = 50 * 1024 * 1024
        internal const val MAX_ANDROID_DRIVE_SNAPSHOTS = 7
        internal const val SAFETY_ROTATION_KEEP = 5
        private const val SAFETY_BACKUP_DIR = "safety_backups"
        private const val SAFETY_BACKUP_PREFIX = "pre-restore-safety-"
        private const val LEGACY_SAFETY_BACKUP_FILE = "pre_restore_safety.json.gz"
        private val SAFETY_STAMP_FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)
        private val FILE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,256}$")

        internal fun validateDriveFileId(fileId: String): String {
            require(FILE_ID_REGEX.matches(fileId)) { "Invalid Google Drive file_id." }
            return fileId
        }

        internal fun safeGzipDecompress(
            input: InputStream,
            maxCompressedBytes: Int = MAX_COMPRESSED_SNAPSHOT_BYTES,
            maxDecompressedBytes: Int = MAX_DECOMPRESSED_SNAPSHOT_BYTES,
        ): ByteArray {
            val buf = ByteArray(8192)
            val compressedOut = ByteArrayOutputStream()
            var compressedTotal = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                compressedTotal += read
                if (compressedTotal > maxCompressedBytes) {
                    throw IllegalArgumentException("This backup is too large to open.")
                }
                compressedOut.write(buf, 0, read)
            }
            val decompressedOut = ByteArrayOutputStream()
            var decompressedTotal = 0
            GZIPInputStream(ByteArrayInputStream(compressedOut.toByteArray())).use { gz ->
                while (true) {
                    val read = gz.read(buf)
                    if (read <= 0) break
                    decompressedTotal += read
                    if (decompressedTotal > maxDecompressedBytes) {
                        throw IllegalArgumentException("This backup is too large to open.")
                    }
                    decompressedOut.write(buf, 0, read)
                }
            }
            return decompressedOut.toByteArray()
        }

        internal fun listSafetyBackupFiles(dir: File): List<File> {
            if (!dir.isDirectory) return emptyList()
            return dir.listFiles()
                ?.filter { it.isFile && it.name.startsWith(SAFETY_BACKUP_PREFIX) && it.name.endsWith(SNAPSHOT_EXT) }
                ?.sortedByDescending { it.name }
                ?: emptyList()
        }

        internal fun rotateSafetyBackupFiles(dir: File, keep: Int = SAFETY_ROTATION_KEEP) {
            listSafetyBackupFiles(dir).drop(keep).forEach { it.delete() }
        }

        internal fun selectAndroidSnapshotIdsToPrune(
            snapshots: List<DriveSnapshotMeta>,
            keep: Int = MAX_ANDROID_DRIVE_SNAPSHOTS,
        ): List<String> {
            return snapshots
                .filter { it.name.endsWith("-android$SNAPSHOT_EXT") }
                .drop(keep)
                .map { it.id }
        }

        /** Answers from Google are small. Anything larger is not what was asked for. */
        internal fun readText(input: InputStream, maxBytes: Int = 1024 * 1024): String = input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val read = stream.read(buf)
                if (read <= 0) break
                if (out.size() + read > maxBytes) throw UserFacingException("The answer was too large to read.")
                out.write(buf, 0, read)
            }
            out.toString("UTF-8")
        }

        private fun formOf(vararg fields: Pair<String, String>): String =
            fields.joinToString("&") { (k, v) -> "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}" }

        private fun openHttp(url: String, method: String, token: String? = null): HttpURLConnection =
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                if (!token.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }

        private fun sendFormOverHttp(endpoint: String, body: String): Pair<Int, String> {
            val conn = openHttp(url = endpoint, method = "POST").apply {
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            return status to stream?.let { readText(it) }.orEmpty()
        }

        internal const val PREFS_NAME = "studynexus_gdrive_prefs"
        private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val RECONNECT = "The Google sign-in has expired. Connect Google Drive again."
        private const val REDIRECT_SCHEME = "com.studynexus.mobile"
        private const val REDIRECT_PATH = "/oauth2redirect"
        private const val REDIRECT_URI = "$REDIRECT_SCHEME:$REDIRECT_PATH"
        private const val SCOPE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
        private const val BACKUP_PREFIX = "sn-backup-"
        private const val LEGACY_SNAPSHOT_PREFIX = "studynexus-snapshot-"
        private const val SNAPSHOT_EXT = ".json.gz"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_LAST_SYNCED_AT = "last_synced_at"
        private const val KEY_SAFETY_BACKUP_AT = "safety_backup_at"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
    }
}
