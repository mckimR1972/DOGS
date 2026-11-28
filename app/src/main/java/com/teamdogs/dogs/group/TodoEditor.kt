package com.teamdogs.dogs.group

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import com.teamdogs.dogs.ui.components.*
import com.teamdogs.dogs.ui.theme.DogsTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private val weekdayNames = listOf("월", "화", "수", "목", "금", "토", "일")
fun RepeatRule.label(): String = if (frequency == "daily") "매일" else
    weekdays.sorted().mapNotNull { weekdayNames.getOrNull(it - 1) }.joinToString("·") + " 반복"
fun validTodoInput(todo: Todo): Boolean {
    val r = todo.repeat_rule
    return todo.title.isNotBlank() && todo.title.length <= 100 && todo.note.length <= 1000 && validOptionalTime(todo.due_at) &&
        r.weekdays.distinct().size == r.weekdays.size && r.weekdays.all { it in 1..7 } &&
        ((r.frequency == "daily" && r.weekdays.isEmpty()) || (r.frequency == "weekly" && r.weekdays.isNotEmpty()))
}
data class TodoEditorTarget(val todo: Todo, val isNew: Boolean)
data class TodoEditorState(val saving: Boolean = false, val error: String? = null)

class TodoEditorViewModel(private val repository: TodoRepository) : ViewModel() {
    private val mutable = MutableStateFlow(TodoEditorState())
    val state = mutable.asStateFlow()
    fun resetError() { if (!mutable.value.saving) mutable.value = TodoEditorState() }
    private fun allowed(snapshot: GroupSnapshot, todo: Todo): Boolean =
        snapshot.user.id == snapshot.group.leader_id && todo.group_id == snapshot.group.id
    fun save(snapshot: GroupSnapshot, todo: Todo, isNew: Boolean, onSuccess: () -> Unit) {
        if (mutable.value.saving) return
        val old = snapshot.todos.find { it.id == todo.id }
        if (!allowed(snapshot, todo)) { mutable.value = TodoEditorState(error = "그룹장만 일정을 변경할 수 있어요."); return }
        if (!validTodoInput(todo) || (todo.dog_id != null && snapshot.dogs.none { it.id == todo.dog_id }) ||
            (if (isNew) todo.created_by != snapshot.user.id || old != null else old == null || old.created_by != todo.created_by)) {
            mutable.value = TodoEditorState(error = "일정 정보를 다시 확인해 주세요."); return
        }
        mutate(onSuccess) { if (isNew) repository.saveTodo(todo) else repository.updateTodo(todo) }
    }
    fun delete(snapshot: GroupSnapshot, todo: Todo, onSuccess: () -> Unit) {
        if (mutable.value.saving) return
        if (!allowed(snapshot, todo) || snapshot.todos.none { it.id == todo.id }) {
            mutable.value = TodoEditorState(error = "그룹장만 현재 그룹의 일정을 삭제할 수 있어요."); return
        }
        mutate(onSuccess) { repository.deleteTodo(todo.group_id, todo.id) }
    }
    private fun mutate(onSuccess: () -> Unit, action: suspend () -> Unit) {
        mutable.value = TodoEditorState(saving = true)
        viewModelScope.launch {
            try {
                // Await server acknowledgement. Do not dismiss the user's draft on failure.
                action()
                mutable.value = TodoEditorState()
                onSuccess()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val message = when ((e as? FirebaseFirestoreException)?.code) {
                    FirebaseFirestoreException.Code.NOT_FOUND -> "이미 삭제된 일정이에요. 닫은 뒤 새로고침해 주세요."
                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> "그룹장 권한이 변경됐어요. 닫은 뒤 새로고침해 주세요."
                    else -> "저장하지 못했어요. 연결을 확인한 뒤 다시 시도해 주세요."
                }
                mutable.value = TodoEditorState(error = message)
            }
        }
    }
}

@Composable internal fun TodoManagementDialog(snapshot: GroupSnapshot, onEdit: (Todo) -> Unit, onDismiss: () -> Unit, proposal: Boolean = false) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(if(proposal) "변경할 일정 선택" else "일정 관리") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if(proposal) "변경할 일정을 선택해 주세요. 오늘 일정이 없거나 이미 완료한 할 일도 제안할 수 있어요." else "오늘 일정이 없거나 이미 완료한 할 일도 여기서 수정할 수 있어요.", style = MaterialTheme.typography.bodySmall)
                if (snapshot.todos.isEmpty()) Text("등록된 반복 일정이 없어요.")
                snapshot.todos.sortedWith(compareBy<Todo> { it.due_at.isBlank() }.thenBy { it.due_at }.thenBy { it.title }).forEach { todo ->
                    ListDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(todo.title, style = MaterialTheme.typography.bodyLarge)
                            Text("${todo.repeat_rule.label()} · ${todo.due_at.ifBlank { "시간 미정" }}", style = MaterialTheme.typography.labelMedium,
                                color = DogsTheme.colors.textTertiary)
                            Text(snapshot.dogs.find { it.id == todo.dog_id }?.name ?: "그룹 공통", style = MaterialTheme.typography.labelMedium)
                        }
                        TextLink(if(proposal) "제안" else "수정", { onEdit(todo) }, Modifier.testTag("manage-todo-${todo.id}"))
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } })
}

@Composable internal fun TodoEditorDialog(todo: Todo, isNew: Boolean, dogs: List<Dog>, ui: TodoEditorState,
    onDismiss: () -> Unit, onSave: (Todo) -> Unit, onDelete: () -> Unit,
    proposal: Boolean = false, extraContent: (@Composable () -> Unit)? = null) {
    var title by rememberSaveable(todo.id) { mutableStateOf(todo.title) }
    var time by rememberSaveable(todo.id) { mutableStateOf(todo.due_at) }
    var dogId by rememberSaveable(todo.id) { mutableStateOf(todo.dog_id.orEmpty()) }
    var frequency by rememberSaveable(todo.id) { mutableStateOf(todo.repeat_rule.frequency) }
    var days by rememberSaveable(todo.id) { mutableStateOf(todo.repeat_rule.weekdays) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!ui.saving) onDismiss() }, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(if (proposal) "할 일 변경 제안" else if (isNew) "할 일 만들기" else "할 일 수정") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                DogsTextField("이름", title, { title = it.take(100) }, enabled = !ui.saving,
                    fieldModifier = Modifier.testTag("todo-title"), placeholder = "예: 저녁 산책")
                DogsTextField("시간 (선택)", time, { time = it.take(5) }, enabled = !ui.saving,
                    fieldModifier = Modifier.testTag("todo-time"), placeholder = "19:30", helper = "비우면 시간 미정이에요.")
                Text("반복", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = frequency == "daily", onClick = { frequency = "daily" }, enabled = !ui.saving, label = { Text("매일") })
                    FilterChip(selected = frequency == "weekly", onClick = { frequency = "weekly" }, enabled = !ui.saving, label = { Text("요일 선택") })
                }
                if (frequency == "weekly") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        weekdayNames.forEachIndexed { index, label ->
                            val day = index + 1
                            FilterChip(selected = day in days, onClick = { days = if (day in days) days - day else (days + day).sorted() },
                                enabled = !ui.saving, modifier = Modifier.testTag("todo-weekday-$day"), label = { Text(label) })
                        }
                    }
                    Text("한 개 이상의 요일을 선택해 주세요.", style = MaterialTheme.typography.bodySmall)
                }
                Text("반려견", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = dogId.isBlank(), onClick = { dogId = "" }, enabled = !ui.saving, label = { Text("그룹 공통") })
                    dogs.forEach { dog -> FilterChip(selected = dog.id == dogId, onClick = { dogId = dog.id }, enabled = !ui.saving, label = { Text(dog.name) }) }
                }
                extraContent?.invoke()
                Text(if (proposal) "그룹장이 승인하면 일정에 반영돼요. 승인 전까지 기존 일정이 유지돼요."
                    else if (isNew) "선택한 요일에 반복돼요. 이미 한 돌봄은 돌봄 기록에 남겨 주세요."
                    else "변경한 일정은 오늘부터 적용돼요. 이미 남긴 돌봄 기록은 그대로 유지돼요.", style = MaterialTheme.typography.bodySmall)
                (error ?: ui.error)?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("todo-error")) }
                if (ui.saving) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("서버에 저장 중이에요…", style = MaterialTheme.typography.bodySmall) }
                if (!isNew && !proposal) TextLink("일정 삭제", { confirmDelete = true }, enabled = !ui.saving, color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = { PrimaryButton(if (ui.saving) "저장 중…" else if (proposal) "제안 보내기" else "할 일 저장", {
            val repeat = RepeatRule(frequency, if (frequency == "daily") emptyList() else days.sorted())
            val draft = todo.copy(title = title.trim(), due_at = time.trim(), dog_id = dogId.ifBlank { null }, repeat_rule = repeat)
            error = when {
                draft.title.isBlank() -> "할 일 이름을 입력해 주세요."
                !validOptionalTime(draft.due_at) -> "시간을 HH:mm 형식으로 입력하거나 비워 주세요."
                frequency == "weekly" && days.isEmpty() -> "반복할 요일을 한 개 이상 선택해 주세요."
                else -> null
            }
            if (error == null) onSave(draft)
        }, enabled = !ui.saving) }, dismissButton = { TextButton(onClick = onDismiss, enabled = !ui.saving) { Text("취소") } })
    if (confirmDelete) AlertDialog(onDismissRequest = { if (!ui.saving) confirmDelete = false },
        containerColor = MaterialTheme.colorScheme.background, title = { Text("일정을 삭제할까요?") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("‘${todo.title}’ 반복 일정이 삭제돼요. 이미 남긴 돌봄 기록은 유지돼요.")
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (ui.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        } }, confirmButton = { TextButton(onClick = onDelete, enabled = !ui.saving) { Text("삭제하기") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }, enabled = !ui.saving, modifier = Modifier.testTag("cancel-todo-delete")) { Text("취소") } })
}
