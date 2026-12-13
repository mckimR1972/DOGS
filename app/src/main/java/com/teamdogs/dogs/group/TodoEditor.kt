package com.teamdogs.dogs.group

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.LocalizedMessage
import com.teamdogs.dogs.localized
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

private val weekdayNames get() = if (com.teamdogs.dogs.AppLanguage.english)
    listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
else listOf("월", "화", "수", "목", "금", "토", "일")
fun RepeatRule.label(): String = if (frequency == "daily") localized("매일", "Daily") else
    weekdays.sorted().mapNotNull { weekdayNames.getOrNull(it - 1) }.joinToString(localized("·", ", ")) + localized(" 반복", " weekly")
fun validTodoInput(todo: Todo): Boolean {
    val r = todo.repeat_rule
    return todo.title.isNotBlank() && todo.title.length <= 100 && todo.note.length <= 1000 && validOptionalTime(todo.due_at) &&
        r.weekdays.distinct().size == r.weekdays.size && r.weekdays.all { it in 1..7 } &&
        ((r.frequency == "daily" && r.weekdays.isEmpty()) || (r.frequency == "weekly" && r.weekdays.isNotEmpty()))
}
data class TodoEditorTarget(val todo: Todo, val isNew: Boolean)
data class TodoEditorState(val saving: Boolean = false, val error: LocalizedMessage? = null)

class TodoEditorViewModel(private val repository: TodoRepository) : ViewModel() {
    private val mutable = MutableStateFlow(TodoEditorState())
    val state = mutable.asStateFlow()
    fun resetError() { if (!mutable.value.saving) mutable.value = TodoEditorState() }
    private fun allowed(snapshot: GroupSnapshot, todo: Todo): Boolean =
        snapshot.user.id == snapshot.group.leader_id && todo.group_id == snapshot.group.id
    fun save(snapshot: GroupSnapshot, todo: Todo, isNew: Boolean, onSuccess: () -> Unit) {
        if (mutable.value.saving) return
        val old = snapshot.todos.find { it.id == todo.id }
        if (!allowed(snapshot, todo)) { mutable.value = TodoEditorState(error = LocalizedMessage("그룹장만 일정을 변경할 수 있어요.", "Only the owner can change schedules.")); return }
        if (!validTodoInput(todo) || (todo.dog_id != null && snapshot.dogs.none { it.id == todo.dog_id }) ||
            (if (isNew) todo.created_by != snapshot.user.id || old != null else old == null || old.created_by != todo.created_by)) {
            mutable.value = TodoEditorState(error = LocalizedMessage("일정 정보를 다시 확인해 주세요.", "Check the schedule details.")); return
        }
        mutate(onSuccess) { if (isNew) repository.saveTodo(todo) else repository.updateTodo(todo) }
    }
    fun delete(snapshot: GroupSnapshot, todo: Todo, onSuccess: () -> Unit) {
        if (mutable.value.saving) return
        if (!allowed(snapshot, todo) || snapshot.todos.none { it.id == todo.id }) {
            mutable.value = TodoEditorState(error = LocalizedMessage("그룹장만 현재 그룹의 일정을 삭제할 수 있어요.", "Only the owner can delete schedules.")); return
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
                    FirebaseFirestoreException.Code.NOT_FOUND -> LocalizedMessage("이미 삭제된 일정이에요. 닫은 뒤 새로고침해 주세요.", "Schedule deleted. Close and refresh.")
                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> LocalizedMessage("그룹장 권한이 변경됐어요. 닫은 뒤 새로고침해 주세요.", "Ownership changed. Close and refresh.")
                    else -> LocalizedMessage("저장하지 못했어요. 연결을 확인한 뒤 다시 시도해 주세요.", "Could not save. Check your connection and try again.")
                }
                mutable.value = TodoEditorState(error = message)
            }
        }
    }
}

@Composable internal fun TodoManagementDialog(snapshot: GroupSnapshot, onEdit: (Todo) -> Unit, onDismiss: () -> Unit, proposal: Boolean = false) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(if(proposal) stringResource(R.string.dogs_choose_a_schedule) else stringResource(R.string.dogs_schedules)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if(proposal) stringResource(R.string.dogs_choose_a_schedule_to_change_including_completed) else stringResource(R.string.dogs_you_can_edit_completed_tasks_and_tasks), style = MaterialTheme.typography.bodySmall)
                if (snapshot.todos.isEmpty()) Text(stringResource(R.string.dogs_no_recurring_tasks_yet))
                snapshot.todos.sortedWith(compareBy<Todo> { it.due_at.isBlank() }.thenBy { it.due_at }.thenBy { it.title }).forEach { todo ->
                    ListDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(todo.title, style = MaterialTheme.typography.bodyLarge)
                            Text(todo.scheduleText(), style = MaterialTheme.typography.labelMedium,
                                color = DogsTheme.colors.textTertiary)
                            Text(snapshot.dogs.find { it.id == todo.dog_id }?.name ?: stringResource(R.string.dogs_todo_change_detail_shared), style = MaterialTheme.typography.labelMedium)
                        }
                        TextLink(if(proposal) stringResource(R.string.dogs_suggest) else stringResource(R.string.dogs_edit), { onEdit(todo) }, Modifier.testTag("manage-todo-${todo.id}"))
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dogs_close)) } })
}

@Composable internal fun TodoEditorDialog(todo: Todo, isNew: Boolean, dogs: List<Dog>, ui: TodoEditorState,
    onDismiss: () -> Unit, onSave: (Todo) -> Unit, onDelete: () -> Unit,
    proposal: Boolean = false, extraContent: (@Composable () -> Unit)? = null) {
    val missingTitle = stringResource(R.string.dogs_task_title_required)
    val invalidTime = stringResource(R.string.dogs_task_time_invalid)
    val missingRepeatDays = stringResource(R.string.dogs_task_repeat_days_required)
    var title by rememberSaveable(todo.id) { mutableStateOf(todo.title) }
    var time by rememberSaveable(todo.id) { mutableStateOf(todo.due_at) }
    var dogId by rememberSaveable(todo.id) { mutableStateOf(todo.dog_id.orEmpty()) }
    var frequency by rememberSaveable(todo.id) { mutableStateOf(todo.repeat_rule.frequency) }
    var days by rememberSaveable(todo.id) { mutableStateOf(todo.repeat_rule.weekdays) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!ui.saving) onDismiss() }, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(if (proposal) stringResource(R.string.dogs_suggest_a_change) else if (isNew) stringResource(R.string.dogs_new_task) else stringResource(R.string.dogs_edit_task)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                DogsTextField(stringResource(R.string.dogs_name), title, { title = it.take(100) }, enabled = !ui.saving,
                    fieldModifier = Modifier.testTag("todo-title"), placeholder = stringResource(R.string.dogs_e_g_evening_walk))
                DogsTextField(stringResource(R.string.dogs_time_optional), time, { time = it.take(5) }, enabled = !ui.saving,
                    fieldModifier = Modifier.testTag("todo-time"), placeholder = "19:30", helper = stringResource(R.string.dogs_leave_blank_for_no_set_time))
                Text(stringResource(R.string.dogs_repeat), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = frequency == "daily", onClick = { frequency = "daily" }, enabled = !ui.saving, label = { Text(stringResource(R.string.dogs_daily)) })
                    FilterChip(selected = frequency == "weekly", onClick = { frequency = "weekly" }, enabled = !ui.saving, label = { Text(stringResource(R.string.dogs_pick_days)) })
                }
                if (frequency == "weekly") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        weekdayNames.forEachIndexed { index, label ->
                            val day = index + 1
                            FilterChip(selected = day in days, onClick = { days = if (day in days) days - day else (days + day).sorted() },
                                enabled = !ui.saving, modifier = Modifier.testTag("todo-weekday-$day"), label = { Text(label) })
                        }
                    }
                    Text(stringResource(R.string.dogs_choose_at_least_one_day), style = MaterialTheme.typography.bodySmall)
                }
                Text(stringResource(R.string.dogs_dog), style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = dogId.isBlank(), onClick = { dogId = "" }, enabled = !ui.saving, label = { Text(stringResource(R.string.dogs_todo_change_detail_shared)) })
                    dogs.forEach { dog -> FilterChip(selected = dog.id == dogId, onClick = { dogId = dog.id }, enabled = !ui.saving, label = { Text(dog.name) }) }
                }
                extraContent?.invoke()
                Text(if (proposal) stringResource(R.string.dogs_the_current_schedule_stays_in_place_until)
                    else if (isNew) stringResource(R.string.dogs_repeats_on_selected_days_use_the_care)
                    else stringResource(R.string.dogs_changes_start_today_past_care_logs_stay), style = MaterialTheme.typography.bodySmall)
                (error ?: ui.error?.text())?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("todo-error")) }
                if (ui.saving) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.dogs_saving_to_server), style = MaterialTheme.typography.bodySmall) }
                if (!isNew && !proposal) TextLink(stringResource(R.string.dogs_delete_recurring_schedule), { confirmDelete = true }, enabled = !ui.saving, color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = { PrimaryButton(if (ui.saving) stringResource(R.string.dogs_saving) else if (proposal) stringResource(R.string.dogs_send_suggestion) else stringResource(R.string.dogs_save_task), {
            val repeat = RepeatRule(frequency, if (frequency == "daily") emptyList() else days.sorted())
            val draft = todo.copy(title = title.trim(), due_at = time.trim(), dog_id = dogId.ifBlank { null }, repeat_rule = repeat)
            error = when {
                    draft.title.isBlank() -> missingTitle
                    !validOptionalTime(draft.due_at) -> invalidTime
                    frequency == "weekly" && days.isEmpty() -> missingRepeatDays
                else -> null
            }
            if (error == null) onSave(draft)
        }, enabled = !ui.saving) }, dismissButton = { TextButton(onClick = onDismiss, enabled = !ui.saving) { Text(stringResource(R.string.dogs_cancel)) } })
    if (confirmDelete) AlertDialog(onDismissRequest = { if (!ui.saving) confirmDelete = false },
        containerColor = MaterialTheme.colorScheme.background, title = { Text(stringResource(R.string.dogs_delete_schedule)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.dogs_delete_recurring_task_confirmation, todo.title))
            ui.error?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }
            if (ui.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        } }, confirmButton = { TextButton(onClick = onDelete, enabled = !ui.saving) { Text(stringResource(R.string.dogs_confirm_schedule_deletion)) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }, enabled = !ui.saving, modifier = Modifier.testTag("cancel-todo-delete")) { Text(stringResource(R.string.dogs_cancel)) } })
}
