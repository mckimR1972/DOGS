package com.teamdogs.dogs.group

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
    return Todo(id=id, title=this["title"] as? String ?: "이전 일정", due_at=this["due_at"] as? String ?: "",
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
        return (result.data as? Map<*, *>)?.get("status") as? String ?: error("응답을 확인하지 못했어요.")
    }
    override suspend fun resolve(groupId: String, request: ChangeRequest, approve: Boolean): String {
        val result=functions.getHttpsCallable("resolveTodoChange").call(mapOf("groupId" to groupId,
            "requestId" to request.id, "todoId" to request.todo_id, "decision" to if(approve) "approve" else "reject")).awaitGroup()
        return (result.data as? Map<*, *>)?.get("status") as? String ?: error("응답을 확인하지 못했어요.")
    }
}
data class TodoChangeState(val busy: Boolean=false, val error: String?=null, val message: String?=null)
class TodoChangeViewModel(private val repository: TodoChangeRepository): ViewModel() {
    private val mutable=MutableStateFlow(TodoChangeState())
    val state=mutable.asStateFlow()
    private var last: ChangeSubmission?=null
    fun clearMessage(){if(!mutable.value.busy)mutable.value=TodoChangeState()}
    fun propose(snapshot: GroupSnapshot, original: Todo, edited: Todo, reason: String, onSuccess:()->Unit) {
        if(mutable.value.busy)return
        val current=snapshot.todos.find{it.id==original.id}
        val error=when {
            snapshot.user.id==snapshot.group.leader_id || snapshot.members.none{it.user_id==snapshot.user.id} -> "멤버만 변경을 제안할 수 있어요. 그룹장은 직접 수정해 주세요."
            original.group_id!=snapshot.group.id || edited.id!=original.id || edited.group_id!=original.group_id || current?.changeFields()!=original.changeFields() -> "일정이 변경됐어요. 닫고 최신 일정으로 다시 제안해 주세요."
            !validTodoInput(edited) || reason.length>500 || (edited.dog_id!=null && snapshot.dogs.none{it.id==edited.dog_id}) -> "제안 내용을 확인해 주세요."
            original.changeFields()==edited.changeFields() -> "변경할 내용을 입력해 주세요."
            else -> null
        }
        if(error!=null){mutable.value=TodoChangeState(error=error);return}
        var input=ChangeSubmission(snapshot.group.id,"",original.id,original.changeFields(),edited.changeFields(),reason.trim())
        input=input.copy(requestId=last?.takeIf{it.copy(requestId="")==input}?.requestId ?: UUID.randomUUID().toString())
        last=input
        run(onSuccess){repository.propose(input);"제안을 보냈어요. 그룹장 승인 후 일정에 반영돼요."}
    }
    fun resolve(snapshot: GroupSnapshot, request: ChangeRequest, approve: Boolean, onSuccess:()->Unit) {
        if(mutable.value.busy)return
        if(snapshot.group.leader_id!=snapshot.user.id || snapshot.changes.none{it.id==request.id && it.status=="pending"}) {
            mutable.value=TodoChangeState(error="현재 그룹장만 대기 중인 제안을 처리할 수 있어요.");return
        }
        run(onSuccess){when(repository.resolve(snapshot.group.id,request,approve)) {
            "approved" -> "승인했어요. 일정에 반영됐어요."
            "rejected" -> "거절했어요. 일정은 유지돼요."
            else -> "일정이나 그룹 정보가 변경되어 적용하지 않았어요. 처리 결과를 확인해 주세요."
        }}
    }
    private fun run(onSuccess:()->Unit, action:suspend()->String) {
        mutable.value=TodoChangeState(busy=true)
        viewModelScope.launch {
            try {mutable.value=TodoChangeState(message=action());onSuccess()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){mutable.value=TodoChangeState(error=if(e is FirebaseFunctionsException && e.code in listOf(
                FirebaseFunctionsException.Code.PERMISSION_DENIED,FirebaseFunctionsException.Code.FAILED_PRECONDITION,
                FirebaseFunctionsException.Code.INVALID_ARGUMENT,FirebaseFunctionsException.Code.NOT_FOUND,
                FirebaseFunctionsException.Code.ALREADY_EXISTS,FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED))
                e.message ?: "요청을 다시 확인해 주세요." else "처리를 확인하지 못했어요. 연결을 확인한 뒤 다시 시도해 주세요.")}
        }
    }
}
internal fun ChangeRequest.statusLabel()=when(status){"pending"->"검토 대기";"approved"->"승인됨";"rejected"->"거절됨";"conflict"->"적용 불가";else->"처리 완료"}
@Composable internal fun TodoChangeInbox(snapshot: GroupSnapshot, ui: TodoChangeState, onSelect:(ChangeRequest)->Unit, onDismiss:()->Unit) {
    val leader=snapshot.group.leader_id==snapshot.user.id
    val requests=snapshot.changes.filter{leader || it.proposer_id==snapshot.user.id}
        .sortedWith(compareBy<ChangeRequest>{it.status!="pending"}.thenByDescending{it.created_at})
    AlertDialog(onDismissRequest={if(!ui.busy)onDismiss()},containerColor=MaterialTheme.colorScheme.background,
        title={Text(if(leader)"변경 제안 검토" else "내 변경 제안")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                ui.message?.let{Text(it,color=MaterialTheme.colorScheme.primary)}
                ui.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
                if(requests.isEmpty())Text("아직 변경 제안이 없어요.")
                requests.forEach{request->
                    ListDivider()
                    Text(request.base.changeTodo().title,style=MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Text("${snapshot.memberName(request.proposer_id)}님의 제안",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                        Text(request.statusLabel(),style=MaterialTheme.typography.bodySmall,color=com.teamdogs.dogs.ui.theme.DogsTheme.colors.textTertiary)
                    }
                    TextLink("내용 보기",{onSelect(request)},Modifier.testTag("change-${request.id}"),enabled=!ui.busy)
                }
            }
        },confirmButton={TextButton(onClick=onDismiss,enabled=!ui.busy){Text("닫기")}})
}
@Composable internal fun TodoChangeDetail(snapshot:GroupSnapshot, request:ChangeRequest, ui:TodoChangeState,
    onResolve:(Boolean)->Unit,onDismiss:()->Unit,canRespond:Boolean=true) {
    var decision by remember(request.id){mutableStateOf<Boolean?>(null)}
    val leader=snapshot.group.leader_id==snapshot.user.id
    fun description(fields:Map<String,Any?>):String {
        val todo=fields.changeTodo()
        val dog=if(todo.dog_id==null)"그룹 공통" else snapshot.dogs.find{it.id==todo.dog_id}?.name ?: "이전 반려견"
        return "${todo.title}\n${todo.scheduleText()}, $dog" + if(todo.note.isBlank())"" else "\n${todo.note}"
    }
    AlertDialog(onDismissRequest={if(!ui.busy)onDismiss()},containerColor=MaterialTheme.colorScheme.background,
        title={Text("변경 제안")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Text(request.statusLabel(),Modifier.testTag("change-status"),style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                Text("제안자: ${snapshot.memberName(request.proposer_id)}",style=MaterialTheme.typography.bodySmall)
                Text("변경 전",style=MaterialTheme.typography.titleSmall);Text(description(request.base))
                ListDivider();Text("제안 내용",style=MaterialTheme.typography.titleSmall);Text(description(request.payload))
                if(request.reason.isNotBlank()){Text("제안 이유",style=MaterialTheme.typography.titleSmall);Text(request.reason)}
                if(request.resolution.isNotBlank())Text(request.resolution,color=MaterialTheme.colorScheme.error)
                request.resolved_by?.let{Text("처리자: ${snapshot.memberName(it)}",style=MaterialTheme.typography.bodySmall)}
                if(request.status=="pending")Text("승인 전에는 일정이 바뀌지 않아요. 기존 돌봄 기록은 유지돼요.",style=MaterialTheme.typography.bodySmall)
                ui.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
                if(ui.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },confirmButton={if(leader && request.status=="pending")PrimaryButton("승인",{decision=true},enabled=!ui.busy && canRespond)
            else TextButton(onClick=onDismiss,enabled=!ui.busy){Text("닫기")}},
        dismissButton={Row{
            if(leader && request.status=="pending")TextButton(onClick={decision=false},enabled=!ui.busy && canRespond){Text("거절")}
            if(leader && request.status=="pending")TextButton(onClick=onDismiss,enabled=!ui.busy){Text("닫기")}
        }})
    decision?.takeIf{request.status=="pending"}?.let{approve->
        AlertDialog(onDismissRequest={if(!ui.busy)decision=null},containerColor=MaterialTheme.colorScheme.background,
            title={Text(if(approve)"이 제안을 승인할까요?" else "이 제안을 거절할까요?")},
            text={Column{Text(if(approve)"제안 내용을 일정에 반영해요. 다른 수정이 있었다면 적용하지 않아요." else "기존 일정을 유지하고 제안자에게 거절 결과를 표시해요.");ui.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}}},
            confirmButton={TextButton(onClick={onResolve(approve)},enabled=!ui.busy && canRespond,modifier=Modifier.testTag("confirm-change")){Text(if(ui.busy)"처리 중…" else "확인")}},
            dismissButton={TextButton(onClick={decision=null},enabled=!ui.busy){Text("취소")}})
    }
}
