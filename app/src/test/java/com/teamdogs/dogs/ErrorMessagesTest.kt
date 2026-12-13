package com.teamdogs.dogs

import com.teamdogs.dogs.group.Notification
import com.teamdogs.dogs.group.displayBody
import com.teamdogs.dogs.group.groupActionError
import com.teamdogs.dogs.group.serverMessage
import com.teamdogs.dogs.group.systemMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Messages shown after a failed server call. Code-specific branches (FirebaseFunctionsException.Code) need an
 * Android runtime to load, so they are left to device tests; these cover the JVM-safe paths.
 */
class ErrorMessagesTest {
    private val hangul = Regex("[가-힣]")

    private fun assertBothLanguages(message: LocalizedMessage) {
        assertTrue(message.korean, hangul.containsMatchIn(message.korean))
        assertTrue(message.english, message.english.isNotBlank())
        assertFalse(message.english, hangul.containsMatchIn(message.english))
    }

    @Test fun storedMessagePicksTheLanguageWhenShown() {
        val message = groupActionError(IllegalStateException("offline"))
        assertEquals(message.korean, message.text(useEnglish = false))
        assertEquals(message.english, message.text(useEnglish = true))
    }

    @Test fun groupActionErrorFallsBackForErrorsThatAreNotFromCloudFunctions() {
        val offline = groupActionError(IllegalStateException("offline"))
        assertBothLanguages(offline)
        assertTrue(offline.korean.contains("다시 시도"))
        assertEquals(offline, groupActionError(RuntimeException()))
    }

    @Test fun systemMessageTranslatesKnownServerTextOnlyInEnglish() {
        assertEquals("Time for care", systemMessage("돌봄 할 시간이에요", english = true))
        assertEquals("돌봄 할 시간이에요", systemMessage("돌봄 할 시간이에요", english = false))
        assertEquals("Suggestion approved", systemMessage("변경 제안이 승인됐어요", english = true))
        assertEquals("This request ID is already in use.", systemMessage("다른 내용으로 사용된 요청 번호예요.", english = true))
        assertEquals("This request ID is already in use.", systemMessage("다른 제안에 사용된 요청 번호예요.", english = true))
    }

    @Test fun systemMessageNeverTranslatesWhatAFamilyMemberWrote() {
        assertEquals("저녁 산책 부탁해요", systemMessage("저녁 산책 부탁해요", english = true))
        assertEquals("", systemMessage("", english = true))
        assertEquals("돌봄 할 시간이에요 ", systemMessage("돌봄 할 시간이에요 ", english = true))
    }

    @Test fun serverMessageKeepsBothLanguagesForLaterLanguageChanges() {
        val known = serverMessage("요청을 찾을 수 없어요.")
        assertEquals("요청을 찾을 수 없어요.", known.korean)
        assertEquals("Request not found.", known.english)
        val unknown = serverMessage("새로 생긴 서버 문구")
        assertEquals("새로 생긴 서버 문구", unknown.korean)
        assertEquals("새로 생긴 서버 문구", unknown.english)
    }

    @Test fun notificationBodyIsTranslatedOnlyForServerWrittenChangeNotices() {
        // Tests run in Korean, so translated bodies read the same; the point is which bodies are passed through.
        val userText = Notification(type = "care_request", title = "돌봄 요청이 도착했어요", body = "보리 산책 부탁해요")
        assertEquals("보리 산책 부탁해요", userText.displayBody())
        val result = Notification(type = "change_result", title = "변경 제안을 적용할 수 없어요", body = "일정이 삭제되어 적용하지 않았어요.")
        assertEquals("일정이 삭제되어 적용하지 않았어요.", result.displayBody())
        val review = Notification(type = "change_request", title = "검토할 변경 제안이 있어요", body = "그룹장으로서 대기 중인 제안을 확인해 주세요.")
        assertEquals("그룹장으로서 대기 중인 제안을 확인해 주세요.", review.displayBody())
    }
}
