package com.studynexus.mobile.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.studynexus.core.db.SchemaMigrations
import com.studynexus.core.streak.StreakEngine
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class StudyNexusDatabase(context: Context) : SQLiteOpenHelper(
    context,
    DB_NAME,
    null,
    SchemaMigrations.LATEST_SCHEMA_VERSION,
) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        runMigrationsFrom(db, fromVersion = 0)
        ensureDefaultSettings(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        runMigrationsFrom(db, fromVersion = oldVersion)
        ensureDefaultSettings(db)
    }

    private fun runMigrationsFrom(db: SQLiteDatabase, fromVersion: Int) {
        for (migration in SchemaMigrations.MIGRATIONS) {
            if (migration.version <= fromVersion) continue
            for (stmt in splitSqlStatements(migration.sql)) {
                db.execSQL(stmt)
            }
        }
    }

    private fun ensureDefaultSettings(db: SQLiteDatabase) {
        db.rawQuery("SELECT COUNT(*) FROM settings", null).use { cursor ->
            val count = if (cursor.moveToFirst()) cursor.getInt(0) else 0
            if (count == 0) {
                val now = Instant.now().toString()
                val tz = StreakEngine.validateTimezone(ZoneId.systemDefault().id)
                db.execSQL(
                    "INSERT INTO settings (id, timezone, created_at, updated_at) VALUES (?, ?, ?, ?)",
                    arrayOf(UUID.randomUUID().toString(), tz, now, now),
                )
            }
        }
    }

    private fun splitSqlStatements(sql: String): List<String> {
        return sql.lines()
            .filterNot { it.trimStart().startsWith("--") }
            .joinToString("\n")
            .split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    companion object {
        const val DB_NAME = "studynexus.db"
    }
}
