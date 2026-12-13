package com.teamdogs.dogs.group

import com.teamdogs.dogs.LocalizedMessage
import com.teamdogs.dogs.localized
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate
import java.util.UUID

data class CareInboxData(val requests: List<CareRequest> = emptyList(), val notifications: List<Notification> = emptyList(), val unread: Int = 0, val canLoadMore: Boolean = false)
interface CareInboxRepository {
    fun observe(limit: Int): Flow<LiveValue<CareInboxData>>
    suspend fun send(request: CareRequest)
    suspend fun respond(id: String, accepted: Boolean): String
    suspend fun markRead(id: String)
}
class FirebaseCareInboxRepository(private val uid:String, private val groupId:String,
    private val db:FirebaseFirestore=FirebaseFirestore.getInstance(),
    private val functions:FirebaseFunctions=FirebaseFunctions.getInstance("asia-northeast3")):CareInboxRepository {
    override fun observe(limit:Int):Flow<LiveValue<CareInboxData>> {
        val inbox=db.collection("users/$uid/notifications")
        return combine(db.collection("groups/$groupId/requests").watch(),
            inbox.orderBy("created_at",Query.Direction.DESCENDING).limit(limit.toLong()).watch(),
            inbox.whereEqualTo("is_read",false).watch()) { requests,notifications,unread ->
            LiveValue(CareInboxData(requests.value.toObjects(CareRequest::class.java),notifications.value.toObjects(Notification::class.java),
                unread.value.size(),notifications.value.size()>=limit), requests.fromCache||notifications.fromCache||unread.fromCache)
        }
    }
    override suspend fun send(request:CareRequest) {
        require(request.from_user_id==uid && request.group_id==groupId)
        functions.getHttpsCallable("sendCareRequest").call(mapOf("groupId" to groupId,"requestId" to request.id,
            "toUserId" to request.to_user_id,"content" to request.content,"day" to request.occurrence_day,"todoId" to request.todo_id)).awaitGroup()
    }
    override suspend fun respond(id:String,accepted:Boolean):String {
        val result=functions.getHttpsCallable("respondCareRequest").call(mapOf("groupId" to groupId,"requestId" to id,"decision" to if(accepted)"accept" else "reject")).awaitGroup()
        return (result.data as? Map<*,*>)?.get("status") as? String ?: error(localized("응답을 확인하지 못했어요.", "Could not confirm the response."))
    }
    override suspend fun markRead(id:String){db.document("users/$uid/notifications/$id").update("is_read",true).awaitGroup()}
}
data class CareInboxState(val data:CareInboxData=CareInboxData(),val syncing:Boolean=true,val busy:Boolean=false,
    val error:LocalizedMessage?=null,val message:LocalizedMessage?=null)
class CareInboxViewModel(private val repository:CareInboxRepository):ViewModel(){
    private val mutable=MutableStateFlow(CareInboxState());val state=mutable.asStateFlow()
    private var job:Job?=null;private var active=false;private var limit=50;private var last:CareRequest?=null
    fun start(){active=true;if(job?.isActive!=true)subscribe()}
    fun stop(){active=false;job?.cancel();job=null;mutable.value=mutable.value.copy(syncing=true)}
    fun more(){limit+=50;if(active)subscribe()}
    fun clearMessage(){mutable.value=mutable.value.copy(error=null,message=null)}
    private fun subscribe(){job?.cancel();mutable.value=mutable.value.copy(syncing=true)
        job=viewModelScope.launch{repository.observe(limit).retryWhen{e,attempt->
            if(e is CancellationException)throw e
            val denied=e is FirebaseFirestoreException && e.code==FirebaseFirestoreException.Code.PERMISSION_DENIED
            mutable.value=mutable.value.copy(data=if(denied)CareInboxData() else mutable.value.data,syncing=true,error=LocalizedMessage("요청·알림 연결을 다시 확인하고 있어요.", "Reconnecting to requests and alerts…"))
            delay(minOf(1000*(attempt+1),10000));true
        }.collect{mutable.value=mutable.value.copy(data=it.value,syncing=it.fromCache,error=null)}}
    }
    fun send(snapshot:GroupSnapshot,to:String,content:String,day:String,todoId:String?,done:()->Unit){
        if(mutable.value.busy||mutable.value.syncing)return
        val date=runCatching{LocalDate.parse(day)}.getOrNull()
        val todo=snapshot.todos.find{it.id==todoId}
        val error=when{
            to==snapshot.user.id||snapshot.members.none{it.user_id==to}->LocalizedMessage("받을 가족을 선택해 주세요.", "Choose a family member.")
            content.isBlank()||content.length>1000->LocalizedMessage("요청 내용을 1~1000자로 입력해 주세요.", "Enter a request with 1–1,000 characters.")
            date==null||day<snapshot.day->LocalizedMessage("오늘 이후의 날짜를 YYYY-MM-DD로 입력해 주세요.", "Enter today or a later date as YYYY-MM-DD.")
            todoId!=null&&(todo==null||!todo.isDue(date))->LocalizedMessage("선택한 날짜에 해당하는 일정을 선택해 주세요.", "Choose a task scheduled for this day.")
            todoId!=null&&snapshot.day==day&&snapshot.logs.any{it.todo_id==todoId}->LocalizedMessage("이미 완료된 돌봄이에요.", "This task is already complete.")
            else->null
        }
        if(error!=null){mutable.value=mutable.value.copy(error=error);return}
        val draft=CareRequest(group_id=snapshot.group.id,from_user_id=snapshot.user.id,to_user_id=to,content=content.trim(),todo_id=todoId,occurrence_day=day)
        val request=draft.copy(id=last?.takeIf{it.copy(id="")==draft}?.id?:UUID.randomUUID().toString());last=request
        run(done){repository.send(request);last=null;LocalizedMessage("요청을 보냈어요.", "Request sent.")}
    }
    fun respond(snapshot:GroupSnapshot,request:CareRequest,accepted:Boolean){
        if(mutable.value.busy||mutable.value.syncing)return
        if(request.group_id!=snapshot.group.id||request.to_user_id!=snapshot.user.id||request.status!="pending"){
            mutable.value=mutable.value.copy(error=LocalizedMessage("요청받은 가족만 대기 중인 요청에 응답할 수 있어요.", "Only the recipient can respond to a pending request."));return}
        run{when(repository.respond(request.id,accepted)){"accepted"->LocalizedMessage("수락했어요. 돌봄을 마친 뒤 완료를 체크해 주세요.", "Accepted. Mark the task done after providing care.");"rejected"->LocalizedMessage("거절했어요.", "Declined.");else->LocalizedMessage("처리할 수 없는 요청이에요. 상세 내용을 확인해 주세요.", "This request is unavailable. Check the details.")}}
    }
    fun read(notification:Notification){if(notification.is_read)return
        viewModelScope.launch{try{repository.markRead(notification.id)}catch(e:CancellationException){throw e}catch(_:Exception){mutable.value=mutable.value.copy(error=LocalizedMessage("읽음 상태를 저장하지 못했어요. 다시 열어 주세요.", "Could not mark as read. Open it again."))}}
    }
    private fun run(done:()->Unit={},action:suspend()->LocalizedMessage){mutable.value=mutable.value.copy(busy=true,error=null,message=null)
        viewModelScope.launch{try{val message=action();mutable.value=mutable.value.copy(busy=false,message=message);done()}
        catch(e:CancellationException){throw e}catch(e:Exception){mutable.value=mutable.value.copy(busy=false,error=careActionError(e))}}
    }
}
internal fun CareRequest.statusLabel()=when(status){"pending"->localized("응답 대기", "Pending");"accepted"->localized("수락됨", "Accepted");"rejected"->localized("거절됨", "Declined");else->localized("처리 불가", "Unavailable")}
internal fun CareRequest.unavailableReason(snapshot:GroupSnapshot):String? {
    if(status=="unavailable")return systemMessage(resolution).ifBlank{localized("처리할 수 없는 요청이에요.", "This request is unavailable.")}
    if(status!="pending")return null
    if(snapshot.members.none{it.user_id==from_user_id}||snapshot.members.none{it.user_id==to_user_id})return localized("요청 당사자가 그룹을 탈퇴했어요.", "A participant left the group.")
    if(occurrence_day.isNotBlank()&&occurrence_day<snapshot.day)return localized("돌봄 날짜가 지난 요청이에요.", "The care date has passed.")
    if(todo_id!=null){val todo=snapshot.todos.find{it.id==todo_id}?:return localized("연결된 일정이 삭제됐어요.", "The linked task was deleted.")
        if(occurrence_day==snapshot.day&&snapshot.logs.any{it.todo_id==todo_id})return localized("이미 완료된 돌봄이에요.", "This task is already complete.")
        if(runCatching{todo.isDue(LocalDate.parse(occurrence_day))}.getOrDefault(false).not())return localized("해당 날짜의 반복 일정이 변경됐어요.", "The schedule changed for that day.")
    }
    return null
}

internal fun careActionError(e:Exception):LocalizedMessage = when((e as? FirebaseFunctionsException)?.code){
    FirebaseFunctionsException.Code.INVALID_ARGUMENT, FirebaseFunctionsException.Code.ALREADY_EXISTS,
    FirebaseFunctionsException.Code.FAILED_PRECONDITION, FirebaseFunctionsException.Code.PERMISSION_DENIED,
    FirebaseFunctionsException.Code.NOT_FOUND, FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> e.message?.let(::serverMessage) ?: LocalizedMessage("요청 정보를 다시 확인해 주세요.", "Check the request details.")
    FirebaseFunctionsException.Code.UNAUTHENTICATED -> LocalizedMessage("로그인과 이메일 인증 상태를 확인해 주세요.", "Check your sign-in and email verification status.")
    else -> LocalizedMessage("요청을 처리하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.", "Could not process the request. Check your connection and try again.")
}
