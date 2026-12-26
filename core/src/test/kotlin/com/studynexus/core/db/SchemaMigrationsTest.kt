package com.studynexus.core.db

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

class SchemaMigrationsTest {
    private fun normalizeSql(sql: String): String =
        sql.replace("\r\n", "\n").trim()

    @Test
    fun `defines strictly sequential versions 1 through 9`() {
        assertEquals((1..9).toList(), SchemaMigrations.MIGRATIONS.map { it.version })
        assertEquals(9, SchemaMigrations.LATEST_SCHEMA_VERSION)
        for (migration in SchemaMigrations.MIGRATIONS) {
            assertTrue(migration.sql.isNotBlank(), "Migration ${migration.name} SQL should not be blank")
        }
    }

    @Test
    fun `matches desktop reference SQL verbatim when StudyNexus-main is present`() {
        val migrationsDir = listOf(
            File("StudyNexus-main/src-tauri/migrations"),
            File("../StudyNexus-main/src-tauri/migrations"),
            File("../../StudyNexus/src-tauri/migrations"),
        ).firstOrNull { it.isDirectory }

        assumeTrue(migrationsDir != null, "StudyNexus-main not present (e.g. CI checkout)")

        for (migration in SchemaMigrations.MIGRATIONS) {
            val refFile = File(migrationsDir, "${migration.name}.sql")
            assertTrue(refFile.exists(), "Missing reference file ${refFile.path}")
            assertEquals(normalizeSql(refFile.readText()), normalizeSql(migration.sql))
        }
    }

    @Test
    fun `enforces exact 8 curated roadmap swatches`() {
        assertEquals(8, SchemaMigrations.CURATED_ROADMAP_COLORS.size)
        assertEquals("#3D6FB3", SchemaMigrations.DEFAULT_ROADMAP_COLOR)
        assertEquals("#3D6FB3", SchemaMigrations.normalizeCuratedColor(" #3d6fb3 "))
        assertThrows(IllegalArgumentException::class.java) {
            SchemaMigrations.normalizeCuratedColor("#000000")
        }
    }
}
