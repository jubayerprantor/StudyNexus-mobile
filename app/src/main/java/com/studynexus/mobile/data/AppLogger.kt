package com.studynexus.mobile.data

import android.content.Context
import java.io.File
import java.time.Instant

object AppLogger {
    private const val FILE_NAME = "app.log"
    private const val MAX_LINES = 500
    private val lock = Any()

    fun log(context: Context, level: String, tag: String, message: String) {
        synchronized(lock) {
            runCatching {
                val f = File(context.applicationContext.filesDir, FILE_NAME)
                val existing = if (f.exists()) f.readLines() else emptyList()
                val line = "${Instant.now()} [$level/$tag] $message"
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
