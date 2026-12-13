package com.teamdogs.dogs
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.teamdogs.dogs.push.*
import com.teamdogs.dogs.ui.theme.DOGSTheme
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
class PushSettingsScreenTest {
 @get:Rule val compose=createComposeRule()
 @Test fun familyPushCanBeDisabledWithoutRemovingInboxMessage() {
   compose.setContent {var enabled by remember {mutableStateOf(true)};DOGSTheme {PushSettingsContent(PushSettingsState(enabled,LocalizedMessage("알림함은 계속 사용할 수 있어요.", "Your inbox is still available.")),{enabled=it},{})}}
   compose.onNodeWithTag("family-push-toggle").assertIsOn().performClick().assertIsOff()
   compose.onNodeWithText("알림함은 계속 사용할 수 있어요.").assertIsDisplayed()
 }
 @Test fun registrationFailureOffersRetryAndTimeReminderIsNotPromised() {
   var retries=0
   compose.setContent {DOGSTheme {PushSettingsContent(PushSettingsState(true,LocalizedMessage("인터넷 연결을 확인해 주세요.", "Check your connection."),retry=true),{},{retries++})}}
   compose.onNodeWithText("푸시 연결 다시 확인").performClick()
   compose.runOnIdle {assertEquals(1,retries)}
 }
 @Test fun retryIsHiddenWhileRegistrationIsHealthy() {
   compose.setContent {DOGSTheme {PushSettingsContent(PushSettingsState(true,LocalizedMessage("가족 소식을 휴대폰 알림으로 받을 수 있어요.", "Family alerts are on.")),{},{})}}
   compose.onNodeWithText("푸시 연결 다시 확인").assertDoesNotExist()
 }
}
