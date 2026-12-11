package com.kennyb1201.kbstream.data.history

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A database version bump is a promise about other people's rows.
 *
 * The rules pinned here are the ones the release-blocker spec asks for: the
 * current version has an exported schema (Room's own validation source), every
 * step from the first migratable version to it has a migration, and the
 * destructive fallback stays scoped to the legacy versions it was written for.
 * A bump that adds a version without a schema and a migration fails here before
 * it can reach a device that cannot upgrade.
 */
class WatchHistorySchemaContractTest {

    private val database by lazy { read("app/src/main/java/com/kennyb1201/kbstream/data/history/WatchHistoryDatabase.kt") }
    private val migrationTest by lazy {
        read("app/src/test/java/com/kennyb1201/kbstream/data/history/WatchHistoryMigrationTest.kt")
    }

    @Test
    fun `the current version has an exported schema`() {
        val version = currentVersion()
        assertTrue(
            "app/schemas has no ${version}.json, so no test can validate a migration " +
                "to it and Room's own schema check has nothing to compare against",
            schemaFile(version).isFile
        )
        assertTrue(
            "the newest exported schema should be the current version",
            newestSchemaVersion() <= version
        )
    }

    @Test
    fun `every step from the first migratable version exists`() {
        val version = currentVersion()
        val steps = migrationsIn(database)
        assertEquals(
            "a chain from 6 to $version needs ${version - FIRST_MIGRATABLE} migrations",
            version - FIRST_MIGRATABLE,
            steps.size
        )
        steps.forEachIndexed { index, (from, to) ->
            assertEquals(
                "step ${index + 1} must start where the previous one ended",
                FIRST_MIGRATABLE + index,
                from
            )
            assertEquals("step ${index + 1} must move one version", from + 1, to)
        }
    }

    @Test
    fun `the destructive fallback stays scoped to the legacy versions`() {
        assertTrue(
            "versions 1-5 are the legacy wipe: an install still on one is wiped once",
            database.contains("legacyWipeVersions") &&
                database.contains("fallbackToDestructiveMigrationFrom(true, *legacyWipeVersions)")
        )
        val legacy = Regex("""legacyWipeVersions[\s\S]*?intArrayOf\(([^)]*)\)""")
            .find(database)?.groupValues?.get(1)
            ?: error("legacyWipeVersions not found")
        val versions = legacy.split(",").mapNotNull { it.trim().toIntOrNull() }
        assertEquals(
            "the wipe list is exactly the versions that predate a real migration",
            (1..(FIRST_MIGRATABLE - 1)).toList(),
            versions
        )
    }

    @Test
    fun `the migration test exercises every step`() {
        assertTrue(
            "the step-by-step test must run each migration, not only the endpoint",
            migrationTest.contains("WatchHistoryDatabase.migrations.forEachIndexed")
        )
        assertTrue(
            "and it must start from the oldest migratable version",
            migrationTest.contains("V6_DDL") && migrationTest.contains("seedV6Database")
        )
    }

    private fun currentVersion(): Int =
        Regex("""WATCH_HISTORY_DB_VERSION\s*=\s*(\d+)""")
            .find(database)?.groupValues?.get(1)?.toIntOrNull()
            ?: error("WATCH_HISTORY_DB_VERSION not found")

    /** `MIGRATION_6_7` style declarations, in the order the list names them. */
    private fun migrationsIn(source: String): List<Pair<Int, Int>> {
        // From the listOf( that follows the property, to its own closing line:
        // the getter's parentheses come first and are not the list's.
        val list = source
            .substringAfter("internal val migrations: List<Migration>")
            .substringAfter("listOf(")
            .substringBefore(")")
        return Regex("""MIGRATION_(\d+)_(\d+)""").findAll(list).map {
            it.groupValues[1].toInt() to it.groupValues[2].toInt()
        }.toList()
    }

    private fun schemaFile(version: Int): File =
        File(
            repoRoot(),
            "app/schemas/com.kennyb1201.kbstream.data.history.WatchHistoryDatabase/$version.json"
        )

    private fun newestSchemaVersion(): Int =
        schemaFile(1).parentFile
            ?.listFiles()
            ?.mapNotNull { it.name.removeSuffix(".json").toIntOrNull() }
            ?.maxOrNull()
            ?: 0

    private fun read(relative: String): String {
        val file = File(repoRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/schemas").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError(
            "repo root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private companion object {
        /** The oldest version the builder still migrates instead of wiping. */
        const val FIRST_MIGRATABLE = 6
    }
}
