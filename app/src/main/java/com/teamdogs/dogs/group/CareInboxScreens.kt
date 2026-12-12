package com.teamdogs.dogs.group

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
            TabTopBar(title){TextButton(onClick=onClose){Text("닫기")}}
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(16.dp),content=content)
        }}
    }
}
@Composable internal fun CareFeedback(ui:CareInboxState){
    if(ui.syncing)Text("서버 연결을 확인하고 있어요.",style=MaterialTheme.typography.bodySmall)
    ui.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    ui.message?.let{Text(it,color=MaterialTheme.colorScheme.primary)}
    if(ui.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
}
@Composable internal fun CareHomeRequests(snapshot:GroupSnapshot,ui:CareInboxState,onAll:()->Unit,onSelect:(String)->Unit,onRespond:(CareRequest,Boolean)->Unit){
    val requests=ui.data.requests.filter{it.to_user_id==snapshot.user.id&&it.status=="pending"&&it.unavailableReason(snapshot)==null}.sortedByDescending{it.created_at}
    if(requests.isNotEmpty()){
        SectionHeader("받은 요청",count=requests.size,action="전체 보기",onAction=onAll)
        requests.take(2).forEach{request->Banner(icon=DogsIcons.Hand){
            Text("${snapshot.memberName(request.from_user_id)}님의 부탁",style=MaterialTheme.typography.labelLarge)
            Text(request.content,style=MaterialTheme.typography.bodyMedium)
            Text(request.dayAndTodo(snapshot.day),style=MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                PrimaryButton("제가 할게요",{onRespond(request,true)},enabled=!ui.busy&&!ui.syncing)
                SecondaryButton("어려워요",{onRespond(request,false)},enabled=!ui.busy&&!ui.syncing)
            }
            TextLink("요청 상세",{onSelect(request.id)})
        }}
    }
    if(ui.error!=null||ui.message!=null)CareFeedback(ui)
}
@Composable internal fun CareRequestList(snapshot:GroupSnapshot,ui:CareInboxState,onSend:()->Unit,onSelect:(String)->Unit,onClose:()->Unit,receivedInitially:Boolean=true,onTabChange:(Boolean)->Unit={}){
    var received by rememberSaveable{mutableStateOf(receivedInitially)}
    InboxPage("돌봄 요청",onClose){
        PrimaryButton("요청 보내기",onSend,Modifier.fillMaxWidth().testTag("care-compose"),enabled=!ui.busy&&!ui.syncing)
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            FilterChip(received,{received=true;onTabChange(true)},label={Text("받은 요청")})
            FilterChip(!received,{received=false;onTabChange(false)},label={Text("보낸 요청")})
        }
        CareFeedback(ui)
        val rows=ui.data.requests.filter{if(received)it.to_user_id==snapshot.user.id else it.from_user_id==snapshot.user.id}
            .sortedWith(compareBy<CareRequest>{it.status!="pending"}.thenByDescending{it.created_at})
        if(rows.isEmpty())Text("아직 ${if(received)"받은" else "보낸"} 요청이 없어요.")
        rows.forEach{request->FeatureCard{
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Text(snapshot.memberName(if(received)request.from_user_id else request.to_user_id),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                Text(if(request.unavailableReason(snapshot)!=null)"처리 불가" else request.statusLabel(),style=MaterialTheme.typography.bodySmall,color=DogsTheme.colors.textTertiary)
            }
            Text(request.content)
            Text(request.dayAndTodo(snapshot.day),style=MaterialTheme.typography.bodySmall)
            TextLink("내용 보기",{onSelect(request.id)},Modifier.testTag("care-${request.id}"))
        }}
    }
}
@Composable internal fun CareRequestEditor(snapshot:GroupSnapshot,ui:CareInboxState,initialTodo:String?,onSend:(String,String,String,String?)->Unit,onClose:()->Unit){
    var to by rememberSaveable{mutableStateOf("")};var content by rememberSaveable{mutableStateOf("")}
    var day by rememberSaveable{mutableStateOf(snapshot.day)};var todoId by rememberSaveable{mutableStateOf(initialTodo)}
    var peopleOpen by remember{mutableStateOf(false)};var todosOpen by remember{mutableStateOf(false)}
    InboxPage("돌봄 요청 보내기",{if(!ui.busy)onClose()}){
        Text("가족 한 명에게 부탁해 보세요. 수락과 돌봄 완료는 별도로 기록돼요.",style=MaterialTheme.typography.bodyMedium)
        Text("받을 가족",style=MaterialTheme.typography.labelLarge)
        Box{
            SecondaryButton(snapshot.members.find{it.user_id==to}?.let{snapshot.memberName(to)}?:"가족 선택",{peopleOpen=true},enabled=!ui.busy)
            DropdownMenu(peopleOpen,{peopleOpen=false}){snapshot.members.filter{it.user_id!=snapshot.user.id}.forEach{member->
                DropdownMenuItem(text={Text(snapshot.memberName(member.user_id))},onClick={to=member.user_id;peopleOpen=false})}}
        }
        if(snapshot.members.size<2)Text("요청할 가족이 없어요. 가족이 그룹에 가입하면 요청할 수 있어요.")
        DogsTextField("요청 내용",content,{content=it.take(1000)},enabled=!ui.busy,fieldModifier=Modifier.testTag("care-content"))
        DogsTextField("돌봄 날짜",day,{day=it.take(10)},placeholder="YYYY-MM-DD",enabled=!ui.busy,fieldModifier=Modifier.testTag("care-day"))
        Text("연결할 할 일 (선택)",style=MaterialTheme.typography.labelLarge)
        Box{
            SecondaryButton(snapshot.todos.find{it.id==todoId}?.title?:"연결하지 않음",{todosOpen=true},enabled=!ui.busy)
            DropdownMenu(todosOpen,{todosOpen=false}){
                DropdownMenuItem(text={Text("연결하지 않음")},onClick={todoId=null;todosOpen=false})
                snapshot.todos.forEach{todo->DropdownMenuItem(text={Text(todo.title)},onClick={todoId=todo.id;todosOpen=false})}
            }
        }
        snapshot.todos.find{it.id==todoId}?.let{Text(it.scheduleText(),style=MaterialTheme.typography.bodySmall)}
        CareFeedback(ui)
        PrimaryButton(if(ui.busy)"보내는 중…" else "요청 보내기",{onSend(to,content,day,todoId)},Modifier.fillMaxWidth().testTag("care-send"),
            enabled=!ui.busy&&!ui.syncing&&to.isNotBlank()&&content.isNotBlank()&&day.isNotBlank())
    }
}
@Composable internal fun CareRequestDetail(snapshot:GroupSnapshot,request:CareRequest,ui:CareInboxState,onRespond:(Boolean)->Unit,onClose:()->Unit){
    val reason=request.unavailableReason(snapshot)
    InboxPage("돌봄 요청 상세",onClose){
        Text("${snapshot.memberName(request.from_user_id)} → ${snapshot.memberName(request.to_user_id)}",style=MaterialTheme.typography.titleMedium)
        Text(request.content)
        Text(listOf(friendlyDay(request.occurrence_day,snapshot.day),request.todo_title.ifBlank{"자유 요청"}).filter{it.isNotBlank()}.joinToString(", "))
        Text(if(reason!=null)"처리 불가" else request.statusLabel(),color=MaterialTheme.colorScheme.primary)
        reason?.let{Text(it)}
        request.responded_at?.let{Text("${friendlyDayTime(it,snapshot.group.timezone)}에 응답했어요",style=MaterialTheme.typography.bodySmall)}
        Text("수락은 돌봄을 맡겠다는 뜻이에요. 실제로 마친 뒤 할 일에서 완료를 체크하거나 돌봄 기록을 남겨 주세요.",style=MaterialTheme.typography.bodySmall)
        CareFeedback(ui)
        if(request.to_user_id==snapshot.user.id&&request.status=="pending"&&reason==null){
            PrimaryButton("제가 할게요",{onRespond(true)},Modifier.fillMaxWidth(),enabled=!ui.busy&&!ui.syncing)
            SecondaryButton("어려워요",{onRespond(false)},Modifier.fillMaxWidth(),enabled=!ui.busy&&!ui.syncing)
        }
    }
}
/** [timezone]: the group's timezone, so every member reads the same time on a notice. */
@Composable internal fun NotificationInbox(ui:CareInboxState,currentGroup:String,onOpen:(Notification)->Unit,onMore:()->Unit,onClose:()->Unit,timezone:String="Asia/Seoul"){
    InboxPage("알림함",onClose){
        Text("읽지 않은 알림 ${ui.data.unread}개",style=MaterialTheme.typography.labelLarge)
        CareFeedback(ui)
        if(ui.data.notifications.isEmpty())Text("아직 알림이 없어요.",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        ui.data.notifications.forEach{notice->
            // The whole card opens the notice. Unread is a dot for the eye and a state description for TalkBack.
            FeatureCard(Modifier.testTag("notice-${notice.id}").clip(MaterialTheme.shapes.large)
                .clickable(onClickLabel="알림 열기"){onOpen(notice)}
                .semantics{if(!notice.is_read)stateDescription="읽지 않음"}){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    if(!notice.is_read)Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.error,CircleShape))
                    Text(notice.title.ifBlank{"돌봄 소식"},style=MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(4.dp))
                Text(if(notice.group_id==currentGroup)notice.body else "이전 그룹의 알림이에요.",style=MaterialTheme.typography.bodyMedium)
                notice.created_at?.let{
                    Spacer(Modifier.height(4.dp))
                    Text(friendlyDayTime(it,timezone),style=MaterialTheme.typography.bodySmall,color=DogsTheme.colors.textTertiary)
                }
            }
        }
        if(ui.data.canLoadMore)TextLink("이전 알림 더 보기",onMore)
    }
}
