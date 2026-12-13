package com.teamdogs.dogs
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.teamdogs.dogs.group.*
import com.teamdogs.dogs.prototype.*
import com.teamdogs.dogs.ui.theme.DOGSTheme
import org.junit.*
import org.junit.Assert.*

class CareInboxScreenTest {
 @get:Rule val compose=createComposeRule()
 private val request=CareRequest(id="r",group_id="g",from_user_id="a",to_user_id="b",content="저녁 산책 부탁해요",occurrence_day="2026-11-29")
 private fun group(uid:String="b")=GroupSnapshot(User(id=uid),Group(id="g",leader_id="a"),listOf(GroupMember(user_id="a",display_name="민지"),GroupMember(user_id="b",display_name="지훈")),emptyList(),listOf(Todo(id="t",title="산책")),emptyList(),"2026-11-29")
 private fun state()=CareInboxState(data=CareInboxData(requests=listOf(request)),syncing=false)
 @Test fun recipientCanAcceptAndRejectionActionsAreWired(){
  val decisions=mutableListOf<Boolean>()
  compose.setContent{DOGSTheme{CareRequestDetail(group(),request,state(),{decisions+=it},{})}}
  compose.onNodeWithText("제가 할게요").performScrollTo().performClick()
  compose.onNodeWithText("어려워요").performScrollTo().performClick();assertEquals(listOf(true,false),decisions)
 }
 @Test fun senderAndLeaderCannotAnswerForRecipient(){
  compose.setContent{DOGSTheme{CareRequestDetail(group("a"),request,state(),{fail("sender response")},{})}}
  compose.onNodeWithText("제가 할게요").assertDoesNotExist();compose.onNodeWithText("어려워요").assertDoesNotExist()
 }
 @Test fun offlineDisablesResponseButKeepsClose(){
  compose.setContent{DOGSTheme{CareRequestDetail(group(),request,state().copy(syncing=true),{fail("offline response")},{})}}
  compose.onNodeWithText("제가 할게요").performScrollTo().assertIsNotEnabled();compose.onNodeWithText("닫기").assertIsEnabled()
 }
 @Test fun completedTodoShowsReasonWithoutResponseButtons(){
  compose.setContent{DOGSTheme{CareRequestDetail(group().copy(logs=listOf(TodoLog(todo_id="t"))),request.copy(todo_id="t"),state(),{fail("completed")},{})}}
  compose.onNodeWithText("이미 완료된 돌봄이에요.").assertExists();compose.onNodeWithText("제가 할게요").assertDoesNotExist()
 }
 // Requests have no upper date limit, so a day in another year must say which year before it is accepted.
 @Test fun requestForAnotherYearShowsTheYearInDetail(){
  compose.setContent{DOGSTheme{CareRequestDetail(group(),request.copy(occurrence_day="2027-01-03"),state(),{},{})}}
  compose.onNodeWithText("2027년 1월 3일 (일), 자유 요청").assertExists()
 }
 @Test fun requestForAnotherYearShowsTheYearInList(){
  compose.setContent{DOGSTheme{CareRequestList(group(),state().copy(data=CareInboxData(requests=listOf(request.copy(occurrence_day="2027-01-03")))),{},{},{})}}
  compose.onNodeWithText("2027년 1월 3일 (일)").assertExists()
 }
 @Test fun requestListSeparatesReceivedAndSent(){
  compose.setContent{DOGSTheme{CareRequestList(group(),state(),{},{},{})}}
  compose.onNodeWithTag("care-r").assertExists();compose.onNodeWithText("보낸 요청").performClick()
  compose.onNodeWithTag("care-r").assertDoesNotExist();compose.onNodeWithText("아직 보낸 요청이 없어요.").assertExists()
 }
 @Test fun editorNeedsRecipientAndContentAndAllowsFreeRequest(){
  var sent:List<String?>?=null
  compose.setContent{DOGSTheme{CareRequestEditor(group("a"),state(),null,{to,content,day,todo->sent=listOf(to,content,day,todo)},{})}}
  compose.onNodeWithTag("care-send").performScrollTo().assertIsNotEnabled()
  compose.onNodeWithText("가족 선택").performScrollTo().performClick();compose.onNodeWithText("지훈").performClick()
  compose.onNodeWithTag("care-content").performScrollTo().performTextInput("빗질 부탁해요")
  compose.onNodeWithTag("care-send").performScrollTo().performClick()
  assertEquals(listOf("b","빗질 부탁해요","2026-11-29",null),sent)
 }
 @Test fun inboxShowsUnreadAndRoutesSelectedNotification(){
  var opened=""
  val notice=Notification(id="n",group_id="g",title="요청 도착",body="부탁해요")
  compose.setContent{DOGSTheme{NotificationInbox(state().copy(data=CareInboxData(notifications=listOf(notice),unread=1)),"g",{opened=it.id},{},{})}}
  compose.onNodeWithText("읽지 않은 알림 1개").assertExists();compose.onNodeWithTag("notice-n").performClick();assertEquals("n",opened)
 }
 @Test fun previousGroupNotificationHidesBody(){
  val notice=Notification(id="n",group_id="old",title="요청 도착",body="이전 그룹 내용")
  compose.setContent{DOGSTheme{NotificationInbox(state().copy(data=CareInboxData(notifications=listOf(notice))),"g",{},{},{})}}
  compose.onNodeWithText("이전 그룹의 알림이에요.").assertExists();compose.onNodeWithText("이전 그룹 내용").assertDoesNotExist()
 }
 @Test fun existingBellAndGroupTabOpenRealInboxAndRequests(){
  var notices=0;var requests=0
  val controller=CareController(object:CareStore{override fun load()=CareState(ready=true);override fun save(state:CareState){}},false)
  compose.setContent{DOGSTheme{PrototypeApp("care-test",false,"",false,{},{},{},controller,cloudGroup=group(),
   onOpenNotifications={notices++},onOpenCareRequests={requests++},unreadNotifications=1)}}
  compose.onNodeWithContentDescription("알림함").performClick();assertEquals(1,notices)
  compose.onNodeWithTag("tab-3").performClick();compose.onNodeWithTag("open-care-requests").performScrollTo().performClick();assertEquals(1,requests)
 }
 @Test fun sentTabCanBeRestoredAfterSendingOrViewingDetail(){
  compose.setContent{DOGSTheme{CareRequestList(group("a"),state(),{},{},{},receivedInitially=false)}}
  compose.onNodeWithText("보낸 요청").assertIsSelected();compose.onNodeWithTag("care-r").assertExists()
 }

}
