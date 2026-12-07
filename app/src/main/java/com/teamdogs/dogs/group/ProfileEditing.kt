package com.teamdogs.dogs.group

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.teamdogs.dogs.prototype.LocalPhoto
import com.teamdogs.dogs.ui.components.*
import com.teamdogs.dogs.ui.theme.DogsTheme

/** localPath: downloaded shared photo, or null while missing/loading. hasPhoto: the server has one. */
data class ProfilePhotoState(val localPath: String?, val hasPhoto: Boolean, val busy: Boolean,
    val onPick: (Uri) -> Unit, val onRemove: () -> Unit)

@Composable
fun ProfilePhotoEditor(name: String, state: ProfilePhotoState, dogId: String? = null) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(state.onPick) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val avatar = Modifier.size(72.dp).clip(CircleShape)
        when {
            state.localPath != null -> LocalPhoto(state.localPath, "$name 프로필 사진", avatar)
            dogId != null -> DogAvatar(name, dogId, 72.dp)
            else -> PersonAvatar(name, 72.dp)
        }
        Column {
            TextLink(if (state.hasPhoto) "사진 변경" else "사진 등록",
                { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                Modifier.testTag("pick-profile-photo"), enabled = !state.busy)
            if (state.hasPhoto) TextLink("사진 삭제", state.onRemove, Modifier.testTag("remove-profile-photo"), enabled = !state.busy)
            if (state.busy) Text("저장 중이에요…", style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
        }
    }
    Text("가족 모두에게 보이는 사진이에요.", style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
}

/** [saving], [blocked], [error]: same meaning as in the dog dialog. The name is sent only when it changed. */
@Composable
internal fun MyProfileDialog(currentName: String, photo: ProfilePhotoState, onSaveName: (String) -> Unit, onDismiss: () -> Unit,
    saving: Boolean = false, blocked: Boolean = false, error: String? = null) {
    var name by remember { mutableStateOf(currentName) }
    val invalid = name.isBlank() || name.trim().length > 20
    AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        title = { Text("내 프로필", style = MaterialTheme.typography.titleLarge) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ProfilePhotoEditor(currentName, photo)
                DogsTextField("이름", name, { name = it.take(20) }, fieldModifier = Modifier.testTag("profile-name"), enabled = !saving,
                    error = if (invalid) "이름을 1~20자로 입력해 주세요." else null, helper = "가족 목록과 기록에 이 이름으로 보여요.")
                DialogRequestStatus(saving, blocked, error)
            }
        },
        confirmButton = { PrimaryButton("저장", { if (name.trim() == currentName) onDismiss() else onSaveName(name.trim()) },
            Modifier.testTag("save-profile"), enabled = !invalid && !photo.busy && !saving && !blocked) },
        dismissButton = { TextButton(onClick = onDismiss) { Text("닫기") } })
}
