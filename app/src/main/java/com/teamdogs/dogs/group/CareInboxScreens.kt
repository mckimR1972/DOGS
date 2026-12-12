package com.teamdogs.dogs.group

import androidx.compose.ui.res.stringResource
import com.teamdogs.dogs.R
import com.teamdogs.dogs.localized
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.teamdogs.dogs.ui.components.*
import com.teamdogs.dogs.ui.theme.DogsTheme

/** "오늘, 저녁 산책" or just "12월 4일 (금)" for a request that is not tied to a to-do. */
private fun CareRequest.dayAndTodo(today:String)=listOf(friendlyDay(occurrence_day,today),todo_title).filter{it.isNotBlank()}.joinToString(", ")

@Composable internal fun InboxPage(title:String,onClose:()->Unit,content:@Composable ColumnScope.()->Unit){
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){Column(Modifier.safeDrawingPadding()){
            TabTopBar(title){TextButton(onClick=onClose){Text(stringResource(R.string.dogs_close))}}
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(16.dp),content=content)
        }}
    }
}
@Composable internal fun CareFeedback(ui:CareInboxState){
    if(ui.syncing)Text(stringResource(R.string.dogs_checking_connection),style=MaterialTheme.typography.bodySmall)
    ui.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    ui.message?.let{Text(it,color=MaterialTheme.colorScheme.primary)}
    if(ui.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
}
@Composable internal fun CareHomeRequests(snapshot:GroupSnapshot,ui:CareInboxState,onAll:()->Unit,onSelect:(String)->Unit,onRespond:(CareRequest,Boolean)->Unit){
    val requests=ui.data.requests.filter{it.to_user_id==snapshot.user.id&&it.status=="pending"&&it.unavailableReason(snapshot)==null}.sortedByDescending{it.created_at}
    if(requests.isNotEmpty()){
        SectionHeader(stringResource(R.string.dogs_received),count=requests.size,action=stringResource(R.string.dogs_see_all),onAction=onAll)
        requests.take(2).forEach{request->Banner(icon=DogsIcons.Hand){
            Text(localized("${snapshot.memberName(request.from_user_id)}님의 부탁", "From ${snapshot.memberName(request.from_user_id)}"),style=MaterialTheme.typography.labelLarge)
            Text(request.content,style=MaterialTheme.typography.bodyMedium)
            Text(request.dayAndTodo(snapshot.day),style=MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp), verticalArrangement=Arrangement.spacedBy(6.dp)){
                PrimaryButton(stringResource(R.string.dogs_accept),{onRespond(request,true)},enabled=!ui.busy&&!ui.syncing)
                SecondaryButton(stringResource(R.string.dogs_decline),{onRespond(request,false)},enabled=!ui.busy&&!ui.syncing)
            }
            TextLink(stringResource(R.string.dogs_details_86),{onSelect(request.id)})
        }}
    }
    if(ui.error!=null||ui.message!=null)CareFeedback(ui)
}
@Composable internal fun CareRequestList(snapshot:GroupSnapshot,ui:CareInboxState,onSend:()->Unit,onSelect:(String)->Unit,onClose:()->Unit,receivedInitially:Boolean=true,onTabChange:(Boolean)->Unit={}){
    var received by rememberSaveable{mutableStateOf(receivedInitially)}
    InboxPage(stringResource(R.string.dogs_care_requests),onClose){
        PrimaryButton(stringResource(R.string.dogs_new_request),onSend,Modifier.fillMaxWidth().testTag("care-compose"),enabled=!ui.busy&&!ui.syncing)
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            FilterChip(received,{received=true;onTabChange(true)},label={Text(stringResource(R.string.dogs_received))})
            FilterChip(!received,{received=false;onTabChange(false)},label={Text(stringResource(R.string.dogs_sent))})
        }
        CareFeedback(ui)
        val rows=ui.data.requests.filter{if(received)it.to_user_id==snapshot.user.id else it.from_user_id==snapshot.user.id}
            .sortedWith(compareBy<CareRequest>{it.status!="pending"}.thenByDescending{it.created_at})
        if(rows.isEmpty())Text(if (received) localized("아직 받은 요청이 없어요.", "No requests received yet.") else localized("아직 보낸 요청이 없어요.", "No requests sent yet."))
        rows.forEach{request->FeatureCard{
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Text(snapshot.memberName(if(received)request.from_user_id else request.to_user_id),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                Text(if(request.unavailableReason(snapshot)!=null)stringResource(R.string.dogs_unavailable) else request.statusLabel(),style=MaterialTheme.typography.bodySmall,color=DogsTheme.colors.textTertiary)
            }
            Text(request.content)
            Text(request.dayAndTodo(snapshot.day),style=MaterialTheme.typography.bodySmall)
            TextLink(stringResource(R.string.dogs_details),{onSelect(request.id)},Modifier.testTag("care-${request.id}"))
        }}
    }
}
@Composable internal fun CareRequestEditor(snapshot:GroupSnapshot,ui:CareInboxState,initialTodo:String?,onSend:(String,String,String,String?)->Unit,onClose:()->Unit){
    var to by rememberSaveable{mutableStateOf("")};var content by rememberSaveable{mutableStateOf("")}
    var day by rememberSaveable{mutableStateOf(snapshot.day)};var todoId by rememberSaveable{mutableStateOf(initialTodo)}
    var peopleOpen by remember{mutableStateOf(false)};var todosOpen by remember{mutableStateOf(false)}
    InboxPage(stringResource(R.string.dogs_request_care),{if(!ui.busy)onClose()}){
        Text(stringResource(R.string.dogs_ask_one_family_member_accepting_a_request),style=MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.dogs_recipient),style=MaterialTheme.typography.labelLarge)
        Box{
            SecondaryButton(snapshot.members.find{it.user_id==to}?.let{snapshot.memberName(to)}?:stringResource(R.string.dogs_choose_a_member),{peopleOpen=true},enabled=!ui.busy)
            DropdownMenu(peopleOpen,{peopleOpen=false}){snapshot.members.filter{it.user_id!=snapshot.user.id}.forEach{member->
                DropdownMenuItem(text={Text(snapshot.memberName(member.user_id))},onClick={to=member.user_id;peopleOpen=false})}}
        }
        if(snapshot.members.size<2)Text(stringResource(R.string.dogs_invite_a_family_member_to_your_group))
        DogsTextField(stringResource(R.string.dogs_request),content,{content=it.take(1000)},enabled=!ui.busy,fieldModifier=Modifier.testTag("care-content"))
        DogsTextField(stringResource(R.string.dogs_care_date),day,{day=it.take(10)},placeholder="YYYY-MM-DD",enabled=!ui.busy,fieldModifier=Modifier.testTag("care-day"))
        Text(stringResource(R.string.dogs_link_a_task_optional),style=MaterialTheme.typography.labelLarge)
        Box{
            SecondaryButton(snapshot.todos.find{it.id==todoId}?.title?:stringResource(R.string.dogs_none),{todosOpen=true},enabled=!ui.busy)
            DropdownMenu(todosOpen,{todosOpen=false}){
                DropdownMenuItem(text={Text(stringResource(R.string.dogs_none))},onClick={todoId=null;todosOpen=false})
                snapshot.todos.forEach{todo->DropdownMenuItem(text={Text(todo.title)},onClick={todoId=todo.id;todosOpen=false})}
            }
        }
        snapshot.todos.find{it.id==todoId}?.let{Text(it.scheduleText(),style=MaterialTheme.typography.bodySmall)}
        CareFeedback(ui)
        PrimaryButton(if(ui.busy)stringResource(R.string.dogs_sending) else stringResource(R.string.dogs_new_request),{onSend(to,content,day,todoId)},Modifier.fillMaxWidth().testTag("care-send"),
            enabled=!ui.busy&&!ui.syncing&&to.isNotBlank()&&content.isNotBlank()&&day.isNotBlank())
    }
}
@Composable internal fun CareRequestDetail(snapshot:GroupSnapshot,request:CareRequest,ui:CareInboxState,onRespond:(Boolean)->Unit,onClose:()->Unit){
    val reason=request.unavailableReason(snapshot)
    InboxPage(stringResource(R.string.dogs_request_details),onClose){
        Text("${snapshot.memberName(request.from_user_id)} → ${snapshot.memberName(request.to_user_id)}",style=MaterialTheme.typography.titleMedium)
        Text(request.content)
        Text(listOf(friendlyDay(request.occurrence_day,snapshot.day),request.todo_title.ifBlank{stringResource(R.string.dogs_general_request)}).filter{it.isNotBlank()}.joinToString(", "))
        Text(if(reason!=null)stringResource(R.string.dogs_unavailable) else request.statusLabel(),color=MaterialTheme.colorScheme.primary)
        reason?.let{Text(it)}
        request.responded_at?.let{Text(localized("${friendlyDayTime(it,snapshot.group.timezone)}에 응답했어요", "Replied on ${friendlyDayTime(it,snapshot.group.timezone)}"),style=MaterialTheme.typography.bodySmall)}
        Text(stringResource(R.string.dogs_accepting_means_you_ll_take_care_of),style=MaterialTheme.typography.bodySmall)
        CareFeedback(ui)
        if(request.to_user_id==snapshot.user.id&&request.status=="pending"&&reason==null){
            PrimaryButton(stringResource(R.string.dogs_accept),{onRespond(true)},Modifier.fillMaxWidth(),enabled=!ui.busy&&!ui.syncing)
            SecondaryButton(stringResource(R.string.dogs_decline),{onRespond(false)},Modifier.fillMaxWidth(),enabled=!ui.busy&&!ui.syncing)
        }
    }
}
/** [timezone]: the group's timezone, so every member reads the same time on a notice. */
@Composable internal fun NotificationInbox(ui:CareInboxState,currentGroup:String,onOpen:(Notification)->Unit,onMore:()->Unit,onClose:()->Unit,timezone:String="Asia/Seoul"){
    InboxPage(stringResource(R.string.dogs_inbox),onClose){
        Text(localized("읽지 않은 알림 ${ui.data.unread}개", "Unread: ${ui.data.unread}"),style=MaterialTheme.typography.labelLarge)
        CareFeedback(ui)
        if(ui.data.notifications.isEmpty())Text(stringResource(R.string.dogs_no_notifications_yet),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        ui.data.notifications.forEach{notice->
            // The whole card opens the notice. Unread is a dot for the eye and a state description for TalkBack.
            FeatureCard(Modifier.testTag("notice-${notice.id}").clip(MaterialTheme.shapes.large)
                .clickable(onClickLabel=stringResource(R.string.dogs_open_notification)){onOpen(notice)}
                .semantics{if(!notice.is_read)stateDescription=localized("읽지 않음", "Unread")}){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    if(!notice.is_read)Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.error,CircleShape))
                    Text(systemMessage(notice.title).ifBlank{stringResource(R.string.dogs_care_updates)},style=MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(4.dp))
                Text(if(notice.group_id==currentGroup)notice.displayBody() else stringResource(R.string.dogs_this_notification_is_from_a_previous_group),style=MaterialTheme.typography.bodyMedium)
                notice.created_at?.let{
                    Spacer(Modifier.height(4.dp))
                    Text(friendlyDayTime(it,timezone),style=MaterialTheme.typography.bodySmall,color=DogsTheme.colors.textTertiary)
                }
            }
        }
        if(ui.data.canLoadMore)TextLink(stringResource(R.string.dogs_load_older_alerts),onMore)
    }
}
