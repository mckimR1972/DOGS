package com.teamdogs.dogs

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.teamdogs.dogs.auth.AuthUiState
import com.teamdogs.dogs.group.GroupLoadingScreen
import com.teamdogs.dogs.ui.auth.LoginScreen
import com.teamdogs.dogs.ui.theme.DOGSTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class CoverAndLoadingScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun resizingKeepsTheFormAndItsInputWithTheCover() {
        val size = mutableStateOf(DpSize(390.dp, 840.dp))
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size.value)) {
                DOGSTheme {
                    LoginScreen(AuthUiState(), {}, {})
                }
            }
        }
        val cover = compose.onNodeWithTag("loginCover")
        val form = compose.onNodeWithTag("loginForm")
        val email = compose.onNodeWithTag("loginEmail")
        val compactCover = cover.fetchSemanticsNode().boundsInRoot
        val compactForm = form.fetchSemanticsNode().boundsInRoot
        assertTrue("Compact form appears below the cover", compactForm.top >= compactCover.bottom)
        email.performTextInput("demo@example.com")

        compose.runOnIdle { size.value = DpSize(1000.dp, 650.dp) }
        val wideCover = cover.fetchSemanticsNode().boundsInRoot
        val wideForm = form.fetchSemanticsNode().boundsInRoot
        assertTrue("Wide form appears beside the cover", wideForm.left >= wideCover.right)
        email.assertTextContains("demo@example.com")
    }

    @Test fun failedGroupLoadReplacesSkeletonAndProvidesRetryAndSignOut() {
        val error = mutableStateOf<String?>(null)
        var retries = 0
        var exits = 0
        compose.setContent {
            DOGSTheme(darkTheme = true) {
                GroupLoadingScreen(error.value, { retries++ }, { exits++ })
            }
        }
        compose.onNodeWithTag("groupLoadingSkeleton").assertIsDisplayed()

        compose.runOnIdle { error.value = "연결을 확인해 주세요." }
        compose.onNodeWithTag("groupLoadingSkeleton").assertDoesNotExist()
        compose.onNodeWithText("연결을 확인해 주세요.").assertIsDisplayed()
        compose.onNodeWithText("다시 시도").performClick()
        compose.onNodeWithText("로그아웃").performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            assertEquals(1, exits)
        }
    }
}
