package com.teamdogs.dogs.group

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.localized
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
            FirebaseFunctionsException.Code.FAILED_PRECONDITION -> localized("구성원이 변경됐거나 먼저 그룹장 위임이 필요해요. 그룹 정보를 다시 확인해 주세요.", "Membership changed or you need to transfer ownership first. Check the group details.")
            FirebaseFunctionsException.Code.PERMISSION_DENIED -> localized("현재 그룹 소속이나 그룹장 권한이 변경됐어요. 그룹 정보를 다시 확인해 주세요.", "Your membership or role changed. Check the group details.")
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
        title = { Text(stringResource(R.string.dogs_manage_group), style = MaterialTheme.typography.titleLarge) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(snapshot.group.name, style = MaterialTheme.typography.titleMedium)
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
                trackColor = DogsTheme.colors.divider)
            ui.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                // Membership is watched live; this is only a way out when a failed change left it uncertain.
                TextLink(stringResource(R.string.dogs_refresh_group), onRefresh, enabled = !ui.busy)
            }
            if (isLeader && others.isNotEmpty()) {
                ListDivider()
                Text(stringResource(R.string.dogs_transfer_ownership_198), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.dogs_you_ll_become_a_member_the_current), style = MaterialTheme.typography.bodyMedium, color = quiet)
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
                PrimaryButton(stringResource(R.string.dogs_transfer_to_selected_member), { confirm = "transfer" }, Modifier.fillMaxWidth(),
                    enabled = !ui.busy && others.any { it.user_id == selected })
                Text(stringResource(R.string.dogs_transfer_ownership_to_another_member_before_leaving), style = MaterialTheme.typography.bodySmall,
                    color = DogsTheme.colors.textTertiary)
            }
            ListDivider()
            Text(if (lastLeader) stringResource(R.string.dogs_you_re_the_last_member_leaving_closes)
                else stringResource(R.string.dogs_shared_photos_and_care_logs_stay_in),
                style = MaterialTheme.typography.bodyMedium, color = quiet)
            SecondaryButton(stringResource(R.string.dogs_leave_group), { confirm = "leave" }, Modifier.fillMaxWidth(), enabled = !ui.busy && (!isLeader || lastLeader),
                contentColor = MaterialTheme.colorScheme.error)
        } }, confirmButton = { TextButton(onClick = onDismiss, enabled = !ui.busy) { Text(stringResource(R.string.dogs_close)) } })
    confirm?.let { action ->
        AlertDialog(onDismissRequest = { if (!ui.busy) confirm = null }, containerColor = MaterialTheme.colorScheme.background,
            title = { Text(if (action == "transfer") stringResource(R.string.dogs_transfer_ownership) else stringResource(R.string.dogs_leave_this_group), style = MaterialTheme.typography.titleLarge) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (action == "transfer") localized("${selected?.let(snapshot::memberName)}님이 그룹장이 되고 나는 일반 멤버가 돼요. 기존 초대 코드는 사용할 수 없게 돼요.", "${selected?.let(snapshot::memberName)} will become the owner. You’ll become a member and the invite code will expire.")
                    else if (lastLeader) stringResource(R.string.dogs_when_the_last_member_leaves_the_group)
                    else stringResource(R.string.dogs_you_ll_lose_access_to_group_photos), style = MaterialTheme.typography.bodyMedium)
                ui.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
                    trackColor = DogsTheme.colors.divider)
            } },
            confirmButton = { TextButton(onClick = { onChange(action, if (action == "transfer") selected else null, action == "leave" && lastLeader) }, enabled = !ui.busy) {
                Text(if (action == "transfer") stringResource(R.string.dogs_transfer) else stringResource(R.string.dogs_leave),
                    color = if (action == "leave" && !ui.busy) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified)
            } }, dismissButton = { TextButton(onClick = { confirm = null }, enabled = !ui.busy) { Text(stringResource(R.string.dogs_cancel)) } })
    }
}
