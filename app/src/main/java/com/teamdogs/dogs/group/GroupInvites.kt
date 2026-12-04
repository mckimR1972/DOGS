package com.teamdogs.dogs.group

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
    FirebaseFunctionsException.Code.NOT_FOUND -> "사용할 수 없는 초대 코드예요. 그룹장에게 새 코드를 요청해 주세요."
    FirebaseFunctionsException.Code.PERMISSION_DENIED -> "현재 그룹장만 초대 코드를 관리할 수 있어요."
    FirebaseFunctionsException.Code.FAILED_PRECONDITION -> "이미 다른 그룹에 소속되어 있거나 소속 확인이 필요해요. 그룹 정보를 다시 확인해 주세요."
    FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> "시도가 너무 많아요. 잠시 후 다시 시도해 주세요."
    FirebaseFunctionsException.Code.UNAUTHENTICATED -> "로그인과 이메일 인증 상태를 다시 확인해 주세요."
    else -> "서버 응답을 확인하지 못했어요. 그룹 정보를 새로고침하거나 다시 시도해 주세요."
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

@Composable internal fun GroupEntryScreen(onCreate: () -> Unit, onJoin: () -> Unit, onRefresh: () -> Unit, onExit: () -> Unit) {
    Scaffold { padding -> Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Spacer(Modifier.height(40.dp))
        Text("함께 돌보는 시작", style = MaterialTheme.typography.headlineMedium)
        Text("우리 가족의 공간을 만들거나, 초대받은 그룹에 참여해 주세요.")
        Button(onClick = onCreate, modifier = Modifier.fillMaxWidth()) { Text("새 그룹 만들기") }
        OutlinedButton(onClick = onJoin, modifier = Modifier.fillMaxWidth()) { Text("초대 코드로 참여하기") }
        Text("한 사람은 하나의 그룹에 참여할 수 있어요.", style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onRefresh) { Text("그룹 정보 다시 확인") }
        TextButton(onClick = onExit) { Text("로그아웃") }
    } }
}
@Composable internal fun JoinGroupScreen(defaultName: String, ui: GroupInviteState, onCodeChanged: () -> Unit,
    onPreview: (String) -> Unit, onJoin: (String) -> Unit, onRefresh: () -> Unit, onBack: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(defaultName.take(20)) }
    var code by rememberSaveable { mutableStateOf("") }
    BackHandler { if (!ui.busy) onBack() }
    Scaffold { padding -> Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(onClick = onBack, enabled = !ui.busy) { Text("뒤로") }
        Text("가족 그룹에 참여하기", style = MaterialTheme.typography.headlineSmall)
        Text("초대받은 그룹의 반려견, 돌봄 기록과 사진을 함께 볼 수 있어요.")
        OutlinedTextField(name, { name = it.take(20) }, label = { Text("가족에게 표시할 이름") }, singleLine = true, enabled = !ui.busy, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(code, { code = normalizeInviteCode(it).take(8); onCodeChanged() }, label = { Text("초대 코드 8자리") },
            singleLine = true, enabled = !ui.busy, modifier = Modifier.fillMaxWidth())
        Button(onClick = { onPreview(code) }, enabled = !ui.busy && Regex("[A-HJ-NP-Z2-9]{8}").matches(code), modifier = Modifier.fillMaxWidth()) { Text("코드 확인") }
        if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        ui.preview?.takeIf { code == ui.checkedCode }?.let { preview ->
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("‘${preview.groupName}’ 그룹에 참여하시겠어요?", style = MaterialTheme.typography.titleMedium)
                Text("참여하면 일반 멤버가 돼요. 반려견을 다시 등록할 필요는 없어요.")
                Button(onClick = { onJoin(name) }, enabled = !ui.busy && name.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("참여하기") }
            } }
        }
        TextButton(onClick = onRefresh, enabled = !ui.busy) { Text("그룹 정보 다시 확인") }
    } }
}
@Composable internal fun GroupInviteDialog(ui: GroupInviteState, onAction: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ui.invite) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val invite = ui.invite?.takeIf { it.expiresAt > now }
    var confirmation by remember { mutableStateOf<String?>(null) }
    var copied by remember(ui.invite) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!ui.busy) onDismiss() }, title = { Text("가족 초대") },
        containerColor = MaterialTheme.colorScheme.surface,
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("코드를 받은 가족은 로그인 후 우리 그룹에 참여할 수 있어요.")
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (invite != null) {
                Text(invite.code.chunked(4).joinToString(" "), style = MaterialTheme.typography.headlineMedium)
                Text("${Instant.ofEpochMilli(invite.expiresAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM/dd HH:mm"))}까지 사용 가능")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !ui.busy, onClick = {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("DOGS 초대 코드", invite.code)); copied = true
                    }) { Text(if (copied) "복사했어요" else "코드 복사") }
                    Button(enabled = !ui.busy, onClick = {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "DOGS에서 함께 돌봐요! 초대 코드: ${invite.code}\n로그인 후 ‘초대 코드로 참여하기’에 입력해 주세요. 코드는 발급 후 24시간 동안 유효해요.")
                        }, "초대 코드 공유"))
                    }) { Text("공유") }
                }
                TextButton(onClick = { confirmation = "rotate" }, enabled = !ui.busy) { Text("새 코드 발급") }
                TextButton(onClick = { confirmation = "revoke" }, enabled = !ui.busy) { Text("초대 코드 취소") }
            } else if (!ui.busy) {
                Text("현재 사용할 수 있는 코드가 없어요.")
                Button(onClick = { onAction("issue") }) { Text("초대 코드 발급") }
                TextButton(onClick = { onAction("get") }) { Text("다시 확인") }
            }
        } }, confirmButton = { TextButton(onClick = onDismiss, enabled = !ui.busy) { Text("닫기") } })
    confirmation?.let { action -> AlertDialog(onDismissRequest = { confirmation = null },
        title = { Text(if (action == "rotate") "새 코드를 발급할까요?" else "초대 코드를 취소할까요?") },
        text = { Text("기존 코드는 사용할 수 없게 돼요. 이미 가입한 가족은 유지돼요.") },
        confirmButton = { TextButton(onClick = { confirmation = null; onAction(action) }) { Text("확인") } },
        dismissButton = { TextButton(onClick = { confirmation = null }) { Text("취소") } }) }
}
