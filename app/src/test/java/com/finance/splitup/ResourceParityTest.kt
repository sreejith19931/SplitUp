package com.finance.splitup

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every user-visible string must exist in English and in German, and every
 * string the code asks for must exist in both files. A missing German key now
 * fails the build instead of shipping an English word on a German phone.
 *
 * All `strings*.xml` files in values/ and values-de/ are read, so feature
 * fixes can add their strings in a separate file without editing one giant
 * table.
 */
class ResourceParityTest {

    private val resDir: File by lazy {
        var dir = File("").absoluteFile
        while (dir.parentFile != null) {
            val candidate = File(dir, "src/main/res")
            if (candidate.isDirectory) return@lazy candidate
            val nested = File(dir, "app/src/main/res")
            if (nested.isDirectory) return@lazy nested
            dir = dir.parentFile
        }
        error("cannot find src/main/res from ${File("").absolutePath}")
    }

    private fun dict(locale: String): List<File> {
        val dir = File(resDir, locale)
        val files = dir.listFiles { file ->
            file.isFile && file.name.startsWith("strings") && file.name.endsWith(".xml")
        }?.sortedBy { it.name }.orEmpty()
        assertTrue("missing strings files in $locale", files.isNotEmpty())
        return files
    }

    /** name -> can be translated. The login client id cannot. */
    private fun keysOf(file: File): Map<String, Boolean> {
        assertTrue("missing file: ${file.absolutePath}", file.isFile)
        val text = file.readText()
        return Regex("""<string\s+name="([^"]+)"([^>]*)>""")
            .findAll(text)
            .associate { match ->
                val name = match.groupValues[1]
                val attrs = match.groupValues[2]
                name to !attrs.contains("translatable=\"false\"")
            }
    }

    private fun allKeys(locale: String): Map<String, Boolean> {
        val merged = linkedMapOf<String, Boolean>()
        for (file in dict(locale)) {
            for ((key, translatable) in keysOf(file)) {
                // noKeyIsDefinedTwiceInOneLanguage catches duplicates.
                if (key !in merged) merged[key] = translatable
            }
        }
        return merged
    }

    private fun translatableKeys(locale: String): Set<String> =
        allKeys(locale).filterValues { it }.keys

    @Test
    fun englishAndGermanHoldTheSameKeys() {
        val english = translatableKeys("values")
        val german = translatableKeys("values-de")

        val missingInGerman = (english - german).sorted()
        val missingInEnglish = (german - english).sorted()

        assertTrue("missing in values-de: $missingInGerman", missingInGerman.isEmpty())
        assertTrue("missing in values: $missingInEnglish", missingInEnglish.isEmpty())
    }

    @Test
    fun everyStringTheCodeAsksForExistsInBothLanguages() {
        val sources = File(resDir.parentFile, "java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
        assertTrue("no sources found", sources.isNotEmpty())

        val english = allKeys("values")
        val german = allKeys("values-de")

        // A key marked translatable="false" (the login client id) is written by
        // the build and belongs in the English file only.
        val used = sources.flatMap { file ->
            Regex("""R\.string\.([A-Za-z0-9_]+)""")
                .findAll(file.readText())
                .map { it.groupValues[1] }
        }.filter { english[it] != false }.toSet()

        val notInEnglish = used.filter { it !in english }.sorted()
        val notInGerman = used.filter { german[it] != true }.sorted()

        assertTrue("used in code, missing in values: $notInEnglish", notInEnglish.isEmpty())
        assertTrue("used in code, missing in values-de: $notInGerman", notInGerman.isEmpty())
    }

    @Test
    fun noKeyIsDefinedTwiceInOneLanguage() {
        for (locale in listOf("values", "values-de")) {
            val names = dict(locale).flatMap { file ->
                Regex("""<string\s+name="([^"]+)"""")
                    .findAll(file.readText())
                    .map { it.groupValues[1] }
                    .toList()
            }
            val duplicates = names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            assertTrue("duplicate keys in $locale: $duplicates", duplicates.isEmpty())
        }
    }
}
