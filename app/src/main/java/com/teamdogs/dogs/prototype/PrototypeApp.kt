package com.teamdogs.dogs.prototype

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.AppLanguage
import com.teamdogs.dogs.group.GroupSnapshot
import com.teamdogs.dogs.group.durationText
import com.teamdogs.dogs.group.memberName
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.teamdogs.dogs.ui.components.*
import com.teamdogs.dogs.ui.theme.DogsTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import com.teamdogs.dogs.tips.tipOfTheDay
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TwoColumnWidth = 600.dp

@Composable
fun PrototypeApp(
    accountKey: String, demo: Boolean, defaultNickname: String,
    notificationsEnabled: Boolean, onRequestNotifications: () -> Unit,
    onTestNotification: () -> Unit, onExit: () -> Unit,
    suppliedController: CareController? = null,
    onSaveSetup: ((String, String, String, String, Set<String>) -> Boolean)? = null,
    setupSaving: Boolean = false, setupError: String? = null, cloudSetup: Boolean = false,
    cloudGroup: GroupSnapshot? = null, onToggleTask: ((String) -> Unit)? = null,
    onSetTaskCompleted: ((String, Boolean) -> Unit)? = null,
    onCreateTask: ((String, String, String) -> Boolean)? = null, onRefresh: (() -> Unit)? = null,
    onEditDog: ((String) -> Unit)? = null, cloudBusy: Boolean = false,
    onAddDog: (() -> Unit)? = null,
    onEditProfile: (() -> Unit)? = null,
    memberPhoto: (String) -> String? = { null },
    onInvite: (() -> Unit)? = null,
    onManageGroup: (() -> Unit)? = null,
    onAddTodo: ((String) -> Unit)? = null,
    onEditTodo: ((String) -> Unit)? = null,
    onManageTodos: (() -> Unit)? = null,
    onProposeTodo: (() -> Unit)? = null,
    onReviewChanges: (() -> Unit)? = null,
    pendingChangeCount: Int = 0,
    onOpenCareRequests: (() -> Unit)? = null,
    onRequestCare: ((String) -> Unit)? = null,
    onOpenNotifications: (() -> Unit)? = null,
    unreadNotifications: Int = 0,
    receivedRequestsContent: (@Composable () -> Unit)? = null,
    pushSettingsContent: (@Composable () -> Unit)? = null,
    albumContent: (@Composable () -> Unit)? = null,
    recentPhotosContent: (@Composable (String, () -> Unit) -> Unit)? = null,
    careHistoryContent: (@Composable (String, Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val controller = remember(accountKey) { suppliedController ?: CareController(LocalCareStore(context, accountKey), demo) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, controller) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME && cloudGroup == null) controller.refreshDay() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val state = if (demo && suppliedController == null) remember(controller.state, AppLanguage.english) {
        controller.state.localizedDemo()
    } else controller.state
    val toggleTask: (String) -> Unit = { id ->
        if (!cloudBusy) {
            if (onSetTaskCompleted != null) state.tasks.find { it.id == id }?.let { onSetTaskCompleted(id, !it.done) }
            else (onToggleTask ?: controller::toggle)(id)
        }
    }
    val isLeader = cloudGroup == null || cloudGroup.group.leader_id == cloudGroup.user.id
    if (!state.ready && cloudGroup == null) {
        SetupScreen(state, defaultNickname, accountKey, notificationsEnabled, onRequestNotifications,
            onExit = onExit, onFinish = onSaveSetup ?: controller::completeSetup,
            saving = setupSaving, saveError = setupError, cloudSetup = cloudSetup)
        return
    }
    var tab by rememberSaveable(accountKey) { mutableIntStateOf(0) }
    var showSettings by rememberSaveable(accountKey) { mutableStateOf(false) }
    var selectedPet by rememberSaveable(accountKey) { mutableStateOf("") }
    // A dog removed from the group (by anyone, in real time) must stop filtering the lists, so the saved id only
    // counts while that dog still exists.
    val activePet = selectedPet.takeIf { id -> state.pets.any { it.id == id } }.orEmpty()
    var addTask by remember { mutableStateOf(false) }
    var detailPhoto by remember { mutableStateOf<PetPhoto?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            try {
                val pet = activePet.ifBlank { state.pets.firstOrNull()?.id ?: error(context.getString(R.string.dogs_photo_import_dog_required)) }
                controller.addPhoto(importLocalPhoto(context, uri, accountKey), pet)
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { info = context.getString(R.string.dogs_local_photo_import_failed) }
            finally { importing = false }
        }
    }
    // Minute ticker so late labels and the "now" marker stay current while the app is open.
    // Cloud groups judge "late" in the group's timezone so every member sees the same state; local mode uses the device.
    val zone = remember(cloudGroup?.group?.timezone) {
        cloudGroup?.group?.timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
    }
    fun minutesNow() = LocalTime.now(zone).let { it.hour * 60 + it.minute }
    var nowMinutes by remember(zone) { mutableIntStateOf(minutesNow()) }
    LaunchedEffect(zone) { while (true) { nowMinutes = minutesNow(); delay(60_000) } }

    if (showSettings) {
        SettingsScreen(demo, cloudGroup?.user?.name ?: state.nickname, notificationsEnabled, onRequestNotifications,
            onTestNotification, onEditProfile, pushSettingsContent, onExit, onBack = { showSettings = false })
        return
    }
    BackHandler(tab != 0) { tab = 0 }
    val tasks = state.tasks.filter { activePet.isEmpty() || it.petId == activePet }
        .sortedWith(compareBy<CareTask> { it.time.isBlank() }.thenBy { it.time })
    val photos = state.photos.filter { activePet.isEmpty() || it.petId == activePet }
    val petName = { id: String -> state.pets.firstOrNull { it.id == id }?.name }
    val isLate = { task: CareTask -> !task.done && (parseMinutes(task.time)?.let { it < nowMinutes } ?: false) }
    val subtitle = when {
        demo -> stringResource(R.string.dogs_demo_group_label)
        cloudGroup != null -> stringResource(R.string.dogs_member_count_label, cloudGroup.members.size)
        else -> stringResource(R.string.dogs_on_this_device)
    }
    val showPetFilters = tab != 3 && !(tab == 2 && albumContent != null)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, tonalElevation = 0.dp) {
                listOf(stringResource(R.string.dogs_home) to DogsIcons.Home, stringResource(R.string.dogs_tasks) to DogsIcons.Todo, stringResource(R.string.dogs_photos) to DogsIcons.Photo, stringResource(R.string.dogs_group) to DogsIcons.Group)
                    .forEachIndexed { index, (label, icon) ->
                        NavigationBarItem(selected = tab == index, onClick = { tab = index },
                            icon = { Icon(icon, null) }, label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = DogsTheme.colors.doneContainer,
                                selectedIconColor = DogsTheme.colors.onDoneContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                unselectedIconColor = DogsTheme.colors.textTertiary,
                                unselectedTextColor = DogsTheme.colors.textTertiary),
                            modifier = Modifier.testTag("tab-$index"))
                    }
            }
        },
        floatingActionButton = {
            when {
                tab == 1 && isLeader -> ExtendedFloatingActionButton(modifier = Modifier.testTag("add-todo"), onClick = { if (!cloudBusy) { if (onAddTodo != null) onAddTodo(activePet) else addTask = true } },
                    icon = { Icon(DogsIcons.Plus, stringResource(R.string.dogs_add_task)) }, text = { Text(stringResource(R.string.dogs_add_task), style = MaterialTheme.typography.labelLarge) },
                    containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                tab == 2 && albumContent == null -> ExtendedFloatingActionButton(onClick = {
                    if (!importing) picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, icon = { Icon(DogsIcons.Plus, stringResource(if (importing) R.string.dogs_loading else R.string.dogs_add_photo)) },
                    text = { Text(if (importing) stringResource(R.string.dogs_loading) else stringResource(R.string.dogs_add_photo), style = MaterialTheme.typography.labelLarge) },
                    containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
            }
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            TabTopBar(if (tab == 0) state.groupName else listOf(stringResource(R.string.dogs_home), stringResource(R.string.dogs_tasks), stringResource(R.string.dogs_photos), stringResource(R.string.dogs_group))[tab],
                subtitle = if (tab == 0) subtitle else null) {
                onRefresh?.let { BadgeIconButton(DogsIcons.Refresh, stringResource(R.string.dogs_refresh), it, enabled = !cloudBusy) }
                BadgeIconButton(DogsIcons.Bell, if(onOpenNotifications==null)stringResource(R.string.dogs_send_test) else stringResource(R.string.dogs_inbox), onOpenNotifications ?: onTestNotification, dot=unreadNotifications>0)
                Box(Modifier.testTag("open-settings")) { BadgeIconButton(DogsIcons.Settings, stringResource(R.string.dogs_settings), { showSettings = true }) }
            }
            if (showPetFilters) PetFilters(state.pets, activePet) { selectedPet = it }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wide = maxWidth >= TwoColumnWidth
                when (tab) {
                    0 -> HomeTab(wide, state, tasks, photos, demo, nowMinutes, zone, isLate, petName, toggleTask, cloudGroup != null,
                        activePet, careHistoryContent, recentPhotosContent, controller,
                        receivedRequestsContent = receivedRequestsContent, onOpenTodo = { tab = 1 }, onOpenPhotos = { tab = 2 }, onPhoto = { detailPhoto = it },
                        canCreateTodo = isLeader, groupHasTodos = cloudGroup?.todos?.isNotEmpty() ?: state.tasks.isNotEmpty())
                    1 -> TodoTab(wide, tasks, isLeader, cloudGroup != null, isLate, petName, toggleTask, activePet, careHistoryContent,
                        onEditTodo = onEditTodo?.takeIf { isLeader && !cloudBusy },
                        onManageTodos = onManageTodos?.takeIf { isLeader }, busy = cloudBusy,
                        onProposeTodo = onProposeTodo?.takeIf { !isLeader }, onReviewChanges = onReviewChanges,
                        pendingChangeCount = pendingChangeCount, onRequestCare = onRequestCare)
                    2 -> ScrollColumn(Modifier.widthIn(max = 720.dp).align(Alignment.TopCenter)) {
                        if (albumContent != null) albumContent() else {
                            Text(stringResource(R.string.dogs_family_album), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.dogs_local_photo_storage_hint),
                                style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
                            PhotoGrid(photos, state.pets, demo, onClick = { detailPhoto = it })
                        }
                        Spacer(Modifier.height(72.dp))
                    }
                    3 -> ScrollColumn(Modifier.widthIn(max = 720.dp).align(Alignment.TopCenter)) {
                        GroupTab(state, demo, cloudGroup, isLeader, notificationsEnabled, onRequestNotifications,
                            onTestNotification, onEditDog, controller, onExit,
                            onInvite = onInvite ?: { info = context.getString(R.string.dogs_demo_invite_requires_sign_in) },
                            onManageGroup = onManageGroup, busy = cloudBusy, pushSettingsContent = pushSettingsContent, onAddDog = onAddDog,
                            onEditProfile = onEditProfile, memberPhoto = memberPhoto, onOpenCareRequests = onOpenCareRequests)
                    }
                }
            }
        }
    }
    if (addTask) AddTaskDialog(state.pets, activePet, onDismiss = { addTask = false }, onAdd = onCreateTask ?: controller::addTask)
    info?.let { message -> AlertDialog(onDismissRequest = { info = null }, title = { Text(stringResource(R.string.dogs_note)) },
        text = { Text(message) }, confirmButton = { TextButton(onClick = { info = null }) { Text(stringResource(R.string.dogs_confirm)) } }) }
    detailPhoto?.let { photo -> PhotoViewer(petName(photo.petId) ?: stringResource(R.string.dogs_photo), onClose = { detailPhoto = null }) {
        LocalPhoto(photo.path, stringResource(R.string.dogs_selected_photo), Modifier.fillMaxWidth().aspectRatio(1f), ContentScale.Fit)
    } }
}

@Composable
private fun ScrollColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
}

// ---------------- Home ----------------

@Composable
private fun HomeTab(
    wide: Boolean, state: CareState, tasks: List<CareTask>, photos: List<PetPhoto>, demo: Boolean, nowMinutes: Int, zone: ZoneId,
    isLate: (CareTask) -> Boolean, petName: (String) -> String?, toggleTask: (String) -> Unit, cloud: Boolean,
    selectedPet: String, careHistoryContent: (@Composable (String, Boolean) -> Unit)?,
    recentPhotosContent: (@Composable (String, () -> Unit) -> Unit)?, controller: CareController,
    receivedRequestsContent: (@Composable () -> Unit)?,
    onOpenTodo: () -> Unit, onOpenPhotos: () -> Unit, onPhoto: (PetPhoto) -> Unit,
    canCreateTodo: Boolean, groupHasTodos: Boolean,
) {
    // `tasks` is already narrowed to the selected dog; the wording below names that dog (see HomeCopy.kt).
    val demoRequestAccepted = stringResource(R.string.dogs_demo_request_accepted)
    val demoRequestDeclined = stringResource(R.string.dogs_demo_request_declined)
    val filterName = if (selectedPet.isBlank()) null else petName(selectedPet) ?: stringResource(R.string.dogs_selected_dog)
    val next = tasks.firstOrNull { !it.done }
    val summary: @Composable ColumnScope.() -> Unit = {
        Text(LocalDate.now(zone).format(DateTimeFormatter.ofPattern(stringResource(R.string.dogs_full_date_pattern), AppLanguage.locale)),
            style = MaterialTheme.typography.labelMedium, color = DogsTheme.colors.textTertiary)
        Text(homeHeadline(tasks.size, tasks.count { it.done }, filterName),
            style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("care-progress"))
        DayRail(tasks.mapNotNull { t -> parseMinutes(t.time)?.let { RailPoint(it, when {
            t.done -> RailState.DONE; isLate(t) -> RailState.LATE; else -> RailState.UPCOMING }) } }, nowMinutes)
        if (next != null) NextTaskCard(next, petName(next.petId), isLate(next), nowMinutes, cloud) { toggleTask(next.id) }
        else FeatureCard(Modifier.testTag("home-idle")) {
            val (title, body) = homeIdleCard(tasks.size, filterName, groupHasTodos, canCreateTodo)
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        receivedRequestsContent?.invoke()
        if (demo && state.requestAnswer.isBlank()) {
            SectionHeader(stringResource(R.string.dogs_received))
            Banner(icon = DogsIcons.Hand) {
                Text(stringResource(R.string.dogs_demo_request_sender), style = MaterialTheme.typography.labelLarge)
                Text(stringResource(R.string.dogs_demo_request_body), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InverseButton(stringResource(R.string.dogs_accept), { controller.answer(demoRequestAccepted) })
                    SecondaryButton(stringResource(R.string.dogs_decline), { controller.answer(demoRequestDeclined) }, height = 40.dp)
                }
            }
        }
        if (state.requestAnswer.isNotBlank()) Banner(attention = false, icon = DogsIcons.Check) {
            Text(state.requestAnswer, color = DogsTheme.colors.onDoneContainer, style = MaterialTheme.typography.bodyMedium)
        }
    }
    val details: @Composable ColumnScope.() -> Unit = {
        // The first unfinished task is already the "지금 할 일" card, so this list starts with the one after it.
        val remaining = tasks.filter { !it.done && it.id != next?.id }
        SectionHeader(stringResource(R.string.dogs_up_next), count = remaining.size, action = stringResource(R.string.dogs_schedule), onAction = onOpenTodo)
        if (remaining.isEmpty()) Text(homeNothingLeft(next != null, filterName), Modifier.testTag("home-nothing-left"),
            style = MaterialTheme.typography.bodyMedium, color = DogsTheme.colors.textTertiary)
        remaining.take(3).forEachIndexed { i, task ->
            if (i > 0) ListDivider()
            TaskRowItem(task.time, task.title, petName(task.petId) ?: task.note, false, isLate(task), { toggleTask(task.id) })
        }
        if (careHistoryContent != null) careHistoryContent(selectedPet, true) else {
            val done = tasks.filter { it.done }
            SectionHeader(stringResource(R.string.dogs_done), count = done.size)
            done.forEachIndexed { i, task ->
                if (i > 0) ListDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(DogsTheme.colors.doneContainer), contentAlignment = Alignment.Center) {
                        Icon(DogsIcons.Check, null, Modifier.size(14.dp), tint = DogsTheme.colors.onDoneContainer)
                    }
                    Text(task.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp))
                    Text(task.time.ifBlank { stringResource(R.string.dogs_anytime) }, style = MaterialTheme.typography.labelMedium, color = DogsTheme.colors.textTertiary)
                }
            }
        }
        SectionHeader(stringResource(R.string.dogs_recent_photos), action = stringResource(R.string.dogs_photos), onAction = onOpenPhotos)
        if (recentPhotosContent != null) recentPhotosContent(selectedPet, onOpenPhotos)
        else PhotoGrid(photos.take(3), state.pets, demo, onClick = onPhoto)
        ListDivider(Modifier.padding(top = 12.dp))
        val today = LocalDate.now(zone)
        var tipOffset by remember(today) { mutableIntStateOf(0) }
        val tip = tipOfTheDay(today, tipOffset)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(DogsIcons.Bulb, null, tint = DogsTheme.colors.done)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.dogs_daily_health_tip), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp))
                    TextLink(stringResource(R.string.dogs_next_tip), { tipOffset++ }, Modifier.testTag("next-tip"))
                }
                Text(tip.text, Modifier.testTag("health-tip"), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                // The "consult a vet" notice lives in Settings → 앱 정보 to keep this card short.
                Text(stringResource(R.string.dogs_source, tip.source), style = MaterialTheme.typography.labelSmall, color = DogsTheme.colors.textTertiary)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    if (wide) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ScrollColumn(Modifier.weight(1f), summary)
        ScrollColumn(Modifier.weight(1f), details)
    } else ScrollColumn { summary(); Spacer(Modifier.height(4.dp)); details() }
}

@Composable
private fun NextTaskCard(task: CareTask, pet: String?, late: Boolean, nowMinutes: Int, cloud: Boolean, onDone: () -> Unit) {
    val c = DogsTheme.colors
    FeatureCard {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val minutes = parseMinutes(task.time)
                val label = when {
                    minutes == null -> stringResource(R.string.dogs_anytime)
                    late -> {
                        // Non-breaking spaces keep "2 hr 43 min late" together, so a large font wraps after the separator.
                        val elapsed = durationText(nowMinutes - minutes).replace(' ', ' ')
                        stringResource(R.string.dogs_task_due_and_late, task.time, elapsed)
                    }
                    else -> stringResource(R.string.dogs_task_due_time, task.time)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(DogsIcons.Clock, null, Modifier.size(16.dp), tint = if (late) c.attention else MaterialTheme.colorScheme.primary)
                    Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                        color = if (late) c.attention else MaterialTheme.colorScheme.primary)
                }
                Text(task.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(pet, task.note.ifBlank { null }).joinToString(", ")
                if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (pet != null) DogAvatar(pet, task.petId, 44.dp)
        }
        Spacer(Modifier.height(18.dp))
        PrimaryButton(stringResource(R.string.dogs_complete_next_task), onDone, Modifier.fillMaxWidth().testTag("complete-next"), icon = DogsIcons.Check)
        Spacer(Modifier.height(12.dp))
        Text(if (cloud) stringResource(R.string.dogs_only_the_person_who_completed_it_or) else stringResource(R.string.dogs_undo_completion_in_tasks),
            style = MaterialTheme.typography.bodySmall, color = c.textTertiary, modifier = Modifier.fillMaxWidth())
    }
}

// ---------------- Todo ----------------

@Composable
private fun TodoTab(
    wide: Boolean, tasks: List<CareTask>, isLeader: Boolean, cloud: Boolean, isLate: (CareTask) -> Boolean,
    petName: (String) -> String?, toggleTask: (String) -> Unit, selectedPet: String,
    careHistoryContent: (@Composable (String, Boolean) -> Unit)?,
    onEditTodo: ((String) -> Unit)?, onManageTodos: (() -> Unit)?, busy: Boolean,
    onProposeTodo: (() -> Unit)?, onReviewChanges: (() -> Unit)?, pendingChangeCount: Int, onRequestCare: ((String) -> Unit)?,
) {
    val list: @Composable ColumnScope.() -> Unit = {
        Text(stringResource(R.string.dogs_task_completion_count, tasks.count { it.done }, tasks.size), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary)
        onManageTodos?.let { TextLink(stringResource(R.string.dogs_schedules), it, enabled = !busy, trailing = DogsIcons.ChevronRight) }
        onProposeTodo?.let { TextLink(stringResource(R.string.dogs_suggest_schedule_change), it, Modifier.testTag("todo-propose"), enabled = !busy, trailing = DogsIcons.ChevronRight) }
        onReviewChanges?.let { TextLink((if(isLeader) stringResource(R.string.dogs_review) else stringResource(R.string.dogs_my_changes)) + " ($pendingChangeCount)", it,
            Modifier.testTag("todo-changes"), trailing = DogsIcons.ChevronRight) }
        if (!isLeader) Banner(attention = false, icon = DogsIcons.Info) {
            Text(stringResource(R.string.dogs_the_owner_adds_and_edits_tasks_suggestions), style = MaterialTheme.typography.bodyMedium,
                color = DogsTheme.colors.onDoneContainer)
        }
        if (tasks.isEmpty()) EmptyState(stringResource(R.string.dogs_no_tasks_yet),
            if (isLeader && onManageTodos != null) stringResource(R.string.dogs_tap_add_task_to_set_up_a)
            else if (isLeader) stringResource(R.string.dogs_tap_add_task_to_start_a_daily) else stringResource(R.string.dogs_tasks_will_appear_here_once_the_owner))
        val remaining = if (careHistoryContent != null) tasks.filterNot { it.done } else tasks
        val parts = listOf(
            Triple(stringResource(R.string.dogs_morning), stringResource(R.string.dogs_morning_schedule_time_range), remaining.filter { parseMinutes(it.time)?.let { m -> m < 11 * 60 } ?: false }),
            Triple(stringResource(R.string.dogs_afternoon), stringResource(R.string.dogs_afternoon_schedule_time_range), remaining.filter { parseMinutes(it.time)?.let { m -> m in 11 * 60 until 17 * 60 } ?: false }),
            Triple(stringResource(R.string.dogs_evening), stringResource(R.string.dogs_evening_schedule_time_range), remaining.filter { parseMinutes(it.time)?.let { m -> m >= 17 * 60 } ?: false }),
            Triple(stringResource(R.string.dogs_anytime), null, remaining.filter { parseMinutes(it.time) == null }),
        )
        parts.filter { it.third.isNotEmpty() }.forEach { (name, span, items) ->
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), fontWeight = FontWeight.Bold)
                if (span != null) Text(span, style = MaterialTheme.typography.labelMedium, color = DogsTheme.colors.textTertiary)
            }
            Column {
                items.forEachIndexed { i, task ->
                    if (i > 0) ListDivider()
                    // In the cloud group a completed task's note carries who completed it (see GroupApp).
                    val note = if (cloud && task.done) null else task.note.ifBlank { null }
                    TaskRowItem(task.time, task.title, listOfNotNull(petName(task.petId), note).joinToString(", "),
                        task.done, isLate(task), { toggleTask(task.id) },
                        doneText = if (!task.done) null else if (cloud) task.note.ifBlank { stringResource(R.string.dogs_done) } else stringResource(R.string.dogs_done),
                        toggleTag = "task-${task.id}", enabled = !busy,
                        onEdit = onEditTodo?.let { edit -> { edit(task.id) } }, editTag = "edit-task-${task.id}")
                    onRequestCare?.let{request->TextLink(stringResource(R.string.dogs_ask_family),{request(task.id)},Modifier.testTag("request-task-${task.id}"),enabled=!busy&&!task.done)}
                }
            }
        }
        if (!cloud) Text(stringResource(R.string.dogs_demo_tasks_repeat_daily_checkmarks_reset_each),
            style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
        Spacer(Modifier.height(80.dp))
    }
    val history: (@Composable ColumnScope.() -> Unit)? = careHistoryContent?.let { content -> { content(selectedPet, false); Spacer(Modifier.height(80.dp)) } }
    if (wide && history != null) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ScrollColumn(Modifier.weight(1f), list)
        ScrollColumn(Modifier.weight(1f), history)
    } else ScrollColumn(Modifier.widthIn(max = 720.dp)) {
        list()
        if (history != null) { ListDivider(); history() }
    }
}

// ---------------- Group ----------------

@Composable
private fun ColumnScope.GroupTab(
    state: CareState, demo: Boolean, cloudGroup: GroupSnapshot?, isLeader: Boolean, notificationsEnabled: Boolean,
    onRequestNotifications: () -> Unit, onTestNotification: () -> Unit, onEditDog: ((String) -> Unit)?,
    controller: CareController, onExit: () -> Unit, onInvite: () -> Unit,
    onManageGroup: (() -> Unit)?, busy: Boolean,
    pushSettingsContent: (@Composable () -> Unit)? = null,
    onAddDog: (() -> Unit)? = null,
    onEditProfile: (() -> Unit)? = null,
    memberPhoto: (String) -> String? = { null },
    onOpenCareRequests: (() -> Unit)? = null,
) {
    val members = if (demo) listOf(state.nickname, stringResource(R.string.dogs_dad), stringResource(R.string.dogs_mom), stringResource(R.string.dogs_jihun))
        else cloudGroup?.members?.map { cloudGroup.memberName(it.user_id) }.orEmpty()
            .ifEmpty { listOf(state.nickname) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Row { state.pets.take(3).forEachIndexed { i, pet ->
            DogAvatar(pet.name, pet.id, 44.dp, Modifier.offset(x = (-12 * i).dp), ring = MaterialTheme.colorScheme.background)
        } }
        Column {
            Text(state.groupName, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp))
            Text(stringResource(R.string.dogs_group_member_and_dog_summary, pluralStringResource(R.plurals.dogs_group_member_count, members.size, members.size),
                pluralStringResource(R.plurals.dogs_group_dog_count, state.pets.size, state.pets.size)), style = MaterialTheme.typography.labelMedium,
                color = DogsTheme.colors.textTertiary)
        }
    }
    SectionHeader(stringResource(R.string.dogs_dog), count = state.pets.size)
    Column {
        state.pets.forEachIndexed { i, pet ->
            if (i > 0) ListDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (pet.photo.isNotBlank()) LocalPhoto(pet.photo, pet.name, Modifier.size(52.dp).clip(CircleShape))
                else DogAvatar(pet.name, pet.id, 52.dp)
                Text(pet.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                onEditDog?.let { edit -> TextLink(stringResource(R.string.dogs_edit_dog_profile), { edit(pet.id) }, trailing = DogsIcons.ChevronRight) }
            }
        }
    }
    onAddDog?.let { add -> SecondaryButton(stringResource(R.string.dogs_add_dog), add, Modifier.fillMaxWidth().testTag("add-dog"), enabled = !busy, icon = DogsIcons.Plus) }
    if (cloudGroup == null) TextLink(stringResource(R.string.dogs_revisit_setup), controller::startSetup)
    // Care requests are sent between the people listed here, so the entry sits on this section's header.
    SectionHeader(stringResource(R.string.dogs_family), count = members.size, action = onOpenCareRequests?.let { stringResource(R.string.dogs_care_requests) }, onAction = onOpenCareRequests,
        actionModifier = Modifier.testTag("open-care-requests"))
    Column {
        members.forEachIndexed { index, name ->
            if (index > 0) ListDivider()
            val member = cloudGroup?.members?.getOrNull(index)
            val leader = (cloudGroup == null && index == 0) || member?.role == "leader"
            val me = if (cloudGroup == null) index == 0 else member?.user_id == cloudGroup.user.id
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val photo = member?.user_id?.let(memberPhoto)
                if (photo != null) LocalPhoto(photo, stringResource(R.string.dogs_named_profile_photo_description, name), Modifier.size(40.dp).clip(CircleShape))
                else PersonAvatar(name, 40.dp)
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    if (me) Text(stringResource(R.string.dogs_me), Modifier.testTag("member-me"), style = MaterialTheme.typography.labelMedium,
                        color = DogsTheme.colors.textTertiary)
                }
                if (leader) Box(Modifier.clip(CircleShape).background(DogsTheme.colors.doneContainer).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(stringResource(R.string.dogs_owner), style = MaterialTheme.typography.labelSmall, color = DogsTheme.colors.onDoneContainer)
                }
            }
        }
    }
    if (cloudGroup == null || isLeader) {
        SecondaryButton(if (cloudGroup == null) stringResource(R.string.dogs_how_to_invite_family) else stringResource(R.string.dogs_invite_family), onInvite,
            Modifier.fillMaxWidth(), enabled = !busy, icon = DogsIcons.Plus)
    } else Text(stringResource(R.string.dogs_ask_the_owner_to_invite_family), style = MaterialTheme.typography.bodySmall,
        color = DogsTheme.colors.textTertiary)
    onManageGroup?.let { manage ->
        SecondaryButton(stringResource(R.string.dogs_manage_group), manage, Modifier.fillMaxWidth(), enabled = !busy)
    }
    Spacer(Modifier.height(24.dp))
}

// ---------------- Shared pieces ----------------

@Composable private fun PetFilters(pets: List<Pet>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DogChip(stringResource(R.string.dogs_all), selected.isBlank(), { onSelect("") })
        pets.forEach { DogChip(it.name, selected == it.id, { onSelect(it.id) }, dogId = it.id) }
    }
}

@Composable private fun PhotoGrid(photos: List<PetPhoto>, pets: List<Pet>, demo: Boolean, onClick: (PetPhoto) -> Unit) {
    if (photos.isEmpty()) {
        if (demo) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            pets.ifEmpty { listOf(Pet("sample", stringResource(R.string.dogs_demo))) }.let { list -> (0 until 3).map { list[it % list.size] } }.forEach { pet ->
                val (bg, fg) = dogTone(pet.id)
                Box(Modifier.weight(1f).aspectRatio(1f).clip(MaterialTheme.shapes.small).background(bg), contentAlignment = Alignment.Center) {
                    Icon(DogsIcons.Paw, stringResource(R.string.dogs_sample_dog_photo_description, pet.name), Modifier.size(28.dp), tint = fg.copy(alpha = .5f))
                }
            }
        } else Text(stringResource(R.string.dogs_no_photos_yet_add_your_first_memory), style = MaterialTheme.typography.bodyMedium,
            color = DogsTheme.colors.textTertiary)
    } else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        photos.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { photo ->
                    val name = pets.firstOrNull { it.id == photo.petId }?.name ?: stringResource(R.string.dogs_dog)
                    LocalPhoto(photo.path, stringResource(R.string.dogs_named_dog_photo_description, name), Modifier.weight(1f).aspectRatio(1f)
                        .clip(MaterialTheme.shapes.small).clickable { onClick(photo) })
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable fun LocalPhoto(path: String, description: String, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path)?.asImageBitmap() }
    }
    if (bitmap != null) Image(bitmap!!, description, modifier, contentScale = scale)
    else Box(modifier.background(DogsTheme.colors.photoPlaceholder), contentAlignment = Alignment.Center) {
        Icon(DogsIcons.Paw, description, Modifier.size(24.dp), tint = DogsTheme.colors.textTertiary)
    }
}

/**
 * Dark photo viewer (the only dark surface in the light theme). Uses the platform dialog width so it stays a
 * regular focusable dialog window for accessibility services and UI tests.
 */
@Composable
fun PhotoViewer(title: String, onClose: () -> Unit, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {},
                content: @Composable BoxScope.() -> Unit) {
    val c = DogsTheme.colors
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(c.viewer).padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(DogsIcons.Close, stringResource(R.string.dogs_close), tint = c.onViewer) }
                Column(Modifier.weight(1f)) {
                    Text(title, color = c.onViewer, style = MaterialTheme.typography.titleSmall)
                    if (subtitle != null) Text(subtitle, color = c.onViewerVariant, style = MaterialTheme.typography.labelMedium)
                }
                CompositionLocalProvider(LocalContentColor provides c.onViewer) { actions() }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 520.dp), contentAlignment = Alignment.Center, content = content)
        }
    }
}

@Composable private fun AddTaskDialog(pets: List<Pet>, selectedId: String, onDismiss: () -> Unit, onAdd: (String, String, String) -> Boolean) {
    var title by rememberSaveable { mutableStateOf("") }
    var time by rememberSaveable { mutableStateOf("19:00") }
    var petId by rememberSaveable {
        mutableStateOf(selectedId.ifBlank { pets.firstOrNull()?.id.orEmpty() })
    }
    var error by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(stringResource(R.string.dogs_new_task), style = MaterialTheme.typography.titleLarge) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            DogsTextField(stringResource(R.string.dogs_name), title, { title = it.take(40) }, placeholder = stringResource(R.string.dogs_e_g_evening_walk))
            DogsTextField(stringResource(R.string.dogs_time_optional), time, { time = it.take(5) }, placeholder = "19:30",
                helper = stringResource(R.string.dogs_use_24_hour_time_or_leave_blank),
                error = if (error) stringResource(R.string.dogs_enter_a_name_and_use_hh_mm) else null)
            Text(stringResource(R.string.dogs_dog), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DogChip(stringResource(R.string.dogs_todo_change_detail_shared), petId.isBlank(), { petId = "" })
                pets.forEach { pet -> DogChip(pet.name, petId == pet.id, { petId = pet.id }, dogId = pet.id) }
            }
            Text(stringResource(R.string.dogs_repeats_daily_use_the_care_log_for), style = MaterialTheme.typography.bodySmall,
                color = DogsTheme.colors.textTertiary)
        }
    }, confirmButton = { PrimaryButton(stringResource(R.string.dogs_save_task), { if (onAdd(title, time, petId)) onDismiss() else error = true }) },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dogs_cancel)) } })
}

// ---------------- Setup ----------------

@Composable fun SetupScreen(state: CareState, defaultNickname: String, ownerKey: String,
    notificationsEnabled: Boolean, onRequestNotifications: () -> Unit, onExit: () -> Unit,
    onFinish: (String, String, String, String, Set<String>) -> Boolean,
    saving: Boolean = false, saveError: String? = null, cloudSetup: Boolean = false, groupSetup: Boolean = false,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var nickname by rememberSaveable { mutableStateOf(state.nickname.ifBlank { defaultNickname }) }
    var group by rememberSaveable { mutableStateOf(state.groupName) }
    var pet by rememberSaveable { mutableStateOf(state.pets.firstOrNull()?.name.orEmpty()) }
    var photo by rememberSaveable { mutableStateOf(state.pets.firstOrNull()?.photo.orEmpty()) }
    var starters by rememberSaveable { mutableStateOf(starterSchedule.map { it.first }) }
    var error by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            try { photo = importLocalPhoto(context, uri, ownerKey); error = null }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = context.getString(R.string.dogs_setup_photo_read_failed) }
            finally { importing = false }
        }
    }
    val back = { if (!saving) { if (step > 0) step-- else onExit() } }
    BackHandler { back() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                BackTopBar("", onBack = back, enabled = !saving) {
                    Text("${step + 1} / 4", style = MaterialTheme.typography.labelLarge, color = DogsTheme.colors.textTertiary,
                        modifier = Modifier.padding(end = 16.dp))
                }
                LinearProgressIndicator(progress = { (step + 1) / 4f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    color = MaterialTheme.colorScheme.primary, trackColor = DogsTheme.colors.divider, drawStopIndicator = {})
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Text(listOf(stringResource(R.string.dogs_what_s_your_name), stringResource(R.string.dogs_meet_your_dog), stringResource(R.string.dogs_choose_daily_tasks), stringResource(R.string.dogs_get_care_reminders))[step],
                        style = MaterialTheme.typography.headlineMedium)
                    when (step) {
                        0 -> {
                            Text(stringResource(R.string.dogs_you_can_start_on_your_own_you), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            DogsTextField(stringResource(R.string.dogs_your_name), nickname, { nickname = it.take(20) }, fieldModifier = Modifier.testTag("setup-nickname"),
                                helper = stringResource(R.string.dogs_this_is_how_others_see_you))
                            DogsTextField(stringResource(R.string.dogs_group_name), group, { group = it.take(30) }, helper = stringResource(R.string.dogs_everyone_in_the_group_sees_this_name))
                            Text(if (groupSetup) stringResource(R.string.dogs_save_the_group_and_dog_as_the) else if (cloudSetup) stringResource(R.string.dogs_setup_is_saved_to_your_account_invites) else stringResource(R.string.dogs_setup_is_stored_on_this_device_only),
                                style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
                        }
                        1 -> {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(112.dp).clip(CircleShape).background(DogsTheme.colors.divider)
                                    .border(1.5.dp, DogsTheme.colors.controlOutline, CircleShape)
                                    .clickable(enabled = !importing) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                    contentAlignment = Alignment.Center) {
                                    if (photo.isNotBlank()) LocalPhoto(photo, stringResource(R.string.dogs_setup_dog_profile_photo), Modifier.fillMaxSize())
                                    else Icon(DogsIcons.Camera, stringResource(R.string.dogs_choose_profile_photo), tint = DogsTheme.colors.textTertiary)
                                }
                            }
                            TextLink(if (importing) stringResource(R.string.dogs_importing_photo) else stringResource(R.string.dogs_add_photo_optional), {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }, Modifier.fillMaxWidth(), enabled = !importing)
                            if (cloudSetup) Text(stringResource(R.string.dogs_this_photo_stays_on_this_device), style = MaterialTheme.typography.bodySmall,
                                color = DogsTheme.colors.textTertiary)
                            DogsTextField(stringResource(R.string.dogs_dog_s_name), pet, { pet = it.take(20) }, fieldModifier = Modifier.testTag("setup-pet"))
                        }
                        2 -> {
                            Text(stringResource(R.string.dogs_pick_any_tasks_you_want_add_more), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Column {
                                starterSchedule.forEachIndexed { i, (title, time) ->
                                    if (i > 0) ListDivider()
                                    val on = title in starters
                                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                        .clickable { starters = if (on) starters - title else starters + title },
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Checkbox(on, { starters = if (on) starters - title else starters + title },
                                            colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary))
                                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                        Text(time, style = MaterialTheme.typography.labelMedium, color = DogsTheme.colors.textTertiary)
                                    }
                                }
                            }
                        }
                        3 -> {
                            Text(stringResource(R.string.dogs_get_reminders_for_tasks_you_can_use),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (notificationsEnabled) stringResource(R.string.dogs_notifications_are_on) else stringResource(R.string.dogs_notifications_are_optional),
                                style = MaterialTheme.typography.labelLarge)
                            SecondaryButton(stringResource(R.string.dogs_enable_alerts), onRequestNotifications, Modifier.fillMaxWidth(), icon = DogsIcons.Bell)
                            Text(stringResource(R.string.dogs_you_can_change_alerts_in_settings_using), style = MaterialTheme.typography.bodySmall,
                                color = DogsTheme.colors.textTertiary)
                        }
                    }
                    (saveError ?: error)?.let {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(DogsIcons.Info, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton(if (step == 3) stringResource(R.string.dogs_go_to_home) else stringResource(R.string.dogs_next), {
                        when {
                            step == 0 && nickname.isBlank() -> error = context.getString(R.string.dogs_setup_caregiver_name_required)
                            step == 1 && pet.isBlank() -> error = context.getString(R.string.dogs_setup_dog_name_required)
                            step < 3 -> { error = null; step++ }
                            else -> if (!onFinish(nickname, group, pet, photo, starters.toSet())) error = context.getString(R.string.dogs_setup_invalid_details)
                        }
                    }, Modifier.fillMaxWidth().testTag("setup-next"), enabled = !importing, loading = saving)
                }
            }
        }
    }
}
