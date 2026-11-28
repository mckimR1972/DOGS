package com.teamdogs.dogs.group

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.firebase.firestore.FirebaseFirestoreException
import com.teamdogs.dogs.auth.SignedInUser
import com.teamdogs.dogs.prototype.*
import com.teamdogs.dogs.photos.*
import com.teamdogs.dogs.ui.components.*
import com.teamdogs.dogs.ui.theme.DogsTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.LocalDate
import java.util.UUID

data class GroupUiState(val snapshot: GroupSnapshot? = null, val initialized: Boolean = false,
    val busy: Boolean = false, val error: String? = null)

class GroupViewModel(private val repository: GroupRepository) : ViewModel() {
    private val mutable = MutableStateFlow(GroupUiState())
    val state = mutable.asStateFlow()
    init { refresh() }
    private fun run(action: suspend () -> GroupSnapshot?) {
        if (mutable.value.busy) return
        mutable.value = mutable.value.copy(busy = true, error = null)
        viewModelScope.launch {
            try { val result = withTimeout(65_000) { action() }
                mutable.value = GroupUiState(result, initialized = true)
            } catch (e: TimeoutCancellationException) {
                mutable.value = mutable.value.copy(busy = false, error = "서버 응답을 확인하지 못했어요. 새로고침 후 다시 확인해 주세요.")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val message = when ((e as? FirebaseFirestoreException)?.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> "이 작업의 권한이 없거나 그룹 소속이 변경됐어요. 새로고침해 주세요."
                    FirebaseFirestoreException.Code.UNAVAILABLE -> "서버에 연결하지 못했어요. 인터넷 연결을 확인해 주세요."
                    else -> groupActionError(e)
                }
                mutable.value = if ((e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED)
                    GroupUiState(error = message) else mutable.value.copy(busy = false, error = message)
            }
        }
    }
    fun refresh() = run { repository.load() }
    fun create(state: CareState) = run { repository.saveSetup(state) }
    fun toggle(id: String) {
        val snapshot = mutable.value.snapshot ?: return
        val completed = snapshot.logs.none { it.todo_id == id }
        run { repository.setCompleted(snapshot.group.id, id, snapshot.day, completed); repository.load() }
    }
    fun saveDog(dog: Dog) = run { repository.saveDog(dog); repository.load() }
}

@Composable
fun GroupApp(account: SignedInUser, notificationsEnabled: Boolean, onRequestNotifications: () -> Unit,
    onTestNotification: () -> Unit, onExit: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val modelStore = remember(account.uid) { ViewModelStore() }
    DisposableEffect(modelStore) { onDispose { modelStore.clear() } }
    val model = remember(modelStore) { ViewModelProvider(modelStore, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T =
            GroupViewModel(FirestoreGroupRepository(account)) as T
    })[GroupViewModel::class.java] }
    val ui by model.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, model) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) model.refresh() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val invites = remember(modelStore) { ViewModelProvider(modelStore, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T =
            GroupInviteViewModel(FirebaseGroupInviteRepository()) as T
    })[GroupInviteViewModel::class.java] }
    val management = remember(modelStore) { ViewModelProvider(modelStore, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T =
            GroupManagementViewModel(FirebaseGroupMembershipRepository()) as T
    })[GroupManagementViewModel::class.java] }
    val managementUi by management.state.collectAsStateWithLifecycle()
    var showManagement by remember { mutableStateOf(false) }
    val inviteUi by invites.state.collectAsStateWithLifecycle()
    var entry by rememberSaveable(account.uid) { mutableStateOf("choose") }
    var showInvite by remember { mutableStateOf(false) }
    val snapshot = ui.snapshot
    LaunchedEffect(snapshot?.group?.id) {
        if (snapshot != null) entry = "choose"
        showInvite = false
        showManagement = false
    }
    if (!ui.initialized) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets -> Column(Modifier.fillMaxSize().padding(insets).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
            Text("dogs", style = MaterialTheme.typography.displaySmall)
            RailMotif(Modifier.width(220.dp), filled = if (ui.busy) 2 else 0)
            if (ui.busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("우리 그룹 정보를 불러오고 있어요…", style = MaterialTheme.typography.bodyMedium)
            }
            ui.error?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                PrimaryButton("다시 시도", model::refresh, Modifier.fillMaxWidth())
            }
            TextLink("로그아웃", onExit)
        } }
        return
    }
    if (snapshot == null) {
        if (entry == "choose") {
            GroupEntryScreen({ entry = "create" }, { invites.clearPreview(); entry = "join" }, model::refresh, onExit)
            return
        }
        if (entry == "join") {
            JoinGroupScreen(account.name, inviteUi.copy(error = inviteUi.error ?: ui.error, busy = inviteUi.busy || ui.busy), invites::clearPreview, invites::preview,
                { name -> invites.join(name, model::refresh) }, model::refresh, { entry = "choose" })
            return
        }
        BackHandler { if (!ui.busy) entry = "choose" }
        val setupController = remember(account.uid) { CareController(LocalCareStore(context, "setup_${account.uid}"), false) }
        SetupScreen(setupController.state, account.name, "setup_${account.uid}", notificationsEnabled,
            onRequestNotifications, { if (!ui.busy) entry = "choose" }, onFinish = { nickname, group, pet, photo, starters ->
                val seed = setupController.prepareSetup(nickname, group, pet, photo, starters)
                if (seed == null || ui.busy) false else {
                    // Keep the setup draft and selected photo on this device until the group is created.
                    setupController.restore(seed)
                    model.create(seed); true
                }
            }, saving = ui.busy, saveError = ui.error, cloudSetup = true, groupSetup = true)
        return
    }
    val accountKey = "group_${account.uid}_${snapshot.group.id}"
    val controller = remember(accountKey) { CareController(LocalCareStore(context, accountKey), false) }
    val draft = remember(accountKey) { LocalCareStore(context, "setup_${account.uid}").load() }
    LaunchedEffect(snapshot) {
        val local = controller.state
        fun mapped(id: String) = stableId("${snapshot.group.id}:dog:$id")
        val localPhotos = if (local.ready) local.photos else draft?.photos.orEmpty().map { it.copy(petId = mapped(it.petId)) }
        controller.restore(CareState(ready = true, nickname = snapshot.user.name, groupName = snapshot.group.name,
            pets = snapshot.dogs.map { dog -> Pet(dog.id, dog.name,
                local.pets.find { it.id == dog.id }?.photo?.takeIf { it.isNotBlank() }
                    ?: draft?.pets?.find { mapped(it.id) == dog.id }?.photo.orEmpty()) },
            tasks = snapshot.todos.filter { it.isDue(LocalDate.parse(snapshot.day)) }.map { todo ->
                val log = snapshot.logs.find { it.todo_id == todo.id }
                CareTask(todo.id, todo.title, todo.due_at, todo.dog_id.orEmpty(),
                    if (log == null) listOf(todo.repeat_rule.label(), todo.note).filter { it.isNotBlank() }.joinToString(" · ") else "${snapshot.memberName(log.done_by)} · 완료 기록됨", log != null)
            }, photos = localPhotos.filter { photo -> snapshot.dogs.any { it.id == photo.petId } }, day = snapshot.day))
    }
    val photoModel = rememberPhotoModel(account.uid, snapshot.group.id)
    val todoModel = remember(modelStore) { ViewModelProvider(modelStore, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TodoEditorViewModel(FirestoreGroupRepository(account)) as T
    })[TodoEditorViewModel::class.java] }
    val todoUi by todoModel.state.collectAsStateWithLifecycle()
    var todoTarget by remember(snapshot.group.id) { mutableStateOf<TodoEditorTarget?>(null) }
    var showTodos by remember(snapshot.group.id) { mutableStateOf(false) }
    val canManageTodos = snapshot.group.leader_id == account.uid
    fun openTodo(todo: Todo, isNew: Boolean) {
        if (!canManageTodos || todoUi.saving) return
        todoModel.resetError(); showTodos = false; todoTarget = TodoEditorTarget(todo, isNew)
    }
    var editingDog by remember { mutableStateOf<Dog?>(null) }
    Column(Modifier.fillMaxSize()) {
        if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding(), color = MaterialTheme.colorScheme.primary,
            trackColor = DogsTheme.colors.divider)
        ui.error?.let { Banner(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), icon = DogsIcons.Info) {
            Text(it, style = MaterialTheme.typography.bodyMedium) } }
        PrototypeApp(accountKey, false, account.name, notificationsEnabled, onRequestNotifications, onTestNotification,
            onExit, controller, cloudGroup = snapshot, onToggleTask = model::toggle,
            onAddTodo = { openTodo(Todo(id = UUID.randomUUID().toString(), group_id = snapshot.group.id,
                dog_id = snapshot.dogs.firstOrNull()?.id, created_by = account.uid), true) },
            onEditTodo = { id -> snapshot.todos.find { it.id == id }?.let { openTodo(it, false) } },
            onManageTodos = { showTodos = true },
            onRefresh = model::refresh, onEditDog = { id -> editingDog = snapshot.dogs.find { it.id == id } }, cloudBusy = ui.busy,
            onManageGroup = { showManagement = true },
            onInvite = { showInvite = true; invites.manage(snapshot.group.id, "get") },
            albumContent = { PhotoAlbum(photoModel, snapshot) },
            recentPhotosContent = { selected, open -> RecentPhotos(photoModel, snapshot, selected.ifBlank { null }, open) },
            careHistoryContent = { selected, compact ->
                CareHistorySection(account, snapshot, selected, compact, model::refresh)
            })
    }
    if (showTodos && canManageTodos) TodoManagementDialog(snapshot,
        onEdit = { openTodo(it, false) }, onDismiss = { showTodos = false })
    todoTarget?.takeIf { canManageTodos }?.let { target ->
        TodoEditorDialog(target.todo, target.isNew, snapshot.dogs, todoUi,
            onDismiss = { if (!todoUi.saving) todoTarget = null },
            onSave = { draft -> todoModel.save(snapshot, draft, target.isNew) { todoTarget = null; model.refresh() } },
            onDelete = { todoModel.delete(snapshot, target.todo) { todoTarget = null; model.refresh() } })
    }
    if (showInvite && snapshot.group.leader_id == account.uid) GroupInviteDialog(inviteUi,
        { invites.manage(snapshot.group.id, it) }, { showInvite = false })
    if (showManagement) GroupManagementDialog(snapshot, managementUi,
        onChange = { action, target, close ->
            management.change(snapshot.group.id, action, target, close) {
                showManagement = false; showInvite = false; invites.clearPreview(); entry = "choose"
                if (action == "leave") {
                    // Private local drafts from a departed group must not reappear in a new group.
                    context.deleteSharedPreferences("dogs_prototype_$accountKey")
                    context.deleteSharedPreferences("dogs_prototype_setup_${account.uid}")
                    java.io.File(context.noBackupFilesDir, "photo_uploads/${account.uid}/${snapshot.group.id}").deleteRecursively()
                }
                model.refresh()
            }
        }, onRefresh = model::refresh, onDismiss = { showManagement = false })
    editingDog?.let { dog -> DogDialog(dog, onDismiss = { editingDog = null }, onSave = { model.saveDog(it); editingDog = null }) }
}

@Composable private fun DogDialog(dog: Dog, onDismiss: () -> Unit, onSave: (Dog) -> Unit) {
    var name by remember { mutableStateOf(dog.name) }
    var breed by remember { mutableStateOf(dog.breed) }
    var birth by remember { mutableStateOf(dog.birth.orEmpty()) }
    var weight by remember { mutableStateOf(dog.weight?.toString().orEmpty()) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        title = { Text("반려견 정보", style = MaterialTheme.typography.titleLarge) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            DogsTextField("이름", name, { name = it.take(20) }, isError = error && name.isBlank())
            DogsTextField("견종 (선택)", breed, { breed = it.take(60) })
            DogsTextField("생일 (선택)", birth, { birth = it.take(10) }, placeholder = "2021-03-14")
            DogsTextField("체중 kg (선택)", weight, { weight = it.take(8) }, placeholder = "3.2",
                error = if (error) "이름, 생일(YYYY-MM-DD) 또는 체중(0~200)을 확인해 주세요." else null)
        }
    }, confirmButton = { PrimaryButton("저장", {
        val parsedWeight = weight.toDoubleOrNull()
        val valid = name.isNotBlank() && (birth.isBlank() || runCatching { LocalDate.parse(birth) }.isSuccess) &&
            (weight.isBlank() || (parsedWeight != null && parsedWeight > 0 && parsedWeight <= 200))
        if (valid) onSave(dog.copy(name = name.trim(), breed = breed.trim(), birth = birth.ifBlank { null }, weight = parsedWeight)) else error = true
    }) }, dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } })
}
