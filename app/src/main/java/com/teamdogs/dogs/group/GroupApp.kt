package com.teamdogs.dogs.group

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.localized
import com.teamdogs.dogs.push.*
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

data class GroupUiState(val snapshot: GroupSnapshot? = null, val initialized: Boolean = false,
    val busy: Boolean = false, val error: String? = null, val syncing: Boolean = true)

class GroupViewModel(private val repository: GroupLiveRepository) : ViewModel() {
    private val mutable = MutableStateFlow(GroupUiState())
    val state = mutable.asStateFlow()
    private var observation: kotlinx.coroutines.Job? = null
    private var watchdog: kotlinx.coroutines.Job? = null
    private var writing = false
    private var active = false

    fun start() { active = true; if (observation?.isActive != true) refresh() }
    fun stop() {
        active = false
        observation?.cancel(); observation = null; watchdog?.cancel()
        mutable.value = mutable.value.copy(syncing = true)
    }
    fun refresh() {
        if (!active) return
        observation?.cancel(); watchdog?.cancel()
        mutable.value = mutable.value.copy(busy = writing || !mutable.value.initialized, syncing = true, error = null)
        watchdog = viewModelScope.launch {
            kotlinx.coroutines.delay(25_000)
            if (!mutable.value.initialized) mutable.value = mutable.value.copy(busy = writing,
                error = localized("서버 연결을 기다리고 있어요. 인터넷 연결을 확인하거나 다시 시도해 주세요.", "Waiting for the server. Check your connection or try again."))
        }
        observation = viewModelScope.launch {
            repository.observe().retryWhen { error, attempt ->
                if (error is CancellationException) throw error
                val denied = error is FirebaseFirestoreException && error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                mutable.value = if (denied) GroupUiState(busy = writing, error = localized("그룹 소속을 다시 확인하고 있어요.", "Checking group membership…"))
                    else mutable.value.copy(busy = writing, syncing = true, error = localized("실시간 연결을 다시 시도하고 있어요.", "Reconnecting to live updates…"))
                kotlinx.coroutines.delay(minOf(1_000L * (attempt + 1), 10_000L))
                true
            }.collect { update ->
                val previous = mutable.value.snapshot?.takeIf { update.loading && it.group.id == update.groupId }
                mutable.value = GroupUiState(update.snapshot ?: previous, initialized = !update.loading || previous != null,
                    busy = writing || (update.loading && previous == null), syncing = update.fromCache || update.loading)
                if (!update.loading) watchdog?.cancel()
            }
        }
    }
    /**
     * [onResult] is called once: null when the write went through, otherwise the sentence to show.
     * The screen-wide [GroupUiState.error] is replaced by the next live snapshot, so a dialog that must keep
     * its own failure on screen reads it from this callback instead.
     */
    private fun write(onResult: (String?) -> Unit = {}, action: suspend () -> Unit) {
        if (mutable.value.syncing) { onResult(localized("연결을 확인하고 있어요. 잠시 후 다시 시도해 주세요.", "Checking connection. Try again shortly.")); return }
        if (writing) { onResult(localized("다른 저장을 마무리하고 있어요. 잠시 후 다시 시도해 주세요.", "Finishing another save. Try again shortly.")); return }
        writing = true
        mutable.value = mutable.value.copy(busy = true, error = null)
        viewModelScope.launch {
            var failure: String? = null
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val message = if (e is UserFacingException) e.message else when ((e as? FirebaseFirestoreException)?.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> localized("이 작업의 권한이 없거나 그룹 소속이 변경됐어요.", "You don’t have permission or your membership changed.")
                    FirebaseFirestoreException.Code.UNAVAILABLE -> localized("서버에 연결하지 못했어요. 인터넷 연결을 확인해 주세요.", "Can’t reach the server. Check your connection.")
                    else -> groupActionError(e)
                }
                mutable.value = mutable.value.copy(error = message)
                failure = message ?: localized("저장하지 못했어요. 잠시 후 다시 시도해 주세요.", "Could not save. Try again shortly.")
            } finally {
                writing = false; mutable.value = mutable.value.copy(busy = false)
            }
            onResult(failure)
        }
    }
    fun create(state: CareState) = write { repository.saveSetup(state) }
    // Intent comes from the displayed row, not a freshly toggled server value.
    fun complete(groupId: String, day: String, id: String, completed: Boolean) {
        val snapshot = mutable.value.snapshot ?: return
        if (snapshot.group.id != groupId || snapshot.day != day) return
        write { repository.setCompleted(groupId, id, day, completed) }
    }
    fun addDog(dog: Dog, onResult: (String?) -> Unit = {}) = write(onResult) { repository.addDog(dog) }
    fun saveDog(dog: Dog, onResult: (String?) -> Unit = {}) = write(onResult) { repository.saveDog(dog) }
    fun updateMyName(groupId: String, name: String, onResult: (String?) -> Unit = {}) =
        write(onResult) { repository.updateMyName(groupId, name) }
    /** Runs another repository action (profile photos) with the same busy/error handling. */
    fun perform(action: suspend () -> Unit) = write(action = action)
    fun deleteDog(groupId: String, dogId: String, onResult: (String?) -> Unit = {}) = write(onResult) {
        try { repository.deleteDog(groupId, dogId) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            // The server removes the dog first and tidies up its photo afterwards, so the call can fail although the dog
            // is already gone. If the server's own list no longer has it, there is nothing to retry.
            val now = mutable.value
            val gone = !now.syncing && now.snapshot?.let { it.group.id == groupId && it.dogs.none { dog -> dog.id == dogId } } == true
            if (!gone) throw e
        }
    }
}

/**
 * One edit dialog's request to the server. The dialog stays open until the answer arrives and closes only on success.
 * An answer that comes back after the dialog was closed or reopened belongs to an older request and is dropped.
 */
internal class DialogRequest {
    var saving by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var token = 0
    /** Call when the dialog opens or closes. */
    fun reset() { token++; saving = false; error = null }
    /** Marks a request as sent and returns the callback to hand to the view model. */
    fun start(onSuccess: () -> Unit): (String?) -> Unit {
        val mine = ++token
        saving = true; error = null
        return { failure ->
            if (mine == token) { saving = false; if (failure == null) onSuccess() else error = failure }
        }
    }
}

/**
 * True when the dog being edited is no longer in the group, so its dialog has nothing left to edit.
 * Checked against the live list because the delete call can report an error after the delete itself committed,
 * and because another member may remove the dog meanwhile. Only a list the server confirmed counts
 * ([serverConfirmed]): a cached list that happens to lack the dog must not throw away what was typed.
 * A dog that is still being added is never "gone".
 */
internal fun dogDialogGone(isNew: Boolean, dogId: String, dogs: List<Dog>, serverConfirmed: Boolean): Boolean =
    !isNew && serverConfirmed && dogs.none { it.id == dogId }

@Composable
fun GroupApp(account: SignedInUser, notificationsEnabled: Boolean, onRequestNotifications: () -> Unit,
    onTestNotification: () -> Unit, onExit: () -> Unit,
    pendingPush: PushTarget? = null, onPushConsumed: () -> Unit = {}) {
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
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) model.start()
            if (event == Lifecycle.Event.ON_STOP) model.stop()
        }
        owner.lifecycle.addObserver(observer)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.start()
        onDispose { owner.lifecycle.removeObserver(observer); model.stop() }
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
    LaunchedEffect(account.uid,snapshot?.group?.id,ui.syncing,ui.initialized) {
        if(ui.initialized && !ui.syncing)PushManager.get(context).updateGroup(account.uid,snapshot?.group?.id)
    }
    LaunchedEffect(pendingPush,ui.initialized,snapshot?.group?.id,ui.syncing) {
        if(pendingPush!=null && ui.initialized && !ui.syncing && (pendingPush.uid!=account.uid || snapshot==null)) {
            android.widget.Toast.makeText(context,localized("현재 계정·그룹에서 열 수 없는 알림이에요.", "This alert is unavailable for this account or group."),android.widget.Toast.LENGTH_SHORT).show()
            onPushConsumed()
        }
    }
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
                Text(stringResource(R.string.dogs_loading_your_group), style = MaterialTheme.typography.bodyMedium)
            }
            ui.error?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                PrimaryButton(stringResource(R.string.dogs_retry), model::refresh, Modifier.fillMaxWidth())
            }
            TextLink(stringResource(R.string.dogs_sign_out), onExit)
        } }
        return
    }
    if (snapshot == null) {
        if (entry == "choose") {
            GroupEntryScreen({ entry = "create" }, { invites.clearPreview(); entry = "join" }, onExit)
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
    val profiles = remember(accountKey) { FirebaseProfilePhotoRepository(context, account.uid, snapshot.group.id) }
    val profileFiles = remember(accountKey) { mutableStateMapOf<String, String>() }
    val profilePaths = (snapshot.dogs.map { it.photo } + snapshot.members.map { it.photo }).filter { it.isNotBlank() }.toSet()
    LaunchedEffect(profilePaths) {
        for (path in profilePaths) if (path !in profileFiles) {
            try { profileFiles[path] = profiles.localFile(path) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { } // Shown as the initial avatar; retried on the next snapshot.
        }
    }
    fun profileFile(path: String): String? = path.takeIf { it.isNotBlank() }?.let { profileFiles[it] }
    val downloaded = profileFiles.toMap()
    LaunchedEffect(snapshot, downloaded) {
        val local = controller.state
        fun mapped(id: String) = stableId("${snapshot.group.id}:dog:$id")
        val localPhotos = if (local.ready) local.photos else draft?.photos.orEmpty().map { it.copy(petId = mapped(it.petId)) }
        controller.restore(CareState(ready = true, nickname = snapshot.user.name, groupName = snapshot.group.name,
            // A shared photo wins. Older device-only photos from setup still show on that device.
            pets = snapshot.dogs.map { dog -> Pet(dog.id, dog.name,
                if (dog.photo.isNotBlank()) downloaded[dog.photo].orEmpty()
                else local.pets.find { it.id == dog.id }?.photo?.takeIf { it.isNotBlank() && !profiles.isCached(it) }
                    ?: draft?.pets?.find { mapped(it.id) == dog.id }?.photo.orEmpty()) },
            tasks = snapshot.todos.filter { it.isDue(LocalDate.parse(snapshot.day)) }.map { todo ->
                val log = snapshot.logs.find { it.todo_id == todo.id }
                CareTask(todo.id, todo.title, todo.due_at, todo.dog_id.orEmpty(),
                    if (log == null) listOf(todo.repeat_rule.label(), todo.note).filter { it.isNotBlank() }.joinToString(", ") else localized("${snapshot.memberName(log.done_by)} 완료", "Done by ${snapshot.memberName(log.done_by)}"), log != null)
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
    val changeModel = remember(modelStore) { ViewModelProvider(modelStore, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TodoChangeViewModel(FirebaseTodoChangeRepository()) as T
    })[TodoChangeViewModel::class.java] }
    val changeUi by changeModel.state.collectAsStateWithLifecycle()
    var proposalTarget by remember(snapshot.group.id) { mutableStateOf<Todo?>(null) }
    var showProposalPicker by remember(snapshot.group.id) { mutableStateOf(false) }
    var showChangeInbox by remember(snapshot.group.id) { mutableStateOf(false) }
    var selectedChange by remember(snapshot.group.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(canManageTodos) { if(canManageTodos) { proposalTarget=null;showProposalPicker=false } }
    val careStore = remember(accountKey) { ViewModelStore() }
    DisposableEffect(careStore) { onDispose { careStore.clear() } }
    val careModel = remember(careStore) { ViewModelProvider(careStore, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T =
            CareInboxViewModel(FirebaseCareInboxRepository(account.uid,snapshot.group.id)) as T
    })[CareInboxViewModel::class.java] }
    val careState by careModel.state.collectAsStateWithLifecycle()
    val careUi = careState.copy(syncing=careState.syncing||ui.syncing)
    DisposableEffect(owner,careModel){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_START)careModel.start();if(event==Lifecycle.Event.ON_STOP)careModel.stop()}
        owner.lifecycle.addObserver(observer)
        if(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))careModel.start()
        onDispose{owner.lifecycle.removeObserver(observer);careModel.stop()}
    }
    var carePage by remember(accountKey){mutableStateOf("")}
    var careListReceived by remember(accountKey){mutableStateOf(true)}
    var careSelected by remember(accountKey){mutableStateOf<String?>(null)}
    var careInitialTodo by remember(accountKey){mutableStateOf<String?>(null)}
    var noticeInfo by remember(accountKey){mutableStateOf<String?>(null)}
    val noticeScope = rememberCoroutineScope()
    fun openRequests(){careModel.clearMessage();careListReceived=true;carePage="list";careSelected=null}
    fun openNotification(notice:Notification){
        if(notice.group_id!=snapshot.group.id){noticeInfo=localized("이전 그룹의 알림이에요. 현재는 상세 내용을 열 수 없어요.", "This alert is from a previous group. Details are unavailable.");return}
        careModel.read(notice)
        when(notice.type){
            "care_request","care_result" -> if(careUi.data.requests.any{it.id==notice.ref_id}){careSelected=notice.ref_id;carePage="detail"}else{noticeInfo=localized("요청을 찾을 수 없어요. 연결 상태를 확인해 주세요.", "Request not found. Check your connection.")}
            "change_request","change_result" -> if(snapshot.changes.any{it.id==notice.ref_id}){carePage="";selectedChange=notice.ref_id;changeModel.clearMessage()}else{noticeInfo=localized("제안을 찾을 수 없어요.", "Suggestion not found.")}
            "todo_created","todo_changed" -> snapshot.todos.find{it.id==notice.ref_id}?.let{todo->noticeInfo=listOf(todo.title,todo.scheduleText(),todo.note).filter{it.isNotBlank()}.joinToString("\n")}?:run{noticeInfo=localized("이미 삭제된 일정이에요.", "This schedule was deleted.")}
            "todo_due" -> {
                val todo=snapshot.todos.find{it.id==notice.ref_id}
                val day=notice.occurrence_day.ifBlank{snapshot.day}
                fun show(log:TodoLog?){noticeInfo=dueNoticeText(todo,log,day,log?.let{snapshot.memberName(it.done_by)},
                    log?.done_at?.let{doneTime(it,snapshot.group.timezone)},today=snapshot.day)}
                // Today's logs are already live; an older occurrence is read once from the server.
                if(day==snapshot.day)show(snapshot.logs.find{it.todo_id==notice.ref_id})
                else noticeScope.launch{
                    val log=try{FirebaseFirestore.getInstance().document("groups/${snapshot.group.id}/todoLogs/${logId(notice.ref_id,day)}")
                        .get(Source.SERVER).awaitGroup().toObject(TodoLog::class.java)}catch(e:CancellationException){throw e}catch(_:Exception){null}
                    show(log)
                }
            }
            else -> noticeInfo="${systemMessage(notice.title)}\n${notice.displayBody()}"
        }
    }
    LaunchedEffect(pendingPush,accountKey,ui.syncing,careUi.syncing) {
        val target=pendingPush ?: return@LaunchedEffect
        if(ui.syncing || careUi.syncing || target.uid!=account.uid)return@LaunchedEffect
        try {
            val notice=FirebaseFirestore.getInstance().document("users/${account.uid}/notifications/${target.notificationId}")
                .get(Source.SERVER).awaitGroup().toObject(Notification::class.java)
            if(notice==null)noticeInfo=localized("알림을 찾을 수 없어요.", "Notification not found.") else openNotification(notice.copy(id=target.notificationId))
            onPushConsumed()
        }catch(e:CancellationException){throw e}
        catch(_:Exception){carePage="notifications";noticeInfo=localized("알림을 열지 못했어요. 인터넷 연결 후 알림함에서 다시 확인해 주세요.", "Reconnect and open this notification from your inbox.");onPushConsumed()}
    }
    var editingProfile by remember(snapshot.group.id) { mutableStateOf(false) }
    var editingDog by remember(snapshot.group.id) { mutableStateOf<Pair<Dog, Boolean>?>(null) } // dog to isNew
    val dogRequest = remember(snapshot.group.id) { DialogRequest() }
    val profileRequest = remember(snapshot.group.id) { DialogRequest() }
    Column(Modifier.fillMaxSize()) {
        if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding(), color = MaterialTheme.colorScheme.primary,
            trackColor = DogsTheme.colors.divider)
        if (ui.syncing && ui.error == null) Banner(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), icon = DogsIcons.Info) {
            Text(stringResource(R.string.dogs_checking_connection_showing_saved_data), style = MaterialTheme.typography.bodyMedium)
        }
        ui.error?.let { Banner(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), icon = DogsIcons.Info) {
            Text(it, style = MaterialTheme.typography.bodyMedium) } }
        PrototypeApp(accountKey, false, account.name, notificationsEnabled, onRequestNotifications, onTestNotification,
            onExit, controller, cloudGroup = snapshot, onSetTaskCompleted = { id, completed -> model.complete(snapshot.group.id, snapshot.day, id, completed) },
            onAddTodo = { openTodo(Todo(id = UUID.randomUUID().toString(), group_id = snapshot.group.id,
                dog_id = snapshot.dogs.firstOrNull()?.id, created_by = account.uid), true) },
            onEditTodo = { id -> snapshot.todos.find { it.id == id }?.let { openTodo(it, false) } },
            onManageTodos = { showTodos = true },
            onProposeTodo = { if(!canManageTodos && !ui.syncing) { changeModel.clearMessage();showProposalPicker=true } },
            onReviewChanges = { changeModel.clearMessage();showChangeInbox=true },
            onOpenCareRequests = ::openRequests,
            onRequestCare = {id->careModel.clearMessage();careInitialTodo=id;carePage="compose"},
            onOpenNotifications = {careModel.clearMessage();carePage="notifications"}, unreadNotifications=careUi.data.unread,
            receivedRequestsContent = {CareHomeRequests(snapshot,careUi,::openRequests,{careSelected=it;carePage="detail"},{request,accepted->if(!ui.syncing)careModel.respond(snapshot,request,accepted)})},
            pendingChangeCount = snapshot.changes.count { it.status=="pending" && (canManageTodos || it.proposer_id==account.uid) },
            onRefresh = model::refresh, onEditDog = { id -> dogRequest.reset(); editingDog = snapshot.dogs.find { it.id == id }?.let { it to false } }, cloudBusy = ui.busy || ui.syncing,
            onAddDog = { dogRequest.reset(); editingDog = Dog(id = UUID.randomUUID().toString(), group_id = snapshot.group.id) to true },
            onEditProfile = { profileRequest.reset(); editingProfile = true },
            memberPhoto = { uid -> profileFile(snapshot.members.find { it.user_id == uid }?.photo.orEmpty()) },
            onManageGroup = { showManagement = true },
            onInvite = { showInvite = true; invites.manage(snapshot.group.id, "get") },
            pushSettingsContent = { PushSettings() },
            albumContent = { PhotoAlbum(photoModel, snapshot) },
            recentPhotosContent = { selected, open -> RecentPhotos(photoModel, snapshot, selected.ifBlank { null }, open) },
            careHistoryContent = { selected, compact ->
                CareHistorySection(account, snapshot, selected, compact, {})
            })
    }
    when(carePage){
        "list" -> CareRequestList(snapshot,careUi,{careModel.clearMessage();careInitialTodo=null;carePage="compose"},{careSelected=it;careModel.clearMessage();carePage="detail"},{carePage=""},receivedInitially=careListReceived,onTabChange={careListReceived=it})
        "compose" -> CareRequestEditor(snapshot,careUi,careInitialTodo,{to,content,day,todo->if(!ui.syncing)careModel.send(snapshot,to,content,day,todo){careListReceived=false;carePage="list"}},{carePage="list"})
        "detail" -> careUi.data.requests.find{it.id==careSelected}?.let{CareRequestDetail(snapshot,it,careUi,{accepted->if(!ui.syncing)careModel.respond(snapshot,it,accepted)},{carePage="list"})}
            ?: InboxPage(stringResource(R.string.dogs_care_requests),{carePage="list"}){Text(stringResource(R.string.dogs_request_not_found_check_your_group_and))}
        "notifications" -> NotificationInbox(careUi,snapshot.group.id,::openNotification,careModel::more,{carePage=""},timezone=snapshot.group.timezone)
    }
    noticeInfo?.let{message->AlertDialog(onDismissRequest={noticeInfo=null},title={Text(stringResource(R.string.dogs_care_updates))},text={Text(message)},confirmButton={TextButton(onClick={noticeInfo=null}){Text(stringResource(R.string.dogs_confirm))}})}
    if (showTodos && canManageTodos) TodoManagementDialog(snapshot,
        onEdit = { openTodo(it, false) }, onDismiss = { showTodos = false })
    todoTarget?.takeIf { canManageTodos }?.let { target ->
        TodoEditorDialog(target.todo, target.isNew, snapshot.dogs, todoUi,
            onDismiss = { if (!todoUi.saving) todoTarget = null },
            onSave = { draft -> if (!ui.syncing) todoModel.save(snapshot, draft, target.isNew) { todoTarget = null } },
            onDelete = { if (!ui.syncing) todoModel.delete(snapshot, target.todo) { todoTarget = null } })
    }
    if(showProposalPicker && !canManageTodos) TodoManagementDialog(snapshot,
        onEdit={showProposalPicker=false;proposalTarget=it}, onDismiss={showProposalPicker=false}, proposal=true)
    proposalTarget?.takeIf{!canManageTodos}?.let { original ->
        var reason by rememberSaveable(snapshot.group.id,original.id) { mutableStateOf("") }
        TodoEditorDialog(original,false,snapshot.dogs,
            TodoEditorState(changeUi.busy,changeUi.error ?: if(ui.syncing) stringResource(R.string.dogs_check_your_connection_and_send_again) else null),
            onDismiss={if(!changeUi.busy)proposalTarget=null},
            onSave={draft->if(!ui.syncing)changeModel.propose(snapshot,original,draft,reason){proposalTarget=null;showChangeInbox=true}},
            onDelete={},proposal=true,extraContent={DogsTextField(stringResource(R.string.dogs_reason_optional),reason,{reason=it.take(500)},
                enabled=!changeUi.busy,fieldModifier=Modifier.testTag("change-reason"))})
    }
    if(showChangeInbox) TodoChangeInbox(snapshot,changeUi,
        onSelect={selectedChange=it.id;showChangeInbox=false;changeModel.clearMessage()},onDismiss={showChangeInbox=false})
    snapshot.changes.find{it.id==selectedChange}?.let { request ->
        TodoChangeDetail(snapshot,request,changeUi,canRespond=!ui.syncing,
            onResolve={approve->if(!ui.syncing)changeModel.resolve(snapshot,request,approve){selectedChange=null;showChangeInbox=true}},
            onDismiss={selectedChange=null;showChangeInbox=true})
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
    editingDog?.let { (dog, isNew) ->
        val closeDog = { dogRequest.reset(); editingDog = null }
        val canDelete = !isNew && canManageTodos && snapshot.dogs.size > 1
        val current = snapshot.dogs.find { it.id == dog.id }
        if (dogDialogGone(isNew, dog.id, snapshot.dogs, serverConfirmed = !ui.syncing)) LaunchedEffect(dog.id) { closeDog() }
        else DogDialog(dog, isNew, canDelete, linkedTodos = snapshot.todos.count { it.dog_id == dog.id },
            photo = if (isNew || current == null) null else ProfilePhotoState(profileFile(current.photo), current.photo.isNotBlank(), ui.busy || ui.syncing,
                onPick = { uri -> model.perform { profiles.upload(uri, dog.id) } }, onRemove = { model.perform { profiles.remove(dog.id) } }),
            onDismiss = closeDog,
            onSave = { edited -> dogRequest.start(closeDog).let { if (isNew) model.addDog(edited, it) else model.saveDog(edited, it) } },
            onDelete = { model.deleteDog(snapshot.group.id, dog.id, dogRequest.start(closeDog)) },
            deleteHint = when {
                isNew -> null
                !canManageTodos -> stringResource(R.string.dogs_only_the_group_owner_can_remove_a)
                snapshot.dogs.size <= 1 -> stringResource(R.string.dogs_your_group_needs_at_least_one_dog)
                else -> null
            }, saving = dogRequest.saving, blocked = ui.busy || ui.syncing, error = dogRequest.error)
    }
    if (editingProfile) {
        val me = snapshot.members.find { it.user_id == account.uid }
        val closeProfile = { profileRequest.reset(); editingProfile = false }
        MyProfileDialog(snapshot.user.name, ProfilePhotoState(profileFile(me?.photo.orEmpty()), !me?.photo.isNullOrBlank(), ui.busy || ui.syncing,
            onPick = { uri -> model.perform { profiles.upload(uri, null) } }, onRemove = { model.perform { profiles.remove(null) } }),
            onSaveName = { model.updateMyName(snapshot.group.id, it, profileRequest.start(closeProfile)) }, onDismiss = closeProfile,
            saving = profileRequest.saving, blocked = ui.busy || ui.syncing, error = profileRequest.error)
    }
}

/** Progress and failure lines for an edit dialog that stays open until the server answers. */
@Composable internal fun DialogRequestStatus(saving: Boolean, blocked: Boolean, error: String?) {
    val quiet = DogsTheme.colors.textTertiary
    when {
        // Closing the dialog does not cancel what was already sent, so say so instead of offering "취소".
        saving -> Text(stringResource(R.string.dogs_processing_you_can_close_this_window), style = MaterialTheme.typography.bodySmall, color = quiet)
        blocked -> Text(stringResource(R.string.dogs_wait_for_the_connection_check_or_previous), style = MaterialTheme.typography.bodySmall, color = quiet)
    }
    if (error != null) Text(error, Modifier.testTag("dialog-error"), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error)
}

/**
 * [saving]: this dialog's own request is on its way. [blocked]: the group is reconnecting or busy with another write,
 * so nothing can be sent yet. [error]: why this dialog's last request failed. Closing is always allowed.
 */
@Composable internal fun DogDialog(dog: Dog, isNew: Boolean, canDelete: Boolean, linkedTodos: Int, photo: ProfilePhotoState?,
    onDismiss: () -> Unit, onSave: (Dog) -> Unit, onDelete: () -> Unit, deleteHint: String?,
    saving: Boolean = false, blocked: Boolean = false, error: String? = null) {
    // Kept above the delete confirmation so what was typed is still there when the confirmation is cancelled or fails.
    var name by remember { mutableStateOf(dog.name) }
    var breed by remember { mutableStateOf(dog.breed) }
    var birth by remember { mutableStateOf(dog.birth.orEmpty()) }
    var weight by remember { mutableStateOf(dog.weight?.toString().orEmpty()) }
    var invalid by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // While a request is out, the fields are locked: a later edit would otherwise be dropped when the dialog closes.
    val editable = !saving
    AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(if (isNew) stringResource(R.string.dogs_add_dog) else stringResource(R.string.dogs_dog_profile), style = MaterialTheme.typography.titleLarge) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (photo != null) ProfilePhotoEditor(dog.name, photo, dogId = dog.id)
            else if (isNew) Text(stringResource(R.string.dogs_you_can_add_a_photo_later_in), style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary)
            DogsTextField(stringResource(R.string.dogs_name), name, { name = it.take(20) }, enabled = editable, isError = invalid && name.isBlank())
            DogsTextField(stringResource(R.string.dogs_breed_optional), breed, { breed = it.take(60) }, enabled = editable)
            DogsTextField(stringResource(R.string.dogs_birthday_optional), birth, { birth = it.take(10) }, enabled = editable, placeholder = "2021-03-14")
            DogsTextField(stringResource(R.string.dogs_weight_in_kg_optional), weight, { weight = it.take(8) }, enabled = editable, placeholder = "3.2",
                error = if (invalid) stringResource(R.string.dogs_check_the_name_birthday_yyyy_mm_dd) else null)
            if (canDelete) TextLink(stringResource(R.string.dogs_remove_dog), { confirmDelete = true }, Modifier.testTag("delete-dog"), enabled = !saving && !blocked,
                color = MaterialTheme.colorScheme.error, trailing = DogsIcons.Trash)
            else deleteHint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = DogsTheme.colors.textTertiary) }
            DialogRequestStatus(saving, blocked, error)
        }
    }, confirmButton = { PrimaryButton(if (isNew) stringResource(R.string.dogs_add) else stringResource(R.string.dogs_save), {
        val parsedWeight = weight.toDoubleOrNull()
        val valid = name.isNotBlank() && (birth.isBlank() || runCatching { LocalDate.parse(birth) }.isSuccess) &&
            (weight.isBlank() || (parsedWeight != null && parsedWeight > 0 && parsedWeight <= 200))
        if (valid) { invalid = false; onSave(dog.copy(name = name.trim(), breed = breed.trim(), birth = birth.ifBlank { null }, weight = parsedWeight)) }
        else invalid = true
    }, Modifier.testTag("save-dog"), enabled = !saving && !blocked) },
        dismissButton = { TextButton(onClick = onDismiss, Modifier.testTag("close-dog")) { Text(if (saving) stringResource(R.string.dogs_close) else stringResource(R.string.dogs_cancel)) } })
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, containerColor = MaterialTheme.colorScheme.background,
        title = { Text(localized("${dog.name.withObjectParticle()} 삭제할까요?", "Remove ${dog.name}?"), style = MaterialTheme.typography.titleLarge) },
        text = { Text(listOfNotNull(
            if (linkedTodos > 0) localized("${dog.name}의 돌봄 일정 ${linkedTodos}개도 함께 삭제돼요.", "Schedules to delete for ${dog.name}: $linkedTodos.") else null,
            stringResource(R.string.dogs_tagged_photos_move_to_shared_past_care),
            stringResource(R.string.dogs_this_can_t_be_undone)).joinToString("\n"), style = MaterialTheme.typography.bodyMedium) },
        // The connection can drop while this confirmation is open; a delete that cannot be sent stays unavailable.
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }, Modifier.testTag("confirm-delete-dog"),
            enabled = !saving && !blocked, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
            Text(stringResource(R.string.dogs_delete)) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }, Modifier.testTag("cancel-delete-dog")) { Text(stringResource(R.string.dogs_cancel)) } })
}
