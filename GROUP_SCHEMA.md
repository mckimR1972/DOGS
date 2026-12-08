# 그룹 기준 Firestore 스키마

2026-11-29. 팀 논리 모델을 앱 코드와 Firestore 경로에 연결한 현재 구현 계약이다. 기능 전체 완성과 구분한다. 반려견 프로필 사진 업로드는 후속 작업이고 FCM 푸시는 배포·실제 수신·클릭 검증 완료 상태다. 앱 내 공통 알림 생성은 서버에서 처리한다. 공용 사진첩과 ToDo 변경 제안 승인 서버 코드를 연결했다.

## 경로

```text
users/{uid}
users/{uid}/notifications/{notificationId}
groups/{groupId}
groups/{groupId}/members/{uid}
groups/{groupId}/dogs/{dogId}
groups/{groupId}/todos/{todoId}
groups/{groupId}/todoLogs/{todoId}_{YYYY-MM-DD}
groups/{groupId}/careRecords/{recordId}
groups/{groupId}/changeRequests/{changeRequestId}
groups/{groupId}/requests/{requestId}
groups/{groupId}/photos/{photoId}
```

서버 함수가 초기 users/groups/members/dogs/todos 및 가입 소속을 작성한다. 앱은 기존 사용자 이름·프로필 이미지, 반려견, 할 일, 완료 기록을 권한에 따라 수정한다. photos는 인증된 서버 함수가 작성한다. 나머지 빈 컬렉션은 콘솔에 미리 생성하지 않는다. 데이터가 생성될 때 나타난다.

## 모델과 필드

Kotlin 모델은 `app/src/main/java/com/teamdogs/dogs/group/Models.kt`다. 필드 이름은 팀 명세의 snake_case를 그대로 사용한다. 데이터 클래스의 기본값은 역직렬화를 위한 것이며 허용 여부는 보안 규칙이 검증한다.

| 모델 | 필드·형식 |
|---|---|
| User | id=Auth uid, email/name/profile_img 문자열, active_group_id 선택 문자열, schema_version=2 |
| Group | id/name/leader_id 문자열, invite_code=null(아직 비활성), timezone=Asia/Seoul, created_at 서버 Timestamp |
| GroupMember | group_id/user_id 문자열, role=leader 또는 member, joined_at 서버 Timestamp |
| Dog | id/group_id/name/breed/photo 문자열, birth 선택 YYYY-MM-DD, weight 선택 kg 숫자 |
| Todo | id/group_id/title/created_by/note 문자열, dog_id 선택 문자열, repeat_rule 맵, due_at HH:mm 문자열 또는 빈 문자열(시간 미정) |
| TodoLog | id/todo_id/done_by/occurrence_day 문자열, done_at 서버 Timestamp, title/dog_id 완료 당시 스냅샷(기존 기록에는 없을 수 있음) |
| CareRecord | id/group_id/title/done_by 문자열, dog_id 선택 문자열, done_at 실제 수행 Timestamp, created_at 서버 Timestamp |
| ChangeRequest | id/todo_id/proposer_id 문자열, base/payload 맵, reason 문자열, status=pending/approved/rejected/conflict, created_at 서버 Timestamp, resolved_by/resolved_at/decision/resolution 처리 정보 |
| CareRequest (팀 Request) | id/group_id/from_user_id/to_user_id/content 문자열, status=pending/accepted/rejected/unavailable, todo_id 선택, occurrence_day 날짜, created_at/responded_at 서버 시각, resolution, 양측 joined_at 스냅샷 |
| Photo | id/group_id/uploader_id/storage_path/thumbnail_path 문자열, url=빈 문자열, dog_id 선택 문자열, created_at/updated_at Timestamp, status, cleanup_at 선택 Timestamp, size_bytes 선택 숫자 |
| Notification | id/user_id/group_id/type/ref_id/title/body 문자열, is_read boolean, created_at Timestamp |

- repeat_rule은 `{frequency: daily, weekdays: []}` 또는 `{frequency: weekly, weekdays: [1,3,5]}`다. 1=월요일, 7=일요일.
- due_at은 선택 입력이다. 빈 문자열은 시간 미정이며 타임라인에서 제외한다. 값이 있으면 반복 일정의 현지 시간이다. 단일 절대 Timestamp가 아니다. 날짜는 그룹의 Asia/Seoul 시간대로 계산한다. 임의 시간대/일회성 일정은 후속 확장이다.
- dog_id=null이면 특정 반려견에 속하지 않는 그룹 공통 ToDo다.
- TodoLog 문서 ID는 ToDo ID + 회차 날짜로 고정한다. 같은 회차를 다시 완료해도 기록을 덮어쓰지 않는다. 완료 취소는 완료자 또는 그룹장만 가능하며 취소 후 다시 완료하면 새 완료 기록이 된다.
- 날짜는 현재 앱에서 계산한다. 규칙은 날짜 문자열 형식·문서 ID 일치를 검사하며 서버 날짜/요일과의 일치까지 강제하지 않는다. 변조된 날짜 입력까지 제한하려면 후속 회차 검증이 필요하다.
- photo/profile_img/url은 서버 파일 참조를 위한 필드다. 기기 절대 경로를 이 필드에 저장하지 않는다. 사진 문서의 앱 직접 쓰기는 차단하고, photos Functions를 통해 저장한다.
- 표시 이름과 ID를 구분한다. 그룹원 이름 조회는 별도 공개 프로필 계약이 아직 없으므로 members/formerMembers의 display_name을 사용하며 users 전체 읽기를 열지 않는다.

## 현재 접근 규칙

| 대상 | 허용 범위 |
|---|---|
| 사용자 프로필 | 본인 단건 읽기. 최초 프로필 생성은 active_group_id=null만 허용, 갱신은 name/profile_img만. 소속 변경은 서버 전용 |
| 그룹 | 멤버 읽기. 최초 생성은 createCareGroup 서버 트랜잭션으로 user/group/member와 함께 원자적 생성. 이름 변경은 그룹장 |
| 멤버 | 같은 그룹 읽기. 모든 클라이언트 생성/역할 수정/삭제 차단. 서버가 생성/가입 처리 |
| 반려견 | 같은 그룹 읽기·생성·수정. 클라이언트 직접 삭제는 차단하고, 그룹장만 `deleteDog` 서버 함수로 삭제한다. 함수는 한 트랜잭션에서 반려견 문서와 그 반려견의 todos를 삭제하고 photos의 dog_id를 null(공통)로 바꾼다. todoLogs·careRecords는 그대로 둔다. 마지막 1마리는 삭제할 수 없다. photo 필드는 서버만 쓴다(생성 시 빈 값, 수정 시 기존 값 유지) |
| ToDo | 같은 그룹 읽기. 그룹장만 생성·수정·삭제. 다른 그룹 반려견 참조 차단 |
| 완료 기록 | 멤버가 자신을 완료자로 생성, 실제 체크한 서버 시각 사용. 제목·반려견 스냅샷 검증. 덮어쓰기 금지. 완료자/그룹장 취소 |
| 직접 돌봄 기록 | 멤버가 자신을 수행자로 생성. 실제 수행 시각은 현재 또는 과거, 작성 시각은 서버 시각. 작성자/그룹장 삭제, 덮어쓰기 금지 |
| 변경 제안 | 같은 그룹 읽기, 클라이언트 직접 쓰기 차단. 멤버 제출·현재 그룹장 승인/거절은 callable에서 검증 |
| 요청 | 그룹 멤버 조회. 직접 쓰기 차단, 서버 함수가 생성/응답과 알림을 함께 저장. 수신자만 응답 |
| 사진 문서 | 현재 멤버는 ready 조회. 작업 중 문서는 업로더/그룹장만 조회. 직접 쓰기 차단, Functions로 처리 |
| 알림 | 본인 조회·읽음 변경만. 생성/삭제는 클라이언트 차단 |
| 그 외 | 허용하지 않음 |

초대 코드 가입·위임·탈퇴와 ToDo 변경 제안 제출·승인·거절은 서버 함수로 구현했다. 이 문서의 모델 존재만으로 해당 작업이 가능한 것이 아니다. 서버/DB 담당의 Functions는 Admin SDK 사용 시 보안 규칙을 우회하므로 동일한 인증·그룹 소속·역할·상태 전이 검증을 함수 안에 구현해야 한다. 사진 삭제 함수는 현재 그룹 멤버이면서 업로더 또는 그룹장인지 확인한다.

## 초기 설정과 조회

1. 로그인 후 `users/{uid}`를 서버에서 조회하고 `active_group_id`로 그룹 데이터를 읽는다.
2. 소속이 없는 사용자는 그룹 생성/초대 참여 중 선택한다. 새 그룹은 보호자 이름·그룹 이름·반려견·초기 할 일을 입력하고, 참여자는 표시 이름·코드만 입력한다.
3. 생성 서버 함수는 사용자·그룹·그룹장 멤버십·반려견·할 일을 한 트랜잭션으로 생성한다. 가입 서버 함수는 기존 그룹에 일반 멤버를 추가하고 사용자 소속을 동시에 갱신한다.
4. 첫 그룹 ID는 UID, 반려견·할 일 ID는 그룹 ID와 입력 항목 ID를 바탕으로 만든다. 재시도하거나 동시에 저장해도 같은 그룹을 재사용하며 저장된 내용을 덮어쓰지 않는다.
5. 초기 설정의 반려견 프로필 사진은 기기에 보관한다. 공용 사진첩은 별도의 photos 문서와 Storage 경로로 관리하며 기기 절대 경로를 Firestore에 보내지 않는다.
6. 완료 기록은 사용자가 완료 체크를 했을 때 수행자와 서버 시각을 함께 저장한다.

서버 오류나 그룹 접근 거부를 신규 사용자로 간주하지 않는다. 권한 오류가 발생하면 화면의 그룹 정보를 비우고 재확인을 안내한다. `schema_version`은 저장 형식을 검증하는 내부 메타데이터다.

서버 초기 설정은 반려견 최대 20마리, 기본 할 일 최대 100개로 검증한다. 현재 화면은 반려견 1마리와 기본 할 일 선택을 제공한다.

## 앱 연결 범위

- Google·이메일 로그인은 Firebase Authentication을 사용한다. 이메일 가입자는 인증을 완료한 뒤 그룹 초기 설정을 진행한다. 실제 로그인 경로는 GroupApp → GroupViewModel(StateFlow) → GroupRepository다.
- 초기 설정은 실제 1인 그룹과 반려견/초기 ToDo를 생성한다.
- 홈/할 일 탭의 추가·완료는 서버 저장이다. 그룹 공통 ToDo 추가도 가능하다. 그룹장용 수정·삭제 및 매일/요일별 반복 편집 UI를 제공한다.
- 그룹 탭의 반려견 추가와 이름·견종·생일·체중 수정은 서버 저장이다. 삭제는 그룹장에게만 보이며 연결된 일정 개수를 확인받은 뒤 서버 함수로 처리한다. 사용자 프로필 수정 API는 있지만 전용 편집 화면은 후속 작업이다.
- 변경 제안 입력·제안함·승인/거절 UI와 Functions를 연결했다. 돌봄 요청 전송/수락/거절, 홈 받은 요청과 공통 알림함 UI도 연결했다. FCM은 배포·실제 수신·클릭 검증 완료 상태다.
- 그룹 데이터와 제안 상태는 서버 변경을 실시간 snapshot listener로 반영하며 페이지 분할은 후속 작업이다. 연결 확인 중에는 캐시 안내를 표시하고 완료 요청을 제한한다.
- 샘플 체험은 기기 전용 흐름이다.

사진첩 Storage·Functions 코드를 연결했다. FCM 서버·앱 연결과 서버 배포·실제 발송을 확인했다. 실제 수신·클릭·읽음 검증 결과는 FCM_PUSH.md를 참고한다. 현재 Firebase 프로젝트는 Blaze 요금제다. 사진첩 후속 설계는 [PHOTO_ALBUM_DESIGN.md](PHOTO_ALBUM_DESIGN.md)를 참고한다.

## 돌봄 기록 화면

할 일 탭은 미완료 할 일과 돌봄 기록을 구분한다. 예정 시간은 선택 사항이며, 반복 규칙은 기존 daily/weekly 모델을 유지한다. 추가·수정 화면은 매일 또는 요일 선택을 제공한다. weekly의 weekdays는 월요일=1부터 일요일=7까지 중복 없이 한 개 이상 선택하며 daily는 빈 배열이다. 일정 관리에서는 오늘 해당하지 않거나 완료한 일정도 편집한다.
돌봄 기록은 todoLogs의 완료 이벤트와 careRecords의 직접 기록을 합쳐 실제 done_at 최신순으로 표시한다. 그룹 시간대의 하루 범위로 조회하며 날짜 이동을 지원한다. 직접 기록을 남겨도 Todo가 생성되거나 다음 날 반복되지 않는다.
완료 시각과 예정 시간은 다르다. 완료 체크는 서버 현재 시각, 직접 기록은 입력한 실제 시각을 저장한다. 기존 문서 이전은 필요 없으며 기존 완료 기록도 읽는다. 기존 로그에 스냅샷이 없으면 현재 Todo 정보로 표시하고, Todo도 없으면 ‘완료한 돌봄’으로 표시한다.

## 그룹 초대·가입 계약

- users.active_group_id와 members는 서버만 변경한다. 생성과 가입 모두 같은 사용자 문서를 트랜잭션으로 읽고 써서 동시 요청에도 소속을 하나로 제한한다.
- GroupMember에 display_name 문자열을 추가한다. 가입 시 저장하며 기존 그룹장 이름은 첫 가입 처리에서 본인 프로필로 보완한다. 기존 필드가 없는 멤버는 ‘가족 구성원’으로 표시한다. 사용자 이메일 등은 멤버에게 공개하지 않는다.
- groupInvites/{groupId}: code, code_hash, group_id, status, expires_at, created_by, operation_id, updated_at. 서버 전용.
- inviteCodeIndex/{sha256(code)}: group_id, created_at. 서버 전용. 이전 색인은 재사용 방지를 위해 유지하되, 현재 groupInvites의 해시·상태·만료가 일치해야 가입 가능하다.
- groupRateLimits/{uid}_{kind}: count, until. 서버 전용. 코드 조회/가입 합산 10분당 20회, 생성 20회, 관리 60회 제한. 만료 창은 다음 요청 시 초기화한다.
- 그룹 공용 문서의 invite_code는 null을 유지한다. 코드 원문을 공용 그룹 데이터에 노출하지 않는다.
- API 및 오류 처리는 GROUP_INVITES.md 참고.

## 그룹 종료와 탈퇴 이력

- groups: status=closed, closed_at timestamp, leader_id=null은 마지막 그룹장이 종료한 그룹에 서버가 기록한다. 기존/활성 그룹은 status 필드가 없어도 활성으로 취급한다. 종료 시 멤버가 없고 코드가 무효화되므로 앱 접근은 불가하다.
- groups/{gid}/formerMembers/{uid}: user_id, display_name, left_at. 현재 그룹 멤버만 읽고 서버만 쓴다. 데이터 접근 권한은 여전히 members 문서 존재로 판단한다.
- groupOperations/{uid}_{operationId}: actor_id, group_id, action, target_uid, close_if_last, result, created_at. 서버 전용 완료 영수증이며 동일 요청 재실행을 막는다.
- 앱 프로필/할 일 수정은 이 소속·권한 필드를 변경할 수 없다. 다른 멤버가 있는 그룹장은 탈퇴 전 위임해야 한다.

- 일정 수정은 updateTodo의 부분 update로 처리해 삭제된 일정을 다시 생성하지 않고 최초 created_by를 유지한다. 기존 메모도 편집 과정에서 유지한다.
- 반복 규칙과 시간 변경은 현재 일정부터 반영한다. 완료 당시 제목·반려견·완료자·시각을 가진 todoLogs는 수정·삭제하지 않는다. 일정 삭제 후에도 과거 기록을 조회하거나 기존 권한으로 완료 취소할 수 있다.

## ToDo 변경 제안

- base와 payload는 title, due_at, dog_id, repeat_rule, note의 전체 편집 가능 필드 맵이다. base는 제안 당시 원본, payload는 승인 후 적용할 내용이다. created_by/id/group_id는 제안으로 바꾸지 않는다.
- 일반 멤버만 proposeTodoChange를 호출하며 같은 requestId·같은 입력 재요청은 같은 제안을 반환한다. 사용자당 새 제안은 10분 60개로 제한한다. 그룹장은 기존 직접 편집을 사용한다.
- 현재 그룹장만 resolveTodoChange를 호출한다. 승인 시 Todo 변경과 제안 처리 상태를 같은 트랜잭션으로 기록한다. 거절은 제안 상태만 바꾸며 Todo와 완료 이력은 유지한다.
- 승인 시 현재 Todo와 base를 비교한다. 일정 수정/삭제, 제안자 탈퇴, 선택 반려견 삭제 또는 검증할 수 없는 이전 형식이면 conflict(적용 불가)로 종료하고 resolution에 이유를 남긴다. 삭제된 일정을 재생성하지 않는다.
- approved/rejected/conflict는 종료 상태다. 같은 결정 재시도는 최초 resolved_by/resolved_at을 유지하며 반대 결정 재시도는 거절한다. 동시에 두 제안이 같은 원본을 승인하려 하면 하나만 적용되고 나머지는 conflict가 된다.
- UI는 멤버에게 내 제안, 그룹장에게 전체 검토 목록을 제공한다. 그룹 멤버의 데이터 조회 권한은 유지한다. 제안/결과는 제안함과 공통 알림함에 실시간 표시하며 FCM 발송은 배포·실제 수신·클릭 검증 완료 상태다.

## 돌봄 요청·공통 알림

[API·상태·중복 처리·알림 계약](CARE_REQUESTS.md)을 따른다. Todo 갱신에는 updated_by를 기록하며 승인 시 서버 전용 last_change_request_id를 보존한다. careRequestSlots는 서버 전용이다. 기존 데이터 삭제/이전은 하지 않는다.

## FCM 서버 전용 문서

`pushDevices`, `pushTokenIndex`, `pushDeliveries`는 서버 전용이다. ToDo 시간 알림 커서 `system/todoReminderCursor`도 서버 전용이며, 시간 알림은 기존 notifications에 `type=todo_due`, `ref_id`=ToDo, `occurrence_day`로 저장한다([TODO_REMINDER.md](TODO_REMINDER.md)). 알림 원본은 기존 `users/{uid}/notifications/{nid}`를 유지한다. 사용자 문서의 허용 필드를 늘리지 않는다. 필드·소유권·10분 제한·기기별 설정 계약은 [FCM_PUSH.md](FCM_PUSH.md)에 정의한다.

## 프로필 사진·이름

- 반려견 `dogs.photo`, 멤버 `members.photo`(본인 `users.profile_img`에도 같은 값)는 Storage 경로 `groups/{gid}/profiles/{uploadId}.jpg`다. 빈 문자열이면 사진 없음.
- 앱은 `groups/{gid}/profileUploads/{uid}/{uploadId}.jpg`(본인만 생성, 5MB 이하 JPEG, 읽기 불가)에 올리고 `setProfilePhoto({groupId, target:'dog'|'me', dogId?, uploadId|null})`를 호출한다. 서버가 512px 정사각 JPEG로 다시 만들어 게시하고, 이전 파일과 임시 파일을 지운다. `uploadId`가 null이면 사진 삭제.
- 게시된 프로필 사진은 그룹 멤버만 인증된 SDK로 읽는다(공개 다운로드 토큰 없음).
- 업로드가 중간에 끊겨 남은 임시 파일(`profileUploads`)은 매일 도는 `cleanAbandonedPhotos`가 만든 지 하루 지난 것만 지운다(`functions/profile-cleanup.js`).
- `updateMyName({groupId, name})`은 `users.name`과 `members.display_name`을 함께 바꾼다.
