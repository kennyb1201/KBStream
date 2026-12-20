package com.kennyb1201.kbstream.data.db

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch G (fifth sweep remainders): no unbounded whole-table `.getAll()` caller. */
class BatchGRemaindersContractTest {

    @Test
    fun `no main source calls getAll unbounded and every whole-table reader pages`() {
        val root = findMainRoot()
        val hits = ArrayList<String>()
        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                file.readLines().forEachIndexed { idx, line ->
                    if (line.contains(".getAll()")) {
                        hits += "${file.name}:${idx + 1}: ${line.trim()}"
                    }
                }
            }
        assertEquals("unbounded getAll() callers remain:\n${hits.joinToString("\n")}", 0, hits.size)
        val dao = read("data/history/WatchHistoryDao.kt")
        assertTrue(dao.contains("suspend fun getAllPaged(limit: Int, offset: Int)"))
        assertTrue(dao.contains("suspend fun getAllRowsPaged(limit: Int, offset: Int)"))
        assertTrue(read("data/cache/WatchedStatusDao.kt").contains("suspend fun getAllPaged("))
        assertTrue(read("data/cache/SyncOutboxDao.kt").contains("suspend fun getAllPaged("))
        assertTrue(read("data/images/ImageOverrideDao.kt").contains("suspend fun getAllPaged("))
        val backup = read("data/backup/BackupManager.kt")
        assertTrue(backup.contains("dao.getAllRowsPaged(DB_PAGE_SIZE, offset)"))
        assertTrue(backup.contains("dao.getAllPaged(DB_PAGE_SIZE, offset)"))
        val launcher = read("MainActivity.kt")
        assertFalse(launcher.contains("dao.getAll()"))
        assertTrue(launcher.contains("dao.getResumeRowsForLauncher()"))
        assertTrue(DB_PAGE_SIZE > 0 && DB_PAGE_SIZE <= 500)
    }

    private fun read(relative: String): String = File(findMainRoot(), relative).readText()

    private fun findMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main root not found")
    }
}
