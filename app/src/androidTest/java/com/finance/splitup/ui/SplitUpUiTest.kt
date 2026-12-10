package com.finance.splitup.ui

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.finance.splitup.SplitUpApp
import com.finance.splitup.ui.theme.SplitUpTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SplitUpUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /**
     * The dashboard asks for permissions on first load. A system dialog would
     * take the window away from the test, so grant them up front.
     */
    @Before
    fun grantRuntimePermissions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val packageName = instrumentation.targetContext.packageName
        listOf(
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.CAMERA,
            Manifest.permission.READ_MEDIA_IMAGES
        ).forEach { permission ->
            runCatching {
                instrumentation.uiAutomation.grantRuntimePermission(packageName, permission)
            }
        }
    }

    @Test
    fun testAppLaunchAndDashboardNavigation() {
        composeTestRule.setContent {
            SplitUpTheme {
                SplitUpApp()
            }
        }

        waitForDashboard()
        composeTestRule.onNodeWithText("Dashboard").assertIsDisplayed()
        // Two cards carry this label.
        composeTestRule.onAllNodesWithText("Total Spent").onFirst().assertExists()
    }

    @Test
    fun testNavigationTabs() {
        composeTestRule.setContent {
            SplitUpTheme {
                SplitUpApp()
            }
        }

        waitForDashboard()

        // Switch to the Groups tab from the bottom bar.
        // The bottom bar item is the selectable node; a dashboard card may use
        // the same word.
        val groupsTab = composeTestRule.onNode(hasText("Groups") and isSelectable())
        // A real tap on this bar does not reach the app in the test host, so
        // run the click action of the item.
        groupsTab.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        groupsTab.assertIsSelected()
        // The dashboard cards are gone, so the tab really changed.
        composeTestRule.onAllNodesWithText("Total Spent").assertCountEquals(0)
    }

    /** SplitUpApp shows a 1.2 s launch splash; run its clock out first. */
    private fun waitForDashboard() {
        composeTestRule.mainClock.advanceTimeBy(3_000)
        composeTestRule.waitForIdle()
    }

    @Test
    fun testRenderCircularNavyPlatinumLogoToPng() {
        composeTestRule.setContent {
            com.finance.splitup.ui.components.PreviewCircularNavyPlatinumLogo()
        }

        val bitmap = composeTestRule.onRoot().captureToImage().asAndroidBitmap()
        // Gap #40: a developer-machine path made this test fail everywhere else.
        val scratchDir = java.io.File(
            androidx.test.platform.app.InstrumentationRegistry
                .getInstrumentation().targetContext.cacheDir,
            "ui-test"
        )
        if (!scratchDir.exists()) scratchDir.mkdirs()
        val file = java.io.File(scratchDir, "SplitUpCircularLogo.png")
        val out = java.io.FileOutputStream(file)
        try {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        } finally {
            out.close()
        }
    }
}
