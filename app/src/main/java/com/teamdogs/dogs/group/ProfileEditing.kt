package com.teamdogs.dogs.group

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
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
            state.localPath != null -> LocalPhoto(state.localPath, stringResource(R.string.dogs_named_profile_photo_description, name), avatar)
            dogId != null -> DogAvatar(name, dogId, 72.dp)
            else -> PersonAvatar(name, 72.dp)
        }
        Column {
            TextLink(if (state.hasPhoto) stringResource(R.string.dogs_change_photo) else stringResource(R.string.dogs_profile_photo_editor_add_photo),
                { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                Modifier.testTag("pick-profile-photo"), enabled = !state.busy)
            if (state.hasPhoto) TextLink(stringResource(R.string.dogs_remove_photo), state.onRemove, Modifier.testTag("remove-profile-photo"), enabled = !state.busy)
            if (state.busy) Text(stringResource(R.string.dogs_saving_profile), style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
        }
    }
    Text(stringResource(R.string.dogs_everyone_in_the_group_can_see_this), style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
}

/** [saving], [blocked], [error]: same meaning as in the dog dialog. The name is sent only when it changed. */
@Composable
internal fun MyProfileDialog(currentName: String, photo: ProfilePhotoState, onSaveName: (String) -> Unit, onDismiss: () -> Unit,
    saving: Boolean = false, blocked: Boolean = false, error: String? = null) {
    var name by remember { mutableStateOf(currentName) }
    val invalid = name.isBlank() || name.trim().length > 20
    AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(stringResource(R.string.dogs_my_profile), style = MaterialTheme.typography.titleLarge) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ProfilePhotoEditor(currentName, photo)
                DogsTextField(stringResource(R.string.dogs_name), name, { name = it.take(20) }, fieldModifier = Modifier.testTag("profile-name"), enabled = !saving,
                    error = if (invalid) stringResource(R.string.dogs_enter_a_name_with_1_20_characters) else null, helper = stringResource(R.string.dogs_this_name_appears_in_the_family_list))
                DialogRequestStatus(saving, blocked, error)
            }
        },
        confirmButton = { PrimaryButton(stringResource(R.string.dogs_save), { if (name.trim() == currentName) onDismiss() else onSaveName(name.trim()) },
            Modifier.testTag("save-profile"), enabled = !invalid && !photo.busy && !saving && !blocked) },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dogs_close)) } })
}
