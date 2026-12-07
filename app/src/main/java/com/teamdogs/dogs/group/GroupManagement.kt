package com.teamdogs.dogs.group

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.teamdogs.dogs.ui.components.*
import com.teamdogs.dogs.ui.theme.DogsTheme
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
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    AlertDialog(onDismissRequest = { if (!ui.busy) onDismiss() }, containerColor = MaterialTheme.colorScheme.background,
        title = { Text("그룹 관리", style = MaterialTheme.typography.titleLarge) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(snapshot.group.name, style = MaterialTheme.typography.titleMedium)
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
                trackColor = DogsTheme.colors.divider)
            ui.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                // Membership is watched live; this is only a way out when a failed change left it uncertain.
                TextLink("그룹 정보 다시 확인", onRefresh, enabled = !ui.busy)
            }
            if (isLeader && others.isNotEmpty()) {
                ListDivider()
                Text("그룹장 위임", style = MaterialTheme.typography.titleSmall)
                Text("위임 후에는 일반 멤버가 돼요. 기존 초대 코드는 취소돼요.", style = MaterialTheme.typography.bodyMedium, color = quiet)
                Column {
                    others.forEach { member ->
                        val chosen = selected == member.user_id
                        // The whole row is one radio option: the name is part of the 48dp touch target.
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium)
                            .selectable(chosen, enabled = !ui.busy, role = Role.RadioButton) { selected = member.user_id },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RadioButton(selected = chosen, onClick = null, enabled = !ui.busy)
                            Text(snapshot.memberName(member.user_id), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                PrimaryButton("선택한 가족에게 위임", { confirm = "transfer" }, Modifier.fillMaxWidth(),
                    enabled = !ui.busy && others.any { it.user_id == selected })
                Text("탈퇴하려면 먼저 다른 멤버에게 그룹장을 위임해 주세요.", style = MaterialTheme.typography.bodySmall,
                    color = DogsTheme.colors.textTertiary)
            }
            ListDivider()
            Text(if (lastLeader) "현재 그룹의 마지막 멤버예요. 탈퇴하면 그룹이 종료되고, 그룹의 사진과 돌봄 기록을 앱에서 다시 볼 수 없어요."
                else "탈퇴해도 가족과 공유한 사진·돌봄 기록은 그룹에 남아요. 다시 참여하려면 새 초대 절차가 필요해요.",
                style = MaterialTheme.typography.bodyMedium, color = quiet)
            SecondaryButton("그룹 탈퇴", { confirm = "leave" }, Modifier.fillMaxWidth(), enabled = !ui.busy && (!isLeader || lastLeader),
                contentColor = MaterialTheme.colorScheme.error)
        } }, confirmButton = { TextButton(onClick = onDismiss, enabled = !ui.busy) { Text("닫기") } })
    confirm?.let { action ->
        AlertDialog(onDismissRequest = { if (!ui.busy) confirm = null }, containerColor = MaterialTheme.colorScheme.background,
            title = { Text(if (action == "transfer") "그룹장을 위임할까요?" else "그룹에서 탈퇴할까요?", style = MaterialTheme.typography.titleLarge) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (action == "transfer") "${selected?.let(snapshot::memberName)}님이 그룹장이 되고 나는 일반 멤버가 돼요. 기존 초대 코드는 사용할 수 없게 돼요."
                    else if (lastLeader) "마지막 멤버가 탈퇴하면 그룹이 종료돼요. 이후 이 그룹의 사진과 돌봄 기록을 앱에서 다시 볼 수 없어요."
                    else "탈퇴하면 그룹의 사진과 돌봄 기록을 볼 수 없어요. 내가 올린 자료는 그룹에 남아요.", style = MaterialTheme.typography.bodyMedium)
                ui.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
                    trackColor = DogsTheme.colors.divider)
            } },
            confirmButton = { TextButton(onClick = { onChange(action, if (action == "transfer") selected else null, action == "leave" && lastLeader) }, enabled = !ui.busy) {
                Text(if (action == "transfer") "위임하기" else "탈퇴하기",
                    color = if (action == "leave" && !ui.busy) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified)
            } }, dismissButton = { TextButton(onClick = { confirm = null }, enabled = !ui.busy) { Text("취소") } })
    }
}
