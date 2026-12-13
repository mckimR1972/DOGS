package com.teamdogs.dogs
import com.teamdogs.dogs.group.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class CareInboxViewModelTest {
 private val dispatcher=StandardTestDispatcher()
 @Before fun setup(){Dispatchers.setMain(dispatcher)}
 @After fun cleanup(){Dispatchers.resetMain()}
 private fun group()=GroupSnapshot(User(id="a"),Group(id="g",leader_id="a"),listOf(GroupMember(user_id="a"),GroupMember(user_id="b")),emptyList(),listOf(Todo(id="t",group_id="g",title="산책")),emptyList(),"2026-11-29")
 private class Fake:CareInboxRepository {
  val live=MutableStateFlow(LiveValue(CareInboxData(),false));val sent=mutableListOf<CareRequest>();val answers=mutableListOf<Boolean>();val read=mutableListOf<String>();var failure=false;var subscriptions=0
  override fun observe(limit:Int)=flow{ subscriptions++;emitAll(live) }
  override suspend fun send(request:CareRequest){sent+=request;delay(10);if(failure)error("offline")}
  override suspend fun respond(id:String,accepted:Boolean):String {answers+=accepted;delay(10);return if(accepted)"accepted" else "rejected"}
  override suspend fun markRead(id:String){read+=id}
 }
 @Test fun duplicateTapSendsOnceAndKeepsDateAndOptionalTodo(){runTest(dispatcher){
  val repo=Fake();val vm=CareInboxViewModel(repo);vm.start();runCurrent()
  repeat(2){vm.send(group(),"b","산책 부탁해요","2026-11-29","t"){}}
  advanceUntilIdle();assertEquals(1,repo.sent.size);assertEquals("t",repo.sent.single().todo_id);assertEquals("2026-11-29",repo.sent.single().occurrence_day);vm.stop()
 }}
 @Test fun retryReusesIdAndNewSuccessfulRequestGetsFreshId(){runTest(dispatcher){
  val repo=Fake();val vm=CareInboxViewModel(repo);vm.start();runCurrent();repo.failure=true
  vm.send(group(),"b","부탁","2026-11-29",null){};advanceUntilIdle();repo.failure=false
  vm.send(group(),"b","부탁","2026-11-29",null){};advanceUntilIdle()
  vm.send(group(),"b","부탁","2026-11-29",null){};advanceUntilIdle()
  assertEquals(repo.sent[0].id,repo.sent[1].id);assertNotEquals(repo.sent[1].id,repo.sent[2].id);vm.stop()
 }}
 @Test fun invalidRecipientDateAndCompletedTodoBlocked(){runTest(dispatcher){
  val repo=Fake();val vm=CareInboxViewModel(repo);vm.start();runCurrent()
  vm.send(group(),"a","부탁","2026-11-29",null){}
  vm.send(group(),"b","부탁","2026-02-30",null){}
  vm.send(group(),"b","부탁","2026-11-28",null){}
  vm.send(group().copy(logs=listOf(TodoLog(todo_id="t"))),"b","부탁","2026-11-29","t"){}
  advanceUntilIdle();assertTrue(repo.sent.isEmpty());assertNotNull(vm.state.value.error);vm.stop()
 }}
 @Test fun onlyRecipientCanRespondAndDoubleTapIsSingleFlight(){runTest(dispatcher){
  val repo=Fake();val vm=CareInboxViewModel(repo);vm.start();runCurrent()
  val req=CareRequest(id="r",group_id="g",from_user_id="a",to_user_id="b")
  vm.respond(group(),req,true);advanceUntilIdle();assertTrue(repo.answers.isEmpty())
  val recipient=group().copy(user=User(id="b"));vm.respond(recipient,req,true);vm.respond(recipient,req,false)
  advanceUntilIdle();assertEquals(listOf(true),repo.answers);vm.stop()
 }}
 @Test fun cachedStateDisablesWritesAndLifecycleRestartsWithoutDuplicateCollectors(){runTest(dispatcher){
  val repo=Fake();repo.live.value=LiveValue(CareInboxData(),true);val vm=CareInboxViewModel(repo);vm.start();vm.start();runCurrent()
  vm.send(group(),"b","부탁","2026-11-29",null){};assertTrue(repo.sent.isEmpty());assertEquals(1,repo.subscriptions)
  vm.stop();repo.live.value=LiveValue(CareInboxData(unread=2),false);runCurrent();assertEquals(0,vm.state.value.data.unread)
  vm.start();runCurrent();assertEquals(2,vm.state.value.data.unread);assertEquals(2,repo.subscriptions);vm.stop()
 }}
 @Test fun openingReadNotificationDoesNotWriteAgain(){runTest(dispatcher){
  val repo=Fake();val vm=CareInboxViewModel(repo);vm.read(Notification(id="n",is_read=true));vm.read(Notification(id="new"));advanceUntilIdle();assertEquals(listOf("new"),repo.read)
 }}
 @Test fun pendingCompletionDeletionAndPastDateGiveClearReasons(){
  val req=CareRequest(todo_id="t",from_user_id="a",to_user_id="b",occurrence_day="2026-11-29")
  assertNull(req.unavailableReason(group()))
  assertTrue(req.unavailableReason(group().copy(logs=listOf(TodoLog(todo_id="t"))))!!.contains("완료"))
  assertTrue(req.unavailableReason(group().copy(todos=emptyList()))!!.contains("삭제"))
  assertTrue(req.copy(occurrence_day="2026-11-28").unavailableReason(group())!!.contains("지난"))
 }
 @Test fun networkRequestErrorDoesNotMentionGroupInvitation(){
  assertFalse(careActionError(IllegalStateException("offline")).korean.contains("초대"))
  assertTrue(careActionError(IllegalStateException("offline")).korean.contains("인터넷"))
 }
 @Test fun storedErrorFollowsTheLanguageChosenAfterItWasCreated(){
  // A view model outlives activity.recreate(), so the stored message must still hold both languages.
  val message=careActionError(IllegalStateException("offline"))
  assertEquals("요청을 처리하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.",message.text(useEnglish=false))
  assertEquals("Could not process the request. Check your connection and try again.",message.text(useEnglish=true))
 }
 @Test fun serverTextKeepsKoreanAndItsTranslation(){
  val known=serverMessage("요청을 찾을 수 없어요.")
  assertEquals("요청을 찾을 수 없어요.",known.text(useEnglish=false))
  assertEquals("Request not found.",known.text(useEnglish=true))
  // Unknown server text is shown as sent in both languages rather than dropped.
  assertEquals(LocalizedMessage("새 문구","새 문구"),serverMessage("새 문구"))
 }

}
