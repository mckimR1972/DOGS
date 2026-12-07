package com.teamdogs.dogs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.ui.theme.DOGSTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The dog and profile dialogs stay open until the server answers, so a failed save never loses what was typed. */
class DogDialogTest {
    @get:Rule val compose = createComposeRule()
    private val dog = Dog(id = "d", group_id = "g", name = "콩이")

    private fun show(saving: Boolean = false, blocked: Boolean = false, error: String? = null,
        onSave: (Dog) -> Unit = {}, onDelete: () -> Unit = {}) = compose.setContent {
        DOGSTheme { DogDialog(dog, false, true, 2, null, {}, onSave, onDelete, null, saving, blocked, error) }
    }

    @Test fun cancellingTheDeleteConfirmationKeepsWhatWasTyped() {
        var deleted = false
        var saved: Dog? = null
        show(onSave = { saved = it }, onDelete = { deleted = true })
        compose.onNodeWithText("이름").performTextReplacement("보리")
        compose.onNodeWithTag("delete-dog").performScrollTo().performClick()
        compose.onNodeWithText("콩이를 삭제할까요?").assertExists()
        compose.onNodeWithText("콩이의 돌봄 일정 2개도 함께 삭제돼요.", substring = true).assertExists()
        compose.onNodeWithTag("cancel-delete-dog").performClick()
        compose.onNodeWithTag("confirm-delete-dog").assertDoesNotExist()
        assertFalse(deleted)
        compose.onNodeWithTag("save-dog").performClick()
        compose.runOnIdle { assertEquals("보리", saved?.name) }
    }

    @Test fun confirmingSendsTheDeleteAndKeepsTheDialogForTheAnswer() {
        var deleted = 0
        show(onDelete = { deleted++ })
        compose.onNodeWithTag("delete-dog").performScrollTo().performClick()
        compose.onNodeWithTag("confirm-delete-dog").performClick()
        compose.runOnIdle { assertEquals(1, deleted) }
        compose.onNodeWithTag("confirm-delete-dog").assertDoesNotExist()
        compose.onNodeWithTag("save-dog").assertExists()
    }

    @Test fun failureIsShownInsideTheDialogAndCanBeRetried() {
        show(error = "서버에 연결하지 못했어요.")
        compose.onNodeWithTag("dialog-error").performScrollTo().assertTextEquals("서버에 연결하지 못했어요.")
        compose.onNodeWithText("이름").assertIsEnabled()
        compose.onNodeWithTag("save-dog").assertIsEnabled()
    }

    @Test fun reconnectingDisablesSaveAndDeleteButNotClosing() {
        show(blocked = true)
        compose.onNodeWithTag("save-dog").assertIsNotEnabled()
        compose.onNodeWithTag("delete-dog").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("close-dog").assertIsEnabled().assertTextEquals("취소")
    }

    @Test fun losingTheConnectionAfterOpeningTheConfirmationDisablesOnlyTheFinalDelete() {
        var blocked by mutableStateOf(false)
        compose.setContent { DOGSTheme {
            DogDialog(dog, false, true, 0, null, {}, {}, { fail("delete sent while reconnecting") }, null, false, blocked, null)
        } }
        compose.onNodeWithTag("delete-dog").performScrollTo().performClick()
        compose.onNodeWithTag("confirm-delete-dog").assertIsEnabled()
        compose.runOnIdle { blocked = true }
        compose.onNodeWithTag("confirm-delete-dog").assertIsNotEnabled()
        compose.onNodeWithTag("cancel-delete-dog").assertIsEnabled()
    }

    @Test fun whileTheRequestIsOutFieldsAreLockedAndTheButtonOnlyCloses() {
        show(saving = true)
        compose.onNodeWithText("이름").assertIsNotEnabled()
        compose.onNodeWithTag("save-dog").assertIsNotEnabled()
        compose.onNodeWithTag("delete-dog").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("close-dog").assertIsEnabled().assertTextEquals("닫기")
        compose.onNodeWithText("처리하고 있어요. 창을 닫아도 요청은 계속 진행돼요.").assertExists()
    }

    @Test fun failedRequestUnlocksTheFieldsAndKeepsTheSubmittedValues() {
        var saving by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
        var saved: Dog? = null
        compose.setContent { DOGSTheme {
            DogDialog(dog, false, true, 0, null, {}, { saved = it; saving = true }, {}, null, saving, false, error)
        } }
        compose.onNodeWithText("이름").performTextReplacement("보리")
        compose.onNodeWithTag("save-dog").performClick()
        compose.onNodeWithText("이름").assertIsNotEnabled()
        compose.runOnIdle { saving = false; error = "저장하지 못했어요." }
        compose.onNodeWithText("이름").assertIsEnabled()
        compose.onNodeWithTag("dialog-error").performScrollTo().assertTextEquals("저장하지 못했어요.")
        saved = null
        compose.onNodeWithTag("save-dog").performClick()
        compose.runOnIdle { assertEquals("보리", saved?.name) }
    }

    @Test fun profileDialogLocksTheNameWhileSavingAndShowsItsFailure() {
        var saving by mutableStateOf(true)
        var error by mutableStateOf<String?>(null)
        val photo = ProfilePhotoState(null, false, false, {}, {})
        compose.setContent { DOGSTheme { MyProfileDialog("민지", photo, {}, {}, saving, false, error) } }
        compose.onNodeWithTag("profile-name").assertIsNotEnabled()
        compose.onNodeWithTag("save-profile").assertIsNotEnabled()
        compose.runOnIdle { saving = false; error = "이름을 저장하지 못했어요." }
        compose.onNodeWithTag("profile-name").assertIsEnabled()
        compose.onNodeWithTag("dialog-error").performScrollTo().assertTextEquals("이름을 저장하지 못했어요.")
    }
}
