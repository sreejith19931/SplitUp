package com.finance.splitup.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guard: "splitup_sync_prefs" has one owner. A plain SharedPreferences call
 * on that file name would write values the encrypted reader cannot read, and
 * the other way round.
 *
 * The check reads the main source tree, so it fails on the next plain call
 * even when no test covers that screen.
 */
class SyncPrefsFileOwnerTest {

    private val syncFileName = "\"splitup_sync_prefs\""

    private fun sourceRoot(): File {
        val candidates = listOf(File("src/main/java"), File("app/src/main/java"))
        return candidates.firstOrNull { it.isDirectory }
            ?: error("main source root not found from ${File(".").absolutePath}")
    }

    private fun mainSources(): List<File> =
        sourceRoot().walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun noPlainPreferencesCallUsesTheSyncFile() {
        val offenders = mainSources().flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                val plainCall = line.contains("getSharedPreferences(") &&
                    (line.contains(syncFileName) || line.contains("SyncPrefs.FILE"))
                if (plainCall) "${file.name}:${index + 1}: ${line.trim()}" else null
            }
        }
        assertTrue("plain access to the sync prefs file: $offenders", offenders.isEmpty())
    }

    @Test
    fun onlyTheOwnerAndTheWorkerGuardNameTheFile() {
        // SyncPrefs owns the file. CloudSyncWorker keeps the name only to assert
        // that its own file is different.
        val allowed = setOf("SyncPrefs.kt", "CloudSyncWorker.kt")
        val offenders = mainSources()
            .filter { it.name !in allowed && it.readText().contains(syncFileName) }
            .map { it.name }
        assertTrue("these files name the sync prefs file directly: $offenders", offenders.isEmpty())
    }

    @Test
    fun theOwnerUsesTheEncryptedAccessor() {
        val owner = mainSources().firstOrNull { it.name == "SyncPrefs.kt" }
            ?: error("SyncPrefs.kt not found")
        val text = owner.readText()
        assertTrue(
            "SyncPrefs must open the file through EncryptedPrefs",
            text.contains("EncryptedPrefs.getPreferences(context, FILE)")
        )
    }
}
