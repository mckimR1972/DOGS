package com.teamdogs.dogs.group

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

interface GroupMembershipRepository {
    suspend fun change(groupId: String, action: String, targetUid: String?, closeIfLast: Boolean, operationId: String)
}
class FirebaseGroupMembershipRepository(private val functions: FirebaseFunctions = FirebaseFunctions.getInstance("asia-northeast3")) : GroupMembershipRepository {
    override suspend fun change(groupId: String, action: String, targetUid: String?, closeIfLast: Boolean, operationId: String) {
        functions.getHttpsCallable("changeGroupMembership").apply { setTimeout(60, java.util.concurrent.TimeUnit.SECONDS) }
            .call(mapOf("groupId" to groupId, "action" to action, "targetUid" to targetUid,
                "closeIfLast" to closeIfLast, "operationId" to operationId)).awaitGroup()
    }
}
data class GroupManagementState(val busy: Boolean = false, val error: String? = null)
class GroupManagementViewModel(private val repository: GroupMembershipRepository) : ViewModel() {
    private val mutable = MutableStateFlow(GroupManagementState())
    val state = mutable.asStateFlow()
    private var key = ""
    private var operationId = ""
    fun change(groupId: String, action: String, targetUid: String?, closeIfLast: Boolean, onSuccess: () -> Unit) {
        if (mutable.value.busy) return
        val next = "$groupId:$action:$targetUid:$closeIfLast"
        if (key != next) { key = next; operationId = UUID.randomUUID().toString() }
        mutable.value = GroupManagementState(busy = true)
        viewModelScope.launch {
            try {
                withTimeout(65_000) { repository.change(groupId, action, targetUid, closeIfLast, operationId) }
                key = ""; mutable.value = GroupManagementState(); onSuccess()
            } catch (e: CancellationException) { if (e is TimeoutCancellationException) failed(e) else throw e }
            catch (e: Exception) { failed(e) }
        }
    }
    private fun failed(e: Exception) {
        val message = when ((e as? FirebaseFunctionsException)?.code) {
            FirebaseFunctionsException.Code.FAILED_PRECONDITION -> "구성원이 변경됐거나 먼저 그룹장 위임이 필요해요. 그룹 정보를 다시 확인해 주세요."
            FirebaseFunctionsException.Code.PERMISSION_DENIED -> "현재 그룹 소속이나 그룹장 권한이 변경됐어요. 그룹 정보를 다시 확인해 주세요."
            else -> groupActionError(e)
        }
        mutable.value = GroupManagementState(error = message)
    }
}
@Composable internal fun GroupManagementDialog(snapshot: GroupSnapshot, ui: GroupManagementState,
    onChange: (String, String?, Boolean) -> Unit, onRefresh: () -> Unit, onDismiss: () -> Unit) {
    val isLeader = snapshot.group.leader_id == snapshot.user.id
    val others = snapshot.members.filter { it.user_id != snapshot.user.id }
    val lastLeader = isLeader && others.isEmpty()
    var selected by remember(snapshot.group.id) { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { if (!ui.busy) onDismiss() }, title = { Text("그룹 관리") },
        containerColor = MaterialTheme.colorScheme.surface,
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(snapshot.group.name, style = MaterialTheme.typography.titleMedium)
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (isLeader && others.isNotEmpty()) {
                Text("그룹장 위임", style = MaterialTheme.typography.titleSmall)
                Text("위임 후에는 일반 멤버가 돼요. 기존 초대 코드는 취소돼요.")
                others.forEach { member ->
                    Row { RadioButton(selected = selected == member.user_id, onClick = { selected = member.user_id }, enabled = !ui.busy)
                        TextButton(onClick = { selected = member.user_id }, enabled = !ui.busy) { Text(snapshot.memberName(member.user_id)) } }
                }
                Button(onClick = { confirm = "transfer" }, enabled = !ui.busy && others.any { it.user_id == selected }) { Text("선택한 가족에게 위임") }
                Text("탈퇴하려면 먼저 다른 멤버에게 그룹장을 위임해 주세요.")
            }
            if (lastLeader) Text("현재 그룹의 마지막 멤버예요. 탈퇴하면 그룹이 종료되고, 그룹의 사진과 돌봄 기록을 앱에서 다시 볼 수 없어요.")
            else Text("탈퇴해도 가족과 공유한 사진·돌봄 기록은 그룹에 남아요. 다시 참여하려면 새 초대 절차가 필요해요.")
            OutlinedButton(onClick = { confirm = "leave" }, enabled = !ui.busy && (!isLeader || lastLeader)) {
                Text("그룹 탈퇴")
            }
            TextButton(onClick = onRefresh, enabled = !ui.busy) { Text("그룹 정보 다시 확인") }
        } }, confirmButton = { TextButton(onClick = onDismiss, enabled = !ui.busy) { Text("닫기") } })
    confirm?.let { action ->
        AlertDialog(onDismissRequest = { if (!ui.busy) confirm = null },
            title = { Text(if (action == "transfer") "그룹장을 위임할까요?" else "그룹에서 탈퇴할까요?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (action == "transfer") "${selected?.let(snapshot::memberName)}님이 그룹장이 되고 나는 일반 멤버가 돼요. 기존 초대 코드는 사용할 수 없게 돼요."
                    else if (lastLeader) "마지막 멤버가 탈퇴하면 그룹이 종료돼요. 이후 이 그룹의 사진과 돌봄 기록을 앱에서 다시 볼 수 없어요."
                    else "탈퇴하면 그룹의 사진과 돌봄 기록을 볼 수 없어요. 내가 올린 자료는 그룹에 남아요.")
                ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            } },
            confirmButton = { TextButton(onClick = { onChange(action, if (action == "transfer") selected else null, action == "leave" && lastLeader) }, enabled = !ui.busy) {
                Text(if (action == "transfer") "위임하기" else "탈퇴하기")
            } }, dismissButton = { TextButton(onClick = { confirm = null }, enabled = !ui.busy) { Text("취소") } })
    }
}
