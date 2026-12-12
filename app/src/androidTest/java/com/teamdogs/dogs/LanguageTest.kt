package com.teamdogs.dogs

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.tips.HealthTips
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LanguageTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun await(matcher: SemanticsMatcher) {
        compose.waitUntil(15_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun switchAndRecreateInDemo() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("display_preferences", 0)
        val original = prefs.getString("selected_language", null)
        val intent = Intent(context, MainActivity::class.java).putExtra("preview", true)
        try {
            prefs.edit().remove("selected_language").commit()
            AppLanguage.load(context)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                await(hasTestTag("first-language-ko"))
                compose.onNodeWithTag("first-language-ko").performClick()
                await(hasContentDescription("설정"))
                compose.onNodeWithContentDescription("설정").performClick()
                compose.onNodeWithTag("language-en").performClick()
                await(hasText("Language"))
                compose.onNodeWithTag("language-en").assertIsSelected()
                assertEquals("Tomorrow", friendlyDay("2026-12-13", "2026-12-12"))
                assertEquals("Mon, Fri weekly", RepeatRule("weekly", listOf(1, 5)).label())
                assertTrue(HealthTips.all { !it.text.contains(Regex("[가-힣]")) })
                assertEquals("New care request", systemMessage("돌봄 요청이 도착했어요"))
                assertEquals("보리 산책", Notification(type = "care_request", body = "보리 산책").displayBody())
                scenario.recreate()
                await(hasText("Language"))
                compose.onNodeWithTag("language-ko").performClick()
                await(hasText("언어"))
                compose.onNodeWithTag("language-ko").assertIsSelected()
                assertEquals("내일", friendlyDay("2026-12-13", "2026-12-12"))
            }
            prefs.edit().remove("selected_language").commit()
            AppLanguage.load(context)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                await(hasTestTag("first-language-en"))
                compose.onNodeWithTag("first-language-en").performClick()
                await(hasContentDescription("Settings"))
                // Wait for the new activity to receive focus after the locale change.
                compose.waitUntil(10_000) {
                    var focused = false
                    scenario.onActivity { focused = it.hasWindowFocus() }
                    focused
                }
                fun openTab(index: Int) {
                    val tab = compose.onNodeWithTag("tab-$index")
                    tab.performClick()
                    tab.assertIsSelected()
                }
                openTab(1)
                compose.onNodeWithTag("add-todo").assertIsDisplayed().assertContentDescriptionEquals("Add task")
                    .performClick()
                compose.onNodeWithText("Save task").assertExists()
                compose.onNodeWithText("Cancel").performClick()
                openTab(2)
                compose.onNodeWithText("Family album").assertIsDisplayed()
                compose.onNodeWithContentDescription("Add photo").assertIsDisplayed()
                openTab(3)
                compose.onNodeWithText("Family").performScrollTo().assertIsDisplayed()
                scenario.recreate()
                await(hasContentDescription("Settings"))
                compose.onNodeWithTag("first-language-en").assertDoesNotExist()
            }
        } finally {
            prefs.edit().putString("selected_language", original).commit()
            AppLanguage.load(context)
        }
    }
}
