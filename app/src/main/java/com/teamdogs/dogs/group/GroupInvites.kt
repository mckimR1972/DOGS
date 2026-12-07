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

@Composable internal fun GroupEntryScreen(onCreate: () -> Unit, onJoin: () -> Unit, onExit: () -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(24.dp))
            Text("dogs", style = MaterialTheme.typography.displaySmall)
            RailMotif(Modifier.width(220.dp))
            Spacer(Modifier.height(8.dp))
            Text("함께 돌보는 시작", style = MaterialTheme.typography.headlineMedium)
            Text("우리 가족의 공간을 만들거나, 초대받은 그룹에 참여해 주세요.", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            PrimaryButton("새 그룹 만들기", onCreate, Modifier.fillMaxWidth())
            SecondaryButton("초대 코드로 참여하기", onJoin, Modifier.fillMaxWidth())
            Text("한 사람은 하나의 그룹에 참여할 수 있어요.", style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
            TextLink("로그아웃", onExit)
        }
    }
}
@Composable internal fun JoinGroupScreen(defaultName: String, ui: GroupInviteState, onCodeChanged: () -> Unit,
    onPreview: (String) -> Unit, onJoin: (String) -> Unit, onRefresh: () -> Unit, onBack: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(defaultName.take(20)) }
    var code by rememberSaveable { mutableStateOf("") }
    BackHandler { if (!ui.busy) onBack() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        Box(Modifier.statusBarsPadding()) { BackTopBar("가족 그룹에 참여하기", onBack, enabled = !ui.busy) }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("초대받은 그룹의 반려견, 돌봄 기록과 사진을 함께 볼 수 있어요.", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            DogsTextField("가족에게 표시할 이름", name, { name = it.take(20) }, enabled = !ui.busy)
            DogsTextField("초대 코드 8자리", code, { code = normalizeInviteCode(it).take(8); onCodeChanged() }, enabled = !ui.busy,
                helper = "그룹장에게 받은 코드를 입력해 주세요.")
            // The label must stay readable while busy (the progress bar below shows the wait), so no loading spinner here.
            PrimaryButton("코드 확인", { onPreview(code) }, Modifier.fillMaxWidth(),
                enabled = !ui.busy && Regex("[A-HJ-NP-Z2-9]{8}").matches(code))
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
                trackColor = DogsTheme.colors.divider)
            ui.error?.let { message ->
                Banner(icon = DogsIcons.Info) {
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                    // Membership is watched live; this is only a way out when a failed join left it uncertain.
                    TextLink("그룹 정보 다시 확인", onRefresh, Modifier.offset(x = (-8).dp), enabled = !ui.busy)
                }
            }
            ui.preview?.takeIf { code == ui.checkedCode }?.let { preview ->
                FeatureCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("‘${preview.groupName}’ 그룹에 참여하시겠어요?", style = MaterialTheme.typography.titleMedium)
                        Text("참여하면 일반 멤버가 돼요. 반려견을 다시 등록할 필요는 없어요.", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        PrimaryButton("참여하기", { onJoin(name) }, Modifier.fillMaxWidth(), enabled = !ui.busy && name.isNotBlank())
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
        title = { Text("가족 초대", style = MaterialTheme.typography.titleLarge) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("코드를 받은 가족은 로그인 후 우리 그룹에 참여할 수 있어요.", style = MaterialTheme.typography.bodyMedium)
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary,
                trackColor = DogsTheme.colors.divider)
            ui.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (invite != null) {
                FeatureCard {
                    Text(invite.code.chunked(4).joinToString(" "), style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(4.dp))
                    Text("${Instant.ofEpochMilli(invite.expiresAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("M월 d일 HH:mm"))}까지 쓸 수 있어요",
                        style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(if (copied) "복사했어요" else "코드 복사", {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("DOGS 초대 코드", invite.code)); copied = true
                    }, Modifier.weight(1f), enabled = !ui.busy)
                    PrimaryButton("공유", {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "DOGS에서 함께 돌봐요! 초대 코드: ${invite.code}\n로그인 후 ‘초대 코드로 참여하기’에 입력해 주세요. 코드는 발급 후 24시간 동안 유효해요.")
                        }, "초대 코드 공유"))
                    }, Modifier.weight(1f), enabled = !ui.busy)
                }
                Column(Modifier.offset(x = (-8).dp)) { // lines the link text up with the card above
                    TextLink("새 코드 발급", { confirmation = "rotate" }, enabled = !ui.busy)
                    TextLink("초대 코드 취소", { confirmation = "revoke" }, enabled = !ui.busy, color = MaterialTheme.colorScheme.error)
                }
            } else if (!ui.busy) {
                Text("현재 사용할 수 있는 코드가 없어요.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                PrimaryButton("초대 코드 발급", { onAction("issue") }, Modifier.fillMaxWidth())
                // After a failed request the code on the server is unknown; this reads it again.
                if (ui.error != null) TextLink("다시 확인", { onAction("get") })
            }
        } }, confirmButton = { TextButton(onClick = onDismiss, enabled = !ui.busy) { Text("닫기") } })
    confirmation?.let { action -> AlertDialog(onDismissRequest = { confirmation = null }, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(if (action == "rotate") "새 코드를 발급할까요?" else "초대 코드를 취소할까요?", style = MaterialTheme.typography.titleLarge) },
        text = { Text("기존 코드는 사용할 수 없게 돼요. 이미 가입한 가족은 유지돼요.", style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = { confirmation = null; onAction(action) }) { Text("확인") } },
        dismissButton = { TextButton(onClick = { confirmation = null }) { Text("취소") } }) }
}
