package com.teamdogs.dogs.group

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.localized
import com.teamdogs.dogs.AppLanguage
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

fun normalizeInviteCode(code: String) = code.uppercase(java.util.Locale.ROOT).replace(Regex("[\\s-]"), "")
data class InvitePreview(val groupId: String, val groupName: String)
data class GroupInvite(val code: String, val expiresAt: Long)
interface GroupInviteRepository {
    suspend fun manage(groupId: String, action: String, operationId: String): GroupInvite?
    suspend fun preview(code: String): InvitePreview
    suspend fun join(code: String, preview: InvitePreview, name: String, operationId: String)
}
class FirebaseGroupInviteRepository(private val functions: FirebaseFunctions = FirebaseFunctions.getInstance("asia-northeast3")) : GroupInviteRepository {
    private suspend fun call(name: String, data: Map<String, Any>): Map<*, *> =
        functions.getHttpsCallable(name).apply { setTimeout(60, java.util.concurrent.TimeUnit.SECONDS) }.call(data).awaitGroup().data as Map<*, *>
    override suspend fun manage(groupId: String, action: String, operationId: String): GroupInvite? {
        val data = call("manageGroupInvite", mapOf("groupId" to groupId, "action" to action, "operationId" to operationId))
        val code = data["code"] as? String ?: return null
        return GroupInvite(code, (data["expiresAt"] as Number).toLong())
    }
    override suspend fun preview(code: String): InvitePreview {
        val data = call("previewGroupInvite", mapOf("code" to code))
        return InvitePreview(data["groupId"] as String, data["groupName"] as String)
    }
    override suspend fun join(code: String, preview: InvitePreview, name: String, operationId: String) {
        call("joinCareGroup", mapOf("code" to code, "groupId" to preview.groupId, "name" to name, "operationId" to operationId))
    }
}
fun groupActionError(e: Exception): String = when ((e as? FirebaseFunctionsException)?.code) {
    FirebaseFunctionsException.Code.NOT_FOUND -> localized("사용할 수 없는 초대 코드예요. 그룹장에게 새 코드를 요청해 주세요.", "Invalid invite code. Ask the owner for a new one.")
    FirebaseFunctionsException.Code.PERMISSION_DENIED -> localized("현재 그룹장만 초대 코드를 관리할 수 있어요.", "Only the current owner can manage invite codes.")
    FirebaseFunctionsException.Code.FAILED_PRECONDITION -> localized("이미 다른 그룹에 소속되어 있거나 소속 확인이 필요해요. 그룹 정보를 다시 확인해 주세요.", "You may already be in a group. Check your membership.")
    FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> localized("시도가 너무 많아요. 잠시 후 다시 시도해 주세요.", "Too many attempts. Try again later.")
    FirebaseFunctionsException.Code.UNAUTHENTICATED -> localized("로그인과 이메일 인증 상태를 다시 확인해 주세요.", "Check that you’re signed in and your email is verified.")
    else -> localized("서버 응답을 확인하지 못했어요. 그룹 정보를 새로고침하거나 다시 시도해 주세요.", "No confirmation from the server. Refresh your group or try again.")
}
data class GroupInviteState(val busy: Boolean = false, val error: String? = null,
    val preview: InvitePreview? = null, val checkedCode: String = "", val invite: GroupInvite? = null)
class GroupInviteViewModel(private val repository: GroupInviteRepository) : ViewModel() {
    private val mutable = MutableStateFlow(GroupInviteState())
    val state = mutable.asStateFlow()
    private var retryAction: String? = null
    private var operationId = UUID.randomUUID().toString()
    fun clearPreview() { if (!mutable.value.busy) mutable.value = mutable.value.copy(preview = null, checkedCode = "", error = null) }
    private fun run(action: suspend () -> Unit) {
        if (mutable.value.busy) return
        mutable.value = mutable.value.copy(busy = true, error = null)
        viewModelScope.launch {
            try { withTimeout(65_000) { action() }; mutable.value = mutable.value.copy(busy = false) }
            catch (e: CancellationException) { if (e is TimeoutCancellationException) failure(e) else throw e }
            catch (e: Exception) { failure(e) }
        }
    }
    private fun failure(e: Exception) { mutable.value = mutable.value.copy(busy = false, error = groupActionError(e)) }
    fun preview(code: String) = run {
        mutable.value = mutable.value.copy(preview = null, checkedCode = "")
        val normalized = normalizeInviteCode(code)
        val result = repository.preview(normalized)
        mutable.value = mutable.value.copy(preview = result, checkedCode = normalized)
    }
    fun join(name: String, onSuccess: () -> Unit) {
        val ui = mutable.value
        val preview = ui.preview ?: return
        if (name.trim().isEmpty()) return
        run { repository.join(ui.checkedCode, preview, name.trim(), operationId); onSuccess() }
    }
    fun manage(groupId: String, action: String) {
        if (mutable.value.busy) return
        val key = "$groupId:$action"
        if (retryAction != key) { retryAction = key; operationId = UUID.randomUUID().toString() }
        run {
            // A failed mutation must not leave a possibly revoked old code available for sharing.
            mutable.value = mutable.value.copy(invite = null)
            val invite = repository.manage(groupId, action, operationId)
            mutable.value = mutable.value.copy(invite = invite)
            retryAction = null
        }
    }
}

@Composable internal fun GroupEntryScreen(onCreate: () -> Unit, onJoin: () -> Unit, onExit: () -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(24.dp))
            Text("dogs", style = MaterialTheme.typography.displaySmall)
            RailMotif(Modifier.width(220.dp))
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.dogs_care_together), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.dogs_create_a_space_for_your_family_or), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            PrimaryButton(stringResource(R.string.dogs_create_group), onCreate, Modifier.fillMaxWidth())
            SecondaryButton(stringResource(R.string.dogs_join_with_a_code), onJoin, Modifier.fillMaxWidth())
            Text(stringResource(R.string.dogs_you_can_join_one_group_at_a), style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
            TextLink(stringResource(R.string.dogs_sign_out), onExit)
        }
    }
}
@Composable internal fun JoinGroupScreen(defaultName: String, ui: GroupInviteState, onCodeChanged: () -> Unit,
    onPreview: (String) -> Unit, onJoin: (String) -> Unit, onRefresh: () -> Unit, onBack: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(defaultName.take(20)) }
    var code by rememberSaveable { mutableStateOf("") }
    BackHandler { if (!ui.busy) onBack() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        Box(Modifier.statusBarsPadding()) { BackTopBar(stringResource(R.string.dogs_join_a_family_group), onBack, enabled = !ui.busy) }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.dogs_see_the_group_s_dogs_care_history), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            DogsTextField(stringResource(R.string.dogs_display_name), name, { name = it.take(20) }, enabled = !ui.busy)
            DogsTextField(stringResource(R.string.dogs_8_character_invite_code), code, { code = normalizeInviteCode(it).take(8); onCodeChanged() }, enabled = !ui.busy,
                helper = stringResource(R.string.dogs_enter_the_code_from_the_group_owner))
            // The label must stay readable while busy (the progress bar below shows the wait), so no loading spinner here.
            PrimaryButton(stringResource(R.string.dogs_check_code), { onPreview(code) }, Modifier.fillMaxWidth(),
                enabled = !ui.busy && Regex("[A-HJ-NP-Z2-9]{8}").matches(code))
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
                trackColor = DogsTheme.colors.divider)
            ui.error?.let { message ->
                Banner(icon = DogsIcons.Info) {
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                    // Membership is watched live; this is only a way out when a failed join left it uncertain.
                    TextLink(stringResource(R.string.dogs_refresh_group), onRefresh, Modifier.offset(x = (-8).dp), enabled = !ui.busy)
                }
            }
            ui.preview?.takeIf { code == ui.checkedCode }?.let { preview ->
                FeatureCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(localized("‘${preview.groupName}’ 그룹에 참여하시겠어요?", "Join “${preview.groupName}”?"), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.dogs_you_ll_join_as_a_member_no), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        PrimaryButton(stringResource(R.string.dogs_join), { onJoin(name) }, Modifier.fillMaxWidth(), enabled = !ui.busy && name.isNotBlank())
                    }
                }
            }
        }
    }
}
@Composable internal fun GroupInviteDialog(ui: GroupInviteState, onAction: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ui.invite) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val invite = ui.invite?.takeIf { it.expiresAt > now }
    var confirmation by remember { mutableStateOf<String?>(null) }
    var copied by remember(ui.invite) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!ui.busy) onDismiss() }, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(stringResource(R.string.dogs_invite_family), style = MaterialTheme.typography.titleLarge) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.dogs_after_signing_in_your_family_can_join), style = MaterialTheme.typography.bodyMedium)
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
                trackColor = DogsTheme.colors.divider)
            ui.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (invite != null) {
                FeatureCard {
                    Text(invite.code.chunked(4).joinToString(" "), style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(4.dp))
                    val expires = Instant.ofEpochMilli(invite.expiresAt).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern(localized("M월 d일 HH:mm", "MMM d, HH:mm"), AppLanguage.locale))
                    Text(localized("${expires}까지 쓸 수 있어요", "Valid until $expires"),
                        style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(if (copied) localized("복사했어요", "Copied") else localized("코드 복사", "Copy code"), {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(localized("DOGS 초대 코드", "DOGS invite code"), invite.code)); copied = true
                    }, Modifier.weight(1f), enabled = !ui.busy)
                    PrimaryButton(stringResource(R.string.dogs_share), {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, localized("DOGS에서 함께 돌봐요! 초대 코드: ${invite.code}\n로그인 후 ‘초대 코드로 참여하기’에 입력해 주세요. 코드는 발급 후 24시간 동안 유효해요.", "Join me on DOGS! Invite code: ${invite.code}\nSign in and choose “Join with a code”. The code expires 24 hours after issue."))
                        }, localized("초대 코드 공유", "Share invite code")))
                    }, Modifier.weight(1f), enabled = !ui.busy)
                }
                Column(Modifier.offset(x = (-8).dp)) { // lines the link text up with the card above
                    TextLink(stringResource(R.string.dogs_new_code), { confirmation = "rotate" }, enabled = !ui.busy)
                    TextLink(stringResource(R.string.dogs_revoke_code), { confirmation = "revoke" }, enabled = !ui.busy, color = MaterialTheme.colorScheme.error)
                }
            } else if (!ui.busy) {
                Text(stringResource(R.string.dogs_no_active_code), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                PrimaryButton(stringResource(R.string.dogs_create_code), { onAction("issue") }, Modifier.fillMaxWidth())
                // After a failed request the code on the server is unknown; this reads it again.
                if (ui.error != null) TextLink(stringResource(R.string.dogs_check_again), { onAction("get") })
            }
        } }, confirmButton = { TextButton(onClick = onDismiss, enabled = !ui.busy) { Text(stringResource(R.string.dogs_close)) } })
    confirmation?.let { action -> AlertDialog(onDismissRequest = { confirmation = null }, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(if (action == "rotate") stringResource(R.string.dogs_create_a_new_code) else stringResource(R.string.dogs_revoke_this_code), style = MaterialTheme.typography.titleLarge) },
        text = { Text(stringResource(R.string.dogs_the_old_code_will_stop_working_current), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = { confirmation = null; onAction(action) }) { Text(stringResource(R.string.dogs_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(R.string.dogs_cancel)) } }) }
}
