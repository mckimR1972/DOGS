package com.teamdogs.dogs.group

import com.teamdogs.dogs.AppLanguage
import com.teamdogs.dogs.LocalizedMessage

// Older and current cloud functions send Korean system copy. Never translate a user’s task or request.
internal fun Notification.displayBody(): String = when {
    type == "change_result" && title == "변경 제안을 적용할 수 없어요" -> systemMessage(body)
    type == "change_request" && title == "검토할 변경 제안이 있어요" -> systemMessage(body)
    else -> body
}

/** Server text kept in UI state: both languages are stored so a later language switch still shows the right one. */
internal fun serverMessage(korean: String) = LocalizedMessage(korean, systemMessage(korean, english = true))

internal fun systemMessage(value: String, english: Boolean = AppLanguage.english): String {
    if (!english) return value
    return when (value) {
        "돌봄 할 시간이에요" -> "Time for care"
        "돌봄 요청을 수락했어요" -> "Care request accepted"
        "돌봄 요청을 거절했어요" -> "Care request declined"
        "돌봄 요청을 처리할 수 없어요" -> "Care request unavailable"
        "돌봄 요청이 도착했어요" -> "New care request"
        "돌봄 일정이 변경됐어요" -> "Care schedule updated"
        "새 돌봄 일정이 생겼어요" -> "New care schedule"
        "검토할 변경 제안이 있어요" -> "Changes awaiting review"
        "그룹장으로서 대기 중인 제안을 확인해 주세요." -> "Review pending suggestions as the group owner."
        "ToDo 변경 제안이 도착했어요" -> "New task suggestion"
        "변경 제안이 승인됐어요" -> "Suggestion approved"
        "변경 제안이 거절됐어요" -> "Suggestion declined"
        "변경 제안을 적용할 수 없어요" -> "Could not apply suggestion"
        "처리 결과를 확인해 주세요." -> "Check the result."
        "일정이 삭제되어 적용하지 않았어요." -> "The schedule was deleted."
        "제안자가 그룹을 탈퇴하여 적용하지 않았어요." -> "The sender left the group."
        "제안 후 일정이 변경되어 적용하지 않았어요. 최신 일정으로 다시 제안해 주세요." -> "The schedule changed. Use the latest schedule to suggest again."
        "이전 형식의 제안이에요. 최신 일정으로 다시 제안해 주세요." -> "Outdated format. Use the latest schedule to suggest again."
        "반려견 정보가 변경되어 적용하지 않았어요." -> "The dog’s details changed."
        "종료된 그룹의 요청이에요." -> "This group has closed."
        "요청 당사자의 그룹 소속이 변경됐어요." -> "Group membership changed."
        "돌봄 날짜가 지난 요청이에요." -> "The care date has passed."
        "연결된 일정이 삭제됐어요." -> "The linked task was deleted."
        "이미 완료된 돌봄이에요." -> "This task is already complete."
        "해당 날짜의 반복 일정이 변경됐어요." -> "The schedule changed for that day."
        "그룹장은 일정을 직접 수정해 주세요." -> "As the owner, edit the schedule directly."
        "다른 내용으로 사용된 요청 번호예요.", "다른 제안에 사용된 요청 번호예요." -> "This request ID is already in use."
        "반복 요일을 확인해 주세요." -> "Check the repeat days."
        "받을 가족, 요청 내용과 날짜를 확인해 주세요." -> "Check the recipient, request and date."
        "변경할 내용을 입력해 주세요." -> "Enter a change."
        "변경할 일정 정보를 확인해 주세요." -> "Check the schedule details."
        "수락 또는 거절을 선택해 주세요." -> "Choose Accept or Decline."
        "승인 또는 거절을 선택해 주세요." -> "Choose Approve or Decline."
        "요청 정보를 확인해 주세요." -> "Check the request details."
        "요청받은 가족만 응답할 수 있어요." -> "Only the recipient can respond."
        "요청을 찾을 수 없어요." -> "Request not found."
        "요청이 너무 많아요. 잠시 후 다시 시도해 주세요." -> "Too many requests. Try again later."
        "이 날짜의 돌봄은 이미 다른 요청이 대기 중이거나 수락됐어요. 요청함을 확인해 주세요." ->
            "A request for this task and date is pending or accepted. Check your inbox."
        "이미 삭제된 일정이에요." -> "This schedule was deleted."
        "이미 응답한 요청이에요." -> "This request already has a response."
        "이미 처리된 제안이에요." -> "This suggestion was already reviewed."
        "일정이 변경됐어요. 닫고 최신 일정으로 다시 제안해 주세요." -> "Close and use the latest schedule to suggest again."
        "제안 이유는 500자까지 입력해 주세요." -> "Use up to 500 characters for your reason."
        "제안 정보를 확인해 주세요." -> "Check your suggestion."
        "제안을 찾을 수 없어요." -> "Suggestion not found."
        "제안이 너무 많아요. 잠시 후 다시 시도해 주세요." -> "Too many suggestions. Try again later."
        "현재 그룹 구성원만 사용할 수 있어요." -> "Only current group members have access."
        "현재 그룹의 반려견을 선택해 주세요." -> "Choose a dog in this group."
        "현재 그룹장만 제안을 처리할 수 있어요." -> "Only the current owner can review suggestions."
        else -> value
    }
}
