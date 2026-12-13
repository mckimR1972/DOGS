package com.teamdogs.dogs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.teamdogs.dogs.auth.AuthPage
import com.teamdogs.dogs.auth.AuthUiState
import com.teamdogs.dogs.prototype.*
import com.teamdogs.dogs.ui.auth.LoginScreen
import com.teamdogs.dogs.ui.theme.DOGSTheme
import org.junit.*
import org.junit.Assert.*

class EnglishLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("display_preferences", 0)
    private var original: String? = null

    @Before fun useEnglish() {
        original = prefs.getString("selected_language", null)
        AppLanguage.select(context, true)
    }

    @After fun restoreLanguage() {
        prefs.edit().putString("selected_language", original).commit()
        AppLanguage.load(context)
    }

    private fun narrowScreen(content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            val englishContext = AppLanguage.wrap(LocalContext.current)
            CompositionLocalProvider(
                LocalContext provides englishContext,
                LocalConfiguration provides englishContext.resources.configuration,
                LocalDensity provides Density(LocalDensity.current.density, 1.3f),
            ) {
                DOGSTheme { Box(Modifier.width(320.dp)) { content() } }
            }
        }
    }

    private fun checkText(label: String) {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertTrue("No text layout for $label", results.isNotEmpty())
        results.forEach { result ->
            // Compose may lay out a paragraph at the parent's maximum width and then
            // shrink the Text node to fit. Compare the painted lines with the final node.
            assertFalse("$label exceeds its height", result.didOverflowHeight)
            for (line in 0 until result.lineCount) {
                assertFalse("$label was truncated", result.isLineEllipsized(line))
                val width = result.getLineRight(line) - result.getLineLeft(line)
                assertTrue("$label needs $width px, has ${result.size.width}", width <= result.size.width + 1f)
            }
        }
    }

    @Test fun passwordHintsFitWithLargeText() {
        narrowScreen { LoginScreen(AuthUiState(page = AuthPage.SIGN_UP), {}, {}) }
        listOf("8+ characters", "Number", "Symbol", "No spaces", "Send email").forEach(::checkText)
    }

    @Test fun englishSetupPreservesNamesAndBuildsEnglishStarterTasks() {
        val store = object : CareStore {
            override fun load(): CareState? = null
            override fun save(state: CareState) {}
        }
        val controller = CareController(store, false)
        narrowScreen { PrototypeApp("local", false, "", false, {}, {}, {}, controller) }
        checkText("What’s your name?")
        compose.onNodeWithTag("setup-nickname").performTextInput("Alex Kim")
        fun next() = compose.onNodeWithTag("setup-next").performScrollTo().performClick()
        next()
        compose.onNodeWithTag("setup-pet").performTextInput("Bori")
        next()
        next()
        checkText("Go to Home")
        next()
        compose.runOnIdle {
            assertEquals("Alex Kim", controller.state.nickname)
            assertEquals("Bori", controller.state.pets.single().name)
            assertEquals("Our family", controller.state.groupName)
            assertEquals(setOf("Breakfast", "Walk", "Fresh water"), controller.state.tasks.map { it.title }.toSet())
        }
    }
}
