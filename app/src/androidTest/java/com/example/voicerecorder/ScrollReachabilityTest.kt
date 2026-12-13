package com.example.voicerecorder

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test

/**
 * Run on a small emulator (e.g. 1080x2400 or smaller) with: ./gradlew connectedDebugAndroidTest
 */
class ScrollReachabilityTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun scrollTo(tag: String) {
        rule.onNodeWithTag("screen_list").performScrollToNode(hasTestTag(tag))
        rule.onNodeWithTag(tag).assertIsDisplayed()
    }

    @Test
    fun everyControlIsReachableByScrolling() {
        listOf(
            "voice_name", "voice_id", "update_package", "level_selector", "record_button", "play_button",
            "custom_phrase", "category_filter", "subcategory_filter", "import_button",
            "ai_settings_toggle", "generate_button", "save_button"
        ).forEach(::scrollTo)
    }

    @Test
    fun filtersCanBeEdited() {
        scrollTo("category_filter")
        rule.onNodeWithTag("category_filter").performTextInput("abc")
        scrollTo("subcategory_filter")
        rule.onNodeWithTag("subcategory_filter").performTextInput("xyz")
    }

    @Test
    fun buttonEnabledStates() {
        scrollTo("import_button")
        rule.onNodeWithTag("import_button").assertIsEnabled()
        scrollTo("play_button")
        rule.onNodeWithTag("play_button").assertIsNotEnabled()   // no recording yet
        scrollTo("save_button")
        rule.onNodeWithTag("save_button").assertIsNotEnabled()   // no recording yet
    }

    @Test
    fun aiSettingsExpandAndGenerateStaysReachable() {
        scrollTo("ai_settings_toggle")
        rule.onNodeWithTag("ai_settings_toggle").performClick()
        scrollTo("generate_button")
    }
}
