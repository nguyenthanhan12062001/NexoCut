package com.nexo.tool

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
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
    fun `app identity matches NexoCut and com_nexo_tool v1_10_1`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("NexoCut", context.getString(R.string.app_name))
        assertEquals("com.nexo.tool", BuildConfig.APPLICATION_ID)
        assertEquals("1.10.1", BuildConfig.VERSION_NAME)
        assertEquals(19, BuildConfig.VERSION_CODE)
    }

    @Test
    fun `studio shows empty recent state and navigates to video splitter`() {
        composeRule.setContent { NexoToolApp() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("studio_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("studio_screen")
            .performScrollToNode(hasTestTag("studio_empty_recent_card"))
        composeRule.onNodeWithTag("studio_empty_recent_card").assertIsDisplayed()

        composeRule.onNodeWithTag("studio_screen")
            .performScrollToNode(hasTestTag("tool_card_video_splitter"))
        composeRule.onNodeWithTag("tool_card_video_splitter").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("video_splitter_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("overlap_value_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("overlap_value_text").assertTextEquals("3s")

        composeRule.onNodeWithTag("overlap_increase_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overlap_value_text").assertTextEquals("4s")

        composeRule.onNodeWithTag("splitter_frame_accurate_switch").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("splitter_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("studio_screen").assertIsDisplayed()
    }

    @Test
    fun `navigate studio to merge and compress screens with polished empty states`() {
        composeRule.setContent { NexoToolApp() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("studio_screen")
            .performScrollToNode(hasTestTag("tool_card_merge"))
        composeRule.onNodeWithTag("tool_card_merge").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("merge_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("merge_empty_card").assertIsDisplayed()
        composeRule.onNodeWithTag("merge_mode_audio").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("merge_empty_card").assertIsDisplayed()
        composeRule.onNodeWithTag("merge_back_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("studio_screen")
            .performScrollToNode(hasTestTag("tool_card_compress"))
        composeRule.onNodeWithTag("tool_card_compress").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compress_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("compress_empty_card").assertIsDisplayed()
        composeRule.onNodeWithTag("compress_list")
            .performScrollToNode(hasTestTag("compress_fps_chip_30"))
        composeRule.onNodeWithTag("compress_fps_chip_30").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compress_fps_chip_60").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compress_list")
            .performScrollToNode(hasTestTag("compress_preset_custom"))
        composeRule.onNodeWithTag("compress_preset_custom").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compress_list")
            .performScrollToNode(hasTestTag("compress_bitrate_slider"))
        composeRule.onNodeWithTag("compress_bitrate_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("compress_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("studio_screen").assertIsDisplayed()
    }

    @Test
    fun `switch bottom nav tabs across presets and queue empty states`() {
        composeRule.setContent { NexoToolApp() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_presets_tab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("presets_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("presets_empty_card").assertIsDisplayed()
        composeRule.onNodeWithTag("presets_tab_audio").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("presets_empty_card").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_queue_tab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_queue_screen").assertIsDisplayed()
    }

    @Test
    fun `open settings verify author switch theme and change language to english`() {
        composeRule.setContent { NexoToolApp() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("studio_settings_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_mode_light").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("theme_mode_system").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_output_folder_card"))
        composeRule.onNodeWithTag("settings_output_folder_button").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_video_cover_card"))
        composeRule.onNodeWithTag("video_cover_mode_metadata").assertIsDisplayed()
        composeRule.onNodeWithTag("video_cover_mode_intro_frame").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_cover_mode_metadata").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_about_card"))
        composeRule.onNodeWithTag("settings_author_name").assertTextEquals("Nguyen Thanh An")
        composeRule.onNodeWithTag("settings_cpp_status_dot").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_cpp_status_value").assertTextEquals("Inactive")

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_language_row"))
        composeRule.onNodeWithTag("settings_language_row").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("language_picker_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("language_picker_list")
            .performScrollToNode(hasTestTag("language_option_en"))
        composeRule.onNodeWithTag("language_option_en").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Language").assertIsDisplayed()

        composeRule.onNodeWithTag("language_picker_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_language_row"))
        composeRule.onNodeWithTag("settings_language_row").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("language_picker_list")
            .performScrollToNode(hasTestTag("language_option_vi"))
        composeRule.onNodeWithTag("language_option_vi").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ngôn ngữ").assertIsDisplayed()

        composeRule.onNodeWithTag("language_picker_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_about_card"))
        composeRule.onNodeWithTag("settings_cpp_status_value").assertTextEquals("Không hoạt động")
    }
}
