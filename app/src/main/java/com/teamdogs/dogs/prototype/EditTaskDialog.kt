package com.teamdogs.dogs.prototype

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.teamdogs.dogs.group.RepeatRule
import com.teamdogs.dogs.group.validOptionalTime
import com.teamdogs.dogs.ui.components.DogChip
import com.teamdogs.dogs.ui.components.DogsTextField
import com.teamdogs.dogs.ui.components.PrimaryButton
import kotlinx.coroutines.CancellationException

// Keep the original values for conflict detection even if the list refreshes while the editor is open.
internal val EditTaskSaver = listSaver<CareTask?, Any>(
    save = { task -> task?.let { listOf(it.id, it.title, it.time, it.petId, it.note, it.done) }.orEmpty() },
    restore = { CareTask(it[0] as String, it[1] as String, it[2] as String, it[3] as String, it[4] as String, it[5] as Boolean) },
)

private fun RepeatRule.summary(): String? = when (frequency) {
    "daily" -> "매일"
    "weekly" -> {
        val names = listOf("월", "화", "수", "목", "금", "토", "일")
        val days = weekdays.distinct().sorted().mapNotNull { names.getOrNull(it - 1) }
        if (days.isEmpty()) null else "매주 ${days.joinToString("·")}요일"
    }
    else -> null
}

@Composable
internal fun EditTaskDialog(
    original: CareTask,
    pets: List<Pet>,
    repeat: RepeatRule?,
    onDismiss: () -> Unit,
    onSave: suspend (CareTask, String, String, String) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(original.title) }
    var time by rememberSaveable { mutableStateOf(original.time) }
    var petId by rememberSaveable { mutableStateOf(original.petId) }
    var validating by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf(false) }
    var failure by rememberSaveable { mutableStateOf<String?>(null) }

    val titleError = when {
        title.isBlank() -> "이름을 입력해 주세요."
        title.trim().length > 100 -> "이름을 100자 이내로 입력해 주세요."
        else -> null
    }
    val timeError = if (validOptionalTime(time.trim())) null else "시간을 24시간 형식(HH:mm)으로 입력해 주세요."
    val petError = if (petId.isEmpty() || pets.any { it.id == petId }) null else "반려견을 다시 선택해 주세요."
    val retryMessage = "변경 내용을 저장하지 못했어요. 다시 시도해 주세요."
    LaunchedEffect(saving) {
        if (saving) {
            try {
                onSave(original, title.trim(), time.trim(), petId)
                onDismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = (error as? TodoEditException)?.message ?: retryMessage
                saving = false
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !saving, dismissOnClickOutside = !saving, usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxWidth().imePadding().padding(16.dp), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = 400.dp).fillMaxWidth().testTag("task-edit-dialog"),
                shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.background) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("할 일 수정", style = MaterialTheme.typography.titleLarge)
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        DogsTextField("이름", title, { title = it; failure = null },
                            fieldModifier = Modifier.testTag("task-edit-title"), enabled = !saving,
                            error = titleError.takeIf { validating })
                        DogsTextField("시간", time, { time = it; failure = null },
                            fieldModifier = Modifier.testTag("task-edit-time"), enabled = !saving,
                            placeholder = "19:30", helper = "24시간 형식으로 입력해요. 비우면 시간 미정이에요.",
                            error = timeError.takeIf { validating })
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("반려견", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DogChip("그룹 공통", petId.isEmpty(), { petId = ""; failure = null },
                                    Modifier.testTag("task-edit-common"), enabled = !saving)
                                pets.forEach { pet ->
                                    DogChip(pet.name, petId == pet.id, { petId = pet.id; failure = null },
                                        Modifier.testTag("task-edit-pet-${pet.id}"), dogId = pet.id, enabled = !saving)
                                }
                            }
                            if (validating && petError != null) Text(petError, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        repeat?.summary()?.let { summary ->
                            Text("반복 · $summary", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    failure?.let { message ->
                        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onDismiss, enabled = !saving) { Text("취소") }
                        PrimaryButton(if (failure == null) "수정 저장" else "다시 시도", onClick = {
                            validating = true
                            if (titleError == null && timeError == null && petError == null) {
                                failure = null
                                saving = true
                            }
                        }, modifier = Modifier.testTag("task-edit-save").semantics {
                            if (saving) contentDescription = "수정 내용 저장 중"
                        }, loading = saving)
                    }
                }
            }
        }
    }
}
