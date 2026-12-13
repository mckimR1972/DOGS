package com.teamdogs.dogs.group

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.LocalizedMessage
import com.teamdogs.dogs.AppLanguage
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.Timestamp
import com.teamdogs.dogs.auth.SignedInUser
import com.teamdogs.dogs.ui.components.*
import com.teamdogs.dogs.ui.theme.DogsTheme
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.retryWhen
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.UUID

data class CareHistoryState(val day:String, val items:List<CareHistoryItem> = emptyList(), val loading:Boolean=false,
    val saving:Boolean=false, val error:LocalizedMessage?=null, val syncing:Boolean=true)
class CareHistoryViewModel(private val repository:CareHistoryRepository, private val group:Group) : ViewModel() {
    private val mutable=MutableStateFlow(CareHistoryState(group.today()))
    val state=mutable.asStateFlow()
    private var readJob:Job?=null
    private var active=false
    fun start() { active=true;if(readJob?.isActive != true) refresh() }
    fun stop() { active=false;readJob?.cancel();readJob=null;mutable.value=mutable.value.copy(syncing=true) }
    fun selectDay(day:String) {
        LocalDate.parse(day)
        if(day==mutable.value.day)return
        mutable.value=mutable.value.copy(day=day,items=emptyList());refresh()
    }
    fun refresh() {
        if(!active)return
        readJob?.cancel();val day=mutable.value.day
        mutable.value=mutable.value.copy(loading=true,syncing=true,error=null)
        readJob=viewModelScope.launch {
            repository.observeCareHistory(group.id,day,group.timezone).retryWhen { e, attempt ->
                if(e is CancellationException)throw e
                mutable.value=mutable.value.copy(items=emptyList(),loading=false,syncing=true,error=LocalizedMessage("돌봄 기록 연결을 다시 시도하고 있어요.", "Reconnecting to care history…"))
                delay(minOf(1_000L*(attempt+1),10_000L));true
            }.collect { result ->
                mutable.value=mutable.value.copy(items=result.value,loading=false,syncing=result.fromCache,
                    error=if(result.fromCache)LocalizedMessage("연결 확인 중이에요. 최근 저장된 기록이에요.", "Checking connection. Showing saved records.") else null)
            }
        }
    }
    fun save(record:CareRecord,onSuccess:()->Unit)=write {
        repository.saveCareRecord(record)
        val day=record.done_at!!.toDate().toInstant().atZone(ZoneId.of(group.timezone)).toLocalDate().toString()
        selectDay(day);onSuccess()
    }
    fun remove(item:CareHistoryItem,onSuccess:()->Unit)=write {
        if(item.todoId==null) repository.deleteCareRecord(group.id,item.id)
        else repository.setCompleted(group.id,item.todoId,item.day,false)
        onSuccess()
    }
    private fun write(action:suspend()->Unit) {
        if(mutable.value.saving || mutable.value.syncing)return
        mutable.value=mutable.value.copy(saving=true,error=null)
        viewModelScope.launch {
            try {withTimeout(25_000){action()};mutable.value=mutable.value.copy(saving=false)}
            catch(e:CancellationException){if(e is TimeoutCancellationException) writeError() else throw e}
            catch(_:Exception){writeError()}
        }
    }
    private fun writeError(){mutable.value=mutable.value.copy(saving=false,error=LocalizedMessage("저장을 확인하지 못했어요. 권한과 연결을 확인한 뒤 다시 시도해 주세요.", "Could not confirm the save. Check permissions and your connection, then try again."))}
}
@Composable fun CareHistorySection(account:SignedInUser,snapshot:GroupSnapshot,petId:String,compact:Boolean,onChanged:()->Unit) {
    val store=remember(account.uid,snapshot.group.id,compact){ViewModelStore()}
    DisposableEffect(store){onDispose{store.clear()}}
    val model=remember(store){ViewModelProvider(store,object:ViewModelProvider.Factory{
        @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T =
            CareHistoryViewModel(FirestoreGroupRepository(account),snapshot.group) as T
    })[CareHistoryViewModel::class.java]}
    val ui by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(snapshot.day){if(compact)model.selectDay(snapshot.day)}
    val owner=LocalLifecycleOwner.current
    DisposableEffect(owner,model){val observer=LifecycleEventObserver{_,event->
        if(event==Lifecycle.Event.ON_START)model.start()
        if(event==Lifecycle.Event.ON_STOP)model.stop()}
        owner.lifecycle.addObserver(observer)
        if(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))model.start()
        onDispose{owner.lifecycle.removeObserver(observer);model.stop()}}
    var adding by remember{mutableStateOf(false)}
    var remove by remember{mutableStateOf<CareHistoryItem?>(null)}
    var chooseDay by remember{mutableStateOf(false)}
    val items=ui.items.filter{petId.isBlank() || it.dogId==petId}
    val zone=ZoneId.of(snapshot.group.timezone)
    SectionHeader(if(compact) stringResource(R.string.dogs_today_s_care_log) else stringResource(R.string.dogs_care_log), count=items.size.takeIf{!ui.loading},
        action=if(compact) null else stringResource(R.string.dogs_log_past_care), onAction=if(compact) null else ({adding=true}), actionEnabled=!ui.saving && !ui.syncing)
    if(!compact) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        IconButton(onClick={model.selectDay(LocalDate.parse(ui.day).minusDays(1).toString())}){Icon(DogsIcons.ChevronLeft,stringResource(R.string.dogs_previous_day))}
        TextButton(onClick={chooseDay=true},modifier=Modifier.weight(1f)){
            val d=LocalDate.parse(ui.day)
            Text((if(ui.day==snapshot.group.today()) stringResource(R.string.dogs_today) else "")+d.format(DateTimeFormatter.ofPattern(stringResource(R.string.dogs_full_date_pattern),AppLanguage.locale)),
                style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.onSurface)
        }
        IconButton(onClick={model.selectDay(LocalDate.parse(ui.day).plusDays(1).toString())},enabled=ui.day<snapshot.group.today()){Icon(DogsIcons.ChevronRight,stringResource(R.string.dogs_next_day))}
    }
    if(ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.primary,trackColor=DogsTheme.colors.divider)
    ui.error?.let{Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Icon(DogsIcons.Info,null,Modifier.size(16.dp),tint=MaterialTheme.colorScheme.error)
        Text(it.text(),Modifier.weight(1f),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        TextLink(stringResource(R.string.dogs_reload),model::refresh)}}
    if(!ui.loading && items.isEmpty())Text(if(compact)stringResource(R.string.dogs_no_care_completed_yet) else stringResource(R.string.dogs_no_care_recorded_on_this_day),
        style=MaterialTheme.typography.bodyMedium,color=DogsTheme.colors.textTertiary)
    Column{(if(compact)items.take(3) else items).forEachIndexed{i,item->
        if(i>0) ListDivider()
        val actor=snapshot.memberName(item.actor)
        val dog=snapshot.dogs.find{it.id==item.dogId}?.name ?: if(item.dogId==null)stringResource(R.string.dogs_shared) else stringResource(R.string.dogs_removed_dog)
        Row(Modifier.fillMaxWidth().heightIn(min=60.dp).padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)){
            PersonAvatar(actor,32.dp,highlighted=true)
            Column(Modifier.weight(1f)){
                Text(item.title,style=MaterialTheme.typography.bodyLarge,maxLines=2)
                Text("$actor, $dog",style=MaterialTheme.typography.labelMedium,color=DogsTheme.colors.textTertiary,maxLines=1)
            }
            Column(horizontalAlignment=Alignment.End){
                Text(item.performedAt.toDate().toInstant().atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm")),
                    style=MaterialTheme.typography.labelMedium,color=DogsTheme.colors.textTertiary)
                if(!compact && (item.actor==account.uid || snapshot.group.leader_id==account.uid))
                    TextLink(if(item.todoId==null)stringResource(R.string.dogs_delete_entry) else stringResource(R.string.dogs_undo),{remove=item},enabled=!ui.saving && !ui.syncing,
                        color=MaterialTheme.colorScheme.error)
            }
        }
    }}
    if(adding) CareRecordDialog(snapshot,account.uid,petId,ui.saving,ui.error?.text(),onDismiss={adding=false},onSave={record->
        model.save(record){adding=false;onChanged()}
    })
    remove?.let{item->AlertDialog(onDismissRequest={if(!ui.saving)remove=null},title={Text(if(item.todoId==null)stringResource(R.string.dogs_delete_this_entry) else stringResource(R.string.dogs_undo_completion))},
        text={Column{Text(stringResource(R.string.dogs_care_log_remove_entry_confirmation, item.title));ui.error?.let{Text(it.text(),color=MaterialTheme.colorScheme.error)}}},
        confirmButton={TextButton(onClick={model.remove(item){remove=null;onChanged()}},enabled=!ui.saving && !ui.syncing,colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)){Text(stringResource(R.string.dogs_confirm))}},
        dismissButton={TextButton(onClick={remove=null},enabled=!ui.saving && !ui.syncing){Text(stringResource(R.string.dogs_cancel))}})}
    if(chooseDay){var day by remember{mutableStateOf(ui.day)};var invalid by remember{mutableStateOf(false)}
        AlertDialog(onDismissRequest={chooseDay=false},title={Text(stringResource(R.string.dogs_care_log_date))},text={Column{
            OutlinedTextField(day,{day=it.take(10)},label={Text(stringResource(R.string.dogs_care_log_date_input))},singleLine=true,shape=MaterialTheme.shapes.medium)
            if(invalid)Text(stringResource(R.string.dogs_enter_today_s_date_or_an_earlier))
        }},confirmButton={TextButton(onClick={val parsed=runCatching{LocalDate.parse(day)}.getOrNull()
            if(parsed==null || parsed.year<1 || parsed>LocalDate.parse(snapshot.group.today()))invalid=true else{model.selectDay(day);chooseDay=false}}){Text(stringResource(R.string.dogs_view))}},
            dismissButton={TextButton(onClick={chooseDay=false}){Text(stringResource(R.string.dogs_cancel))}})
    }
}
@Composable internal fun CareRecordDialog(group:GroupSnapshot,uid:String,selectedDog:String,saving:Boolean,serverError:String?,onDismiss:()->Unit,onSave:(CareRecord)->Unit){
    val invalidDetails = stringResource(R.string.dogs_care_log_invalid_details)
    val now=remember{LocalDateTime.now(ZoneId.of(group.group.timezone))}
    val id=rememberSaveable{UUID.randomUUID().toString()}
    var title by rememberSaveable{mutableStateOf("")}
    var dog by rememberSaveable{mutableStateOf(selectedDog)}
    var day by rememberSaveable{mutableStateOf(now.toLocalDate().toString())}
    var time by rememberSaveable{mutableStateOf(now.format(DateTimeFormatter.ofPattern("HH:mm")))}
    var error by remember{mutableStateOf<String?>(null)}
    AlertDialog(onDismissRequest={if(!saving)onDismiss()},containerColor=MaterialTheme.colorScheme.background,title={Text(stringResource(R.string.dogs_log_past_care))},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text(stringResource(R.string.dogs_enter_when_you_provided_care_the_default),style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(title,{title=it.take(100)},label={Text(stringResource(R.string.dogs_what_did_you_do))},singleLine=true,shape=MaterialTheme.shapes.medium,enabled=!saving)
            OutlinedTextField(day,{day=it.take(10)},label={Text(stringResource(R.string.dogs_date_yyyy_mm_dd))},singleLine=true,shape=MaterialTheme.shapes.medium,enabled=!saving)
            OutlinedTextField(time,{time=it.take(5)},label={Text(stringResource(R.string.dogs_time_hh_mm))},singleLine=true,shape=MaterialTheme.shapes.medium,enabled=!saving)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                DogChip(stringResource(R.string.dogs_shared),dog.isBlank(),{if(!saving)dog=""})
                group.dogs.forEach{d->DogChip(d.name,dog==d.id,{if(!saving)dog=d.id},dogId=d.id)}
            }
            (error ?: serverError)?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        }
    },confirmButton={Button(enabled=!saving,shape=androidx.compose.foundation.shape.CircleShape,onClick={
        val instant=runCatching{LocalDate.parse(day).also { require(it.year in 1..9999) }.atTime(LocalTime.parse(time)).atZone(ZoneId.of(group.group.timezone)).toInstant()}.getOrNull()
            if(title.isBlank() || instant==null || instant>Instant.now())error=invalidDetails
        else{error=null;onSave(CareRecord(id,group.group.id,title.trim(),dog.ifBlank{null},uid,Timestamp(Date.from(instant))))}
    }){Text(if(saving)stringResource(R.string.dogs_saving) else stringResource(R.string.dogs_save_entry))}},dismissButton={TextButton(onClick=onDismiss,enabled=!saving){Text(stringResource(R.string.dogs_cancel))}})
}
