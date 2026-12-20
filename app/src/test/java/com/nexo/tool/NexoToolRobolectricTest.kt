package com.nexo.tool

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.BuildConfig
import com.example.R
import com.nexo.tool.app.NexoToolApp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexoToolRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `app identity matches NexoCut and com_nexo_tool`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("NexoCut", context.getString(R.string.app_name))
        assertEquals("com.nexo.tool", BuildConfig.APPLICATION_ID)
        assertEquals("1.0.0", BuildConfig.VERSION_NAME)
        assertEquals(1, BuildConfig.VERSION_CODE)
    }

    @Test
    fun `navigate studio to video splitter and adjust overlap`() {
        composeRule.setContent { NexoToolApp() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("studio_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("tool_card_video_splitter").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("video_splitter_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("overlap_value_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("overlap_value_text").assertTextEquals("3s")

        composeRule.onNodeWithTag("overlap_increase_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overlap_value_text").assertTextEquals("4s")

        composeRule.onNodeWithTag("splitter_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("studio_screen").assertIsDisplayed()
    }

    @Test
    fun `switch bottom nav tabs across presets and queue`() {
        composeRule.setContent { NexoToolApp() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_presets_tab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("presets_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("presets_tab_audio").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MP3 320kbps Studio").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_queue_tab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_queue_screen").assertIsDisplayed()
    }
}
