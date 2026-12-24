package com.finance.splitup.ui

import com.finance.splitup.ui.screens.joinNameList
import com.finance.splitup.ui.screens.memberCountText
import com.finance.splitup.ui.screens.splitSegmentTextScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Checks for the review findings that are pure copy or counting logic:
 * #21 member count, #41 alert sentence, #42 clear-all confirm, #68 split names.
 *
 * The alert and clear-all sentences are now Android string/plural resources
 * (so they follow the device language, finding M10), so this test reads the
 * English resource files directly instead of calling a composable.
 */
class UiCopyTest {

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

    private fun enStrings(): Map<String, String> {
        val dir = File(resDir, "values")
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith("strings") && f.name.endsWith(".xml") }.orEmpty()
        assertTrue("missing strings files in values", files.isNotEmpty())
        val merged = linkedMapOf<String, String>()
        for (file in files) {
            val text = file.readText()
            Regex("""<string\s+name="([^"]+)"[^>]*>([\s\S]*?)</string>""")
                .findAll(text)
                .forEach { m -> if (m.groupValues[1] !in merged) merged[m.groupValues[1]] = m.groupValues[2] }
        }
        return merged
    }

    private fun enPlural(name: String): Map<String, String> {
        val dir = File(resDir, "values")
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith("strings") && f.name.endsWith(".xml") }.orEmpty()
        for (file in files) {
            val text = file.readText()
            val block = Regex("""<plurals\s+name="$name"\s*>([\s\S]*?)</plurals>""")
                .find(text)?.groupValues?.get(1) ?: continue
            return Regex("""<item\s+quantity="([^"]+)"\s*>([\s\S]*?)</item>""")
                .findAll(block)
                .associate { it.groupValues[1] to it.groupValues[2] }
        }
        error("plural $name not found in values/strings*.xml")
    }

    @Test
    fun memberCountLabelKeepsInvitedSeparate() {
        val strings = enStrings()
        val memberPlural = enPlural("group_member_count")
        assertEquals("%1\$d member", memberPlural["one"])
        assertEquals("%1\$d members", memberPlural["other"])
        assertEquals("%1\$d invited", strings["group_invited_count"])

        val joined = memberPlural["one"]!!.replace("%1\$d", "1")
        val invited = strings["group_invited_count"]!!.replace("%1\$d", "1")
        assertEquals("1 member • 1 invited", memberCountText(joined, invited))
        assertEquals("2 members", memberCountText(memberPlural["other"]!!.replace("%1\$d", "2"), null))
        // Zero joined still reads as plural, matching English plural rules.
        assertEquals("0 members", memberCountText(memberPlural["other"]!!.replace("%1\$d", "0"), null))
    }

    @Test
    fun alertSentenceUsesCorrectSingularAndPlural() {
        val plural = enPlural("notifications_alerts_attention")
        assertEquals("%1\$d item needs your attention", plural["one"])
        assertEquals("%1\$d items need your attention", plural["other"])
        assertEquals("1 item needs your attention", plural["one"]!!.replace("%1\$d", "1"))
        assertEquals("2 items need your attention", plural["other"]!!.replace("%1\$d", "2"))
        assertEquals("0 items need your attention", plural["other"]!!.replace("%1\$d", "0"))
    }

    @Test
    fun clearAllWarnsAboutDeclinedApprovals() {
        val strings = enStrings()
        val title = enPlural("notifications_clear_title")
        assertEquals("Clear this alert?", title["one"])
        assertEquals("Clear all %1\$d alerts?", title["other"])
        assertEquals("Clear all 3 alerts?", title["other"]!!.replace("%1\$d", "3"))

        val body = enPlural("notifications_clear_body_pending")
        assertEquals(
            "1 pending approval request will be declined. This cannot be undone.",
            body["one"]
        )
        assertEquals(
            "2 pending approval requests will be declined. This cannot be undone.",
            body["other"]!!.replace("%1\$d", "2")
        )
        assertEquals(
            "This removes every alert from the list. Pending approval requests are not touched.",
            strings["notifications_clear_body_no_pending"]
        )
    }

    @Test
    fun splitSegmentTextScaleIsCappedSoBothLabelsFit() {
        // At 2.0x the two segments did not fit on one line, so the scale is
        // capped. A normal setting is left alone.
        assertEquals(1.2f, splitSegmentTextScale(2.0f), 0.001f)
        assertEquals(1.2f, splitSegmentTextScale(1.3f), 0.001f)
        assertEquals(1.0f, splitSegmentTextScale(1.0f), 0.001f)
        assertEquals(1.2f, splitSegmentTextScale(1.2f), 0.001f)
    }

    @Test
    fun splitNamesReadNaturally() {
        assertEquals("", joinNameList(emptyList()))
        assertEquals("You", joinNameList(listOf("You")))
        assertEquals("You and Akshaya", joinNameList(listOf("You", "Akshaya")))
        assertEquals("You, Akshaya and Ravi", joinNameList(listOf("You", "Akshaya", "Ravi")))
        // The joiner word comes from resources so German reads "und".
        assertEquals("You und Akshaya", joinNameList(listOf("You", "Akshaya"), andWord = "und"))
    }
}
