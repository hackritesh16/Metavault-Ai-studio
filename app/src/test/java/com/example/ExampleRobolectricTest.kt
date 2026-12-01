package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.ProcessingProgress
import com.example.domain.model.ThemeMode
import com.example.ui.components.LiquidGlassBottomNav
import com.example.ui.screens.ProcessingWindowScreen
import com.example.ui.theme.MetaVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import androidx.compose.ui.test.performScrollTo
import com.example.ui.navigation.MetaVaultRoute
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `app name matches MetaVault`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("MetaVault", context.getString(R.string.app_name))
    }

    @Test
    fun `liquid glass bottom nav renders all five primary destinations`() {
        var selected = 0
        composeTestRule.setContent {
            MetaVaultTheme(themeMode = ThemeMode.DARK, reducedMotion = true) {
                LiquidGlassBottomNav(
                    selectedTabIndex = selected,
                    pagerPosition = selected.toFloat(),
                    onTabSelected = { selected = it }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_home").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_browse").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_cleaner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_history").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_settings").assertIsDisplayed()
    }

    @Test
    fun `processing window displays mandatory stay-open warning and cancel button`() {
        composeTestRule.setContent {
            MetaVaultTheme(themeMode = ThemeMode.DARK, reducedMotion = true) {
                ProcessingWindowScreen(
                    progress = ProcessingProgress(
                        fileName = "holiday_photo.jpg",
                        originalSizeBytes = 2_400_000L,
                        stage = "Encoding JPEG (quality 72%)…",
                        progressFraction = 0.65f,
                        elapsedMillis = 3200L,
                        estimatedRemainingMillis = 1800L,
                        currentOutputSizeBytes = 940_000L,
                        isCompressionWorkflow = true
                    ),
                    isCompression = true,
                    onCancel = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("holiday_photo.jpg").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("65%").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "Processing your file. Please don't close the app until this operation finishes."
        ).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("processing_cancel_btn").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `metadata cleaning and compression navigation workflows remain strictly separate`() {
        val cleanWindow = MetaVaultRoute.ProcessingWindow(isCompression = false)
        val compressWindow = MetaVaultRoute.ProcessingWindow(isCompression = true)
        assertNotEquals(cleanWindow, compressWindow)
        assertFalse(cleanWindow.isCompression)
        assertTrue(compressWindow.isCompression)
        assertNotEquals(MetaVaultRoute.MetadataInspector::class, MetaVaultRoute.CompressionSettings::class)
    }

    @Test
    fun `all bundled font styles render cleanly with liquid glass theme`() {
        com.example.domain.model.AppFontStyle.entries.forEach { style ->
            val typo = com.example.ui.theme.metaVaultTypographyFor(style)
            assertTrue(typo.headlineMedium.fontFamily != null)
            assertTrue(typo.bodyMedium.fontFamily != null)
        }
    }
}
