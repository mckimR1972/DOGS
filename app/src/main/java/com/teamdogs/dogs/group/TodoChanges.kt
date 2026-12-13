package com.teamdogs.dogs.group

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.LocalizedMessage
import com.teamdogs.dogs.localized
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.teamdogs.dogs.ui.components.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

fun Todo.changeFields(): Map<String, Any?> = mapOf("title" to title, "due_at" to due_at, "dog_id" to dog_id,
    "note" to note, "repeat_rule" to mapOf("frequency" to repeat_rule.frequency, "weekdays" to repeat_rule.weekdays.sorted().map { it.toLong() }))
internal fun Map<String, Any?>.changeTodo(id: String = ""): Todo {
    val repeat = this["repeat_rule"] as? Map<*, *>
    return Todo(id=id, title=this["title"] as? String ?: localized("이전 일정", "Previous schedule"), due_at=this["due_at"] as? String ?: "",
        dog_id=this["dog_id"] as? String, note=this["note"] as? String ?: "",
        repeat_rule=RepeatRule(repeat?.get("frequency") as? String ?: "daily",
            (repeat?.get("weekdays") as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }.orEmpty()))
}
data class ChangeSubmission(val groupId: String, val requestId: String, val todoId: String,
    val base: Map<String, Any?>, val payload: Map<String, Any?>, val reason: String)
interface TodoChangeRepository {
    suspend fun propose(request: ChangeSubmission): String
    suspend fun resolve(groupId: String, request: ChangeRequest, approve: Boolean): String
}
class FirebaseTodoChangeRepository(private val functions: FirebaseFunctions = FirebaseFunctions.getInstance("asia-northeast3")) : TodoChangeRepository {
    override suspend fun propose(request: ChangeSubmission): String {
        val result=functions.getHttpsCallable("proposeTodoChange").call(mapOf("groupId" to request.groupId,
            "requestId" to request.requestId, "todoId" to request.todoId, "base" to request.base,
            "payload" to request.payload, "reason" to request.reason)).awaitGroup()
        return (result.data as? Map<*, *>)?.get("status") as? String ?: error(localized("응답을 확인하지 못했어요.", "Could not confirm the response."))
    }
    override suspend fun resolve(groupId: String, request: ChangeRequest, approve: Boolean): String {
        val result=functions.getHttpsCallable("resolveTodoChange").call(mapOf("groupId" to groupId,
            "requestId" to request.id, "todoId" to request.todo_id, "decision" to if(approve) "approve" else "reject")).awaitGroup()
        return (result.data as? Map<*, *>)?.get("status") as? String ?: error(localized("응답을 확인하지 못했어요.", "Could not confirm the response."))
    }
}
data class TodoChangeState(val busy: Boolean=false, val error: LocalizedMessage?=null, val message: LocalizedMessage?=null)
class TodoChangeViewModel(private val repository: TodoChangeRepository): ViewModel() {
    private val mutable=MutableStateFlow(TodoChangeState())
    val state=mutable.asStateFlow()
    private var last: ChangeSubmission?=null
    fun clearMessage(){if(!mutable.value.busy)mutable.value=TodoChangeState()}
    fun propose(snapshot: GroupSnapshot, original: Todo, edited: Todo, reason: String, onSuccess:()->Unit) {
        if(mutable.value.busy)return
        val current=snapshot.todos.find{it.id==original.id}
        val error=when {
            snapshot.user.id==snapshot.group.leader_id || snapshot.members.none{it.user_id==snapshot.user.id} -> LocalizedMessage("멤버만 변경을 제안할 수 있어요. 그룹장은 직접 수정해 주세요.", "Members can suggest changes. Owners can edit directly.")
            original.group_id!=snapshot.group.id || edited.id!=original.id || edited.group_id!=original.group_id || current?.changeFields()!=original.changeFields() -> LocalizedMessage("일정이 변경됐어요. 닫고 최신 일정으로 다시 제안해 주세요.", "The schedule changed. Close this window and use the latest schedule.")
            !validTodoInput(edited) || reason.length>500 || (edited.dog_id!=null && snapshot.dogs.none{it.id==edited.dog_id}) -> LocalizedMessage("제안 내용을 확인해 주세요.", "Review your suggestion.")
            original.changeFields()==edited.changeFields() -> LocalizedMessage("변경할 내용을 입력해 주세요.", "Enter a change.")
            else -> null
        }
        if(error!=null){mutable.value=TodoChangeState(error=error);return}
        var input=ChangeSubmission(snapshot.group.id,"",original.id,original.changeFields(),edited.changeFields(),reason.trim())
        input=input.copy(requestId=last?.takeIf{it.copy(requestId="")==input}?.requestId ?: UUID.randomUUID().toString())
        last=input
        run(onSuccess){repository.propose(input);LocalizedMessage("제안을 보냈어요. 그룹장 승인 후 일정에 반영돼요.", "Suggestion sent. The owner needs to approve it first.")}
    }
    fun resolve(snapshot: GroupSnapshot, request: ChangeRequest, approve: Boolean, onSuccess:()->Unit) {
        if(mutable.value.busy)return
        if(snapshot.group.leader_id!=snapshot.user.id || snapshot.changes.none{it.id==request.id && it.status=="pending"}) {
            mutable.value=TodoChangeState(error=LocalizedMessage("현재 그룹장만 대기 중인 제안을 처리할 수 있어요.", "Only the current owner can review pending changes."));return
        }
        run(onSuccess){when(repository.resolve(snapshot.group.id,request,approve)) {
            "approved" -> LocalizedMessage("승인했어요. 일정에 반영됐어요.", "Approved. Schedule updated.")
            "rejected" -> LocalizedMessage("거절했어요. 일정은 유지돼요.", "Declined. Schedule unchanged.")
            else -> LocalizedMessage("일정이나 그룹 정보가 변경되어 적용하지 않았어요. 처리 결과를 확인해 주세요.", "The schedule or group changed. Check the result.")
        }}
    }
    private fun run(onSuccess:()->Unit, action:suspend()->LocalizedMessage) {
        mutable.value=TodoChangeState(busy=true)
        viewModelScope.launch {
            try {mutable.value=TodoChangeState(message=action());onSuccess()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){mutable.value=TodoChangeState(error=if(e is FirebaseFunctionsException && e.code in listOf(
                FirebaseFunctionsException.Code.PERMISSION_DENIED,FirebaseFunctionsException.Code.FAILED_PRECONDITION,
                FirebaseFunctionsException.Code.INVALID_ARGUMENT,FirebaseFunctionsException.Code.NOT_FOUND,
                FirebaseFunctionsException.Code.ALREADY_EXISTS,FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED))
                e.message?.let(::serverMessage) ?: LocalizedMessage("요청을 다시 확인해 주세요.", "Check the request again.") else LocalizedMessage("처리를 확인하지 못했어요. 연결을 확인한 뒤 다시 시도해 주세요.", "Could not confirm the result. Check your connection and try again."))}
        }
    }
}
internal fun ChangeRequest.statusLabel()=when(status){"pending"->localized("검토 대기", "Pending");"approved"->localized("승인됨", "Approved");"rejected"->localized("거절됨", "Declined");"conflict"->localized("적용 불가", "Conflict");else->localized("처리 완료", "Reviewed")}
@Composable internal fun TodoChangeInbox(snapshot: GroupSnapshot, ui: TodoChangeState, onSelect:(ChangeRequest)->Unit, onDismiss:()->Unit) {
    val leader=snapshot.group.leader_id==snapshot.user.id
    val requests=snapshot.changes.filter{leader || it.proposer_id==snapshot.user.id}
        .sortedWith(compareBy<ChangeRequest>{it.status!="pending"}.thenByDescending{it.created_at})
    AlertDialog(onDismissRequest={if(!ui.busy)onDismiss()},containerColor=MaterialTheme.colorScheme.background,
        title={Text(if(leader)stringResource(R.string.dogs_review_changes) else stringResource(R.string.dogs_my_suggestions))},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                ui.message?.let{Text(it.text(),color=MaterialTheme.colorScheme.primary)}
                ui.error?.let{Text(it.text(),color=MaterialTheme.colorScheme.error)}
                if(requests.isEmpty())Text(stringResource(R.string.dogs_no_suggestions_yet))
                requests.forEach{request->
                    ListDivider()
                    Text(request.base.changeTodo().title,style=MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Text(stringResource(R.string.dogs_todo_change_inbox_from, snapshot.memberName(request.proposer_id)),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                        Text(request.statusLabel(),style=MaterialTheme.typography.bodySmall,color=com.teamdogs.dogs.ui.theme.DogsTheme.colors.textTertiary)
                    }
                    TextLink(stringResource(R.string.dogs_details),{onSelect(request)},Modifier.testTag("change-${request.id}"),enabled=!ui.busy)
                }
            }
        },confirmButton={TextButton(onClick=onDismiss,enabled=!ui.busy){Text(stringResource(R.string.dogs_close))}})
}
@Composable internal fun TodoChangeDetail(snapshot:GroupSnapshot, request:ChangeRequest, ui:TodoChangeState,
    onResolve:(Boolean)->Unit,onDismiss:()->Unit,canRespond:Boolean=true) {
    var decision by remember(request.id){mutableStateOf<Boolean?>(null)}
    val leader=snapshot.group.leader_id==snapshot.user.id
    val shared = stringResource(R.string.dogs_todo_change_detail_shared)
    val formerDog = stringResource(R.string.dogs_former_dog)
    fun description(fields:Map<String,Any?>):String {
        val todo=fields.changeTodo()
        val dog=if(todo.dog_id==null)shared else snapshot.dogs.find{it.id==todo.dog_id}?.name ?: formerDog
        return "${todo.title}\n${todo.scheduleText()}, $dog" + if(todo.note.isBlank())"" else "\n${todo.note}"
    }
    AlertDialog(onDismissRequest={if(!ui.busy)onDismiss()},containerColor=MaterialTheme.colorScheme.background,
        title={Text(stringResource(R.string.dogs_suggestions))},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Text(request.statusLabel(),Modifier.testTag("change-status"),style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.dogs_suggested_by, snapshot.memberName(request.proposer_id)),style=MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.dogs_before),style=MaterialTheme.typography.titleSmall);Text(description(request.base))
                ListDivider();Text(stringResource(R.string.dogs_suggested_change),style=MaterialTheme.typography.titleSmall);Text(description(request.payload))
                if(request.reason.isNotBlank()){Text(stringResource(R.string.dogs_reason),style=MaterialTheme.typography.titleSmall);Text(request.reason)}
                if(request.resolution.isNotBlank())Text(systemMessage(request.resolution),color=MaterialTheme.colorScheme.error)
                request.resolved_by?.let{Text(stringResource(R.string.dogs_reviewed_by, snapshot.memberName(it)),style=MaterialTheme.typography.bodySmall)}
                if(request.status=="pending")Text(stringResource(R.string.dogs_the_schedule_stays_the_same_until_approval),style=MaterialTheme.typography.bodySmall)
                ui.error?.let{Text(it.text(),color=MaterialTheme.colorScheme.error)}
                if(ui.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },confirmButton={if(leader && request.status=="pending")PrimaryButton(stringResource(R.string.dogs_approve),{decision=true},enabled=!ui.busy && canRespond)
            else TextButton(onClick=onDismiss,enabled=!ui.busy){Text(stringResource(R.string.dogs_close))}},
        dismissButton={Row{
            if(leader && request.status=="pending")TextButton(onClick={decision=false},enabled=!ui.busy && canRespond){Text(stringResource(R.string.dogs_decline_suggestion))}
            if(leader && request.status=="pending")TextButton(onClick=onDismiss,enabled=!ui.busy){Text(stringResource(R.string.dogs_close))}
        }})
    decision?.takeIf{request.status=="pending"}?.let{approve->
        AlertDialog(onDismissRequest={if(!ui.busy)decision=null},containerColor=MaterialTheme.colorScheme.background,
            title={Text(if(approve)stringResource(R.string.dogs_approve_this_change) else stringResource(R.string.dogs_decline_this_change))},
            text={Column{Text(if(approve)stringResource(R.string.dogs_this_updates_the_schedule_unless_someone_has) else stringResource(R.string.dogs_the_schedule_stays_the_same_the_sender));ui.error?.let{Text(it.text(),color=MaterialTheme.colorScheme.error)}}},
            confirmButton={TextButton(onClick={onResolve(approve)},enabled=!ui.busy && canRespond,modifier=Modifier.testTag("confirm-change")){Text(if(ui.busy)stringResource(R.string.dogs_processing) else stringResource(R.string.dogs_confirm))}},
            dismissButton={TextButton(onClick={decision=null},enabled=!ui.busy){Text(stringResource(R.string.dogs_cancel))}})
    }
}
