package com.finance.splitup.ui

import com.finance.splitup.ui.screens.alertsNeedingAttention
import com.finance.splitup.ui.screens.clearAllConfirmBody
import com.finance.splitup.ui.screens.clearAllConfirmTitle
import com.finance.splitup.ui.screens.joinNameList
import com.finance.splitup.ui.screens.memberCountLabel
import com.finance.splitup.ui.screens.splitSegmentTextScale
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Checks for the review findings that are pure copy or counting logic:
 * #21 member count, #41 alert sentence, #42 clear-all confirm, #68 split names.
 */
class UiCopyTest {

    @Test
    fun memberCountLabelsShowInvitedSeparately() {
        assertEquals("1 member • 1 invited", memberCountLabel(joined = 1, invited = 1))
        assertEquals("2 members", memberCountLabel(joined = 2, invited = 0))
        assertEquals("1 member", memberCountLabel(joined = 1, invited = 0))
        assertEquals("0 members • 3 invited", memberCountLabel(joined = 0, invited = 3))
    }

    @Test
    fun alertSentenceUsesCorrectSingularAndPlural() {
        assertEquals("1 item needs your attention", alertsNeedingAttention(1))
        assertEquals("2 items need your attention", alertsNeedingAttention(2))
        assertEquals("0 items need your attention", alertsNeedingAttention(0))
    }

    @Test
    fun clearAllWarnsAboutDeclinedApprovals() {
        assertEquals("Clear all 3 alerts?", clearAllConfirmTitle(3))
        assertEquals("Clear this alert?", clearAllConfirmTitle(1))
        assertEquals(
            "1 pending approval request will be declined. This cannot be undone.",
            clearAllConfirmBody(1)
        )
        assertEquals(
            "2 pending approval requests will be declined. This cannot be undone.",
            clearAllConfirmBody(2)
        )
        assertEquals(
            "This removes every alert from the list. Pending approval requests are not touched.",
            clearAllConfirmBody(0)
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
    }
}
