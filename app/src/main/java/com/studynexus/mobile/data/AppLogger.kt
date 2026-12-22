package com.studynexus.mobile.data

import android.content.Context
import java.io.File
import java.time.Instant

object AppLogger {
    private const val FILE_NAME = "app.log"
    private const val MAX_LINES = 500
    private val lock = Any()

    private val urlRegex = Regex("(https?|webcal)://\\S+", RegexOption.IGNORE_CASE)
    private val secretParamRegex = Regex("((?:token|code|secret|key|auth|password)=)[^&\\s]+", RegexOption.IGNORE_CASE)
    private val unixPathRegex = Regex("(/(?:data/user|storage|Users|home)/\\S+)")
    private val winPathRegex = Regex("([A-Za-z]:\\\\\\S+)")

    internal fun sanitizeLogMessage(message: String): String {
        return message
            .replace(urlRegex, "<redacted-url>")
            .replace(secretParamRegex, "$1<redacted>")
            .replace(unixPathRegex, "<redacted-path>")
            .replace(winPathRegex, "<redacted-path>")
    }

    fun log(context: Context, level: String, tag: String, message: String) {
        synchronized(lock) {
            runCatching {
                val f = File(context.applicationContext.filesDir, FILE_NAME)
                val existing = if (f.exists()) f.readLines() else emptyList()
                val safeMsg = sanitizeLogMessage(message)
                val line = "${Instant.now()} [$level/$tag] $safeMsg"
                val next = (existing + line).takeLast(MAX_LINES)
                f.writeText(next.joinToString("\n") + "\n")
            }
        }
    }

    fun info(context: Context, tag: String, message: String) = log(context, "INFO", tag, message)
    fun error(context: Context, tag: String, message: String) = log(context, "ERROR", tag, message)

    fun readLogs(context: Context): String {
        synchronized(lock) {
            val f = File(context.applicationContext.filesDir, FILE_NAME)
            return if (f.exists()) f.readText() else "No diagnostic logs recorded yet."
        }
    }

    fun clearLogs(context: Context) {
        synchronized(lock) {
            runCatching { File(context.applicationContext.filesDir, FILE_NAME).delete() }
        }
    }
}
