package com.teamdogs.dogs.prototype

import com.teamdogs.dogs.localized
// Home wording. The tasks on the home tab are already narrowed to the selected dog, so a sentence that sounds like
// "the whole day is done" is only used for "전체". With a dog selected, the dog's name is spelled out instead.
// [filterName] is the selected dog's name, or null for "전체".

internal fun homeHeadline(total: Int, done: Int, filterName: String?): String = when {
    total > 0 -> localized("오늘 돌봄 ${total}개 중\n${done}개를 마쳤어요", "Today’s care\n$done of $total done")
    filterName != null -> localized("${filterName}의 오늘 돌봄이 없어요", "No tasks for $filterName today")
    else -> localized("오늘은 예정된 돌봄이 없어요", "No tasks today")
}

/**
 * Title and body of the card shown in place of "지금 할 일" when nothing is waiting.
 * [groupHasTodos]: the group has schedules even if none fall on today. [canCreate]: this person may add one.
 */
internal fun homeIdleCard(total: Int, filterName: String?, groupHasTodos: Boolean, canCreate: Boolean): Pair<String, String> = when {
    filterName != null && total == 0 -> localized("전체 보기에서 확인해 보세요", "Check all dogs") to localized("위에서 '전체'를 누르면 그룹의 모든 돌봄을 볼 수 있어요.", "Tap All above to see care for the whole group.")
    filterName != null -> localized("${filterName}의 오늘 돌봄을 모두 마쳤어요", "All done for $filterName today") to localized("다른 돌봄은 '전체'에서 확인할 수 있어요.", "Tap All to see other tasks.")
    total > 0 -> localized("오늘의 돌봄을 모두 마쳤어요", "All done today") to localized("가족 모두 수고했어요. 내일 일정은 아침에 다시 채워져요.", "Nice work, everyone! Tomorrow’s tasks appear in the morning.")
    groupHasTodos -> localized("오늘은 쉬어 가요", "Take a break today") to localized("요일별로 반복되는 돌봄은 해당 날짜에 다시 보여요.", "Weekly tasks appear on their scheduled days.")
    canCreate -> localized("첫 돌봄을 추가해 볼까요?", "Add your first task") to localized("할 일 탭에서 매일 하는 돌봄을 만들 수 있어요.", "Create a daily routine in Tasks.")
    else -> localized("할 일은 그룹장이 만들어요", "The owner adds tasks") to localized("그룹장이 할 일을 만들면 여기에 보여요.", "Tasks will appear here once the owner adds them.")
}

/** Line under "남은 일" when no task follows the one already shown in the "지금 할 일" card. */
internal fun homeNothingLeft(hasNext: Boolean, filterName: String?): String = when {
    hasNext && filterName != null -> localized("${filterName}의 일은 지금 할 일 하나만 남았어요.", "Just this task left for $filterName.")
    hasNext -> localized("지금 할 일 하나만 남았어요.", "Just this task left.")
    filterName != null -> localized("${filterName}의 남은 일이 없어요.", "No more tasks for $filterName.")
    else -> localized("남은 일이 없어요.", "No tasks left.")
}
