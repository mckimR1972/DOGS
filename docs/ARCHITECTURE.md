# DOGS 코드 구조 안내

앱(`app/`)과 서버 함수(`functions/`)가 어떻게 나뉘고 서로 어떻게 연결되는지 정리한 문서다. 기능 목록은 [README.md](../README.md), 데이터 필드는 [GROUP_SCHEMA.md](GROUP_SCHEMA.md), 진행 상황은 [PROJECT_STATUS.md](PROJECT_STATUS.md)를 본다.

## 1. 전체 흐름

```text
화면(Compose)  →  ViewModel(StateFlow)  →  Repository(interface)  →  Firebase
   ▲                    │                        │                    ├ Authentication
   └──── state 구독 ─────┘                        │                    ├ Firestore (읽기·실시간 구독, 규칙이 허용하는 쓰기)
                                                 │                    ├ Storage (사진)
                                                 └── 서버 함수 호출 ──→ └ Cloud Functions (권한 검사가 필요한 쓰기)
```

- 화면은 ViewModel이 내보내는 상태(`StateFlow`)만 보고 그린다. 화면이 Firebase를 직접 부르지 않는다.
- ViewModel은 Repository **interface**에만 의존한다. 실제 구현은 `Firebase…Repository`, 단위 테스트는 가짜 구현을 넣는다.
- 소속·권한이 걸린 쓰기(그룹 생성, 초대 가입, 위임·탈퇴, 반려견 삭제, 변경 제안 처리, 돌봄 요청, 사진·프로필 업로드)는 서버 함수가 트랜잭션으로 처리한다. 앱은 결과만 받는다.
- 단순한 쓰기(ToDo 편집, 완료 체크, 반려견 정보 수정 등)는 앱이 Firestore에 직접 쓰고, `firestore.rules`가 허용 여부를 검사한다.

## 2. 앱 패키지 (`app/src/main/java/com/teamdogs/dogs`)

| 패키지·파일 | 역할 |
|---|---|
| `MainActivity.kt` | 앱 진입점. 첫 실행 언어 선택, 로그인 화면과 그룹 화면 전환, Google 로그인(Credential Manager), 알림 권한 요청, 푸시를 눌러 들어온 경우 처리 |
| `AppLanguage.kt` | 앱 언어(한국어·영어) 저장·불러오기, 화면 언어 적용, 첫 실행 언어 선택 여부 판단, `localized()` |
| `LocalizedMessage.kt` | ViewModel이 보관하는 안내·오류 문구. 두 언어를 함께 저장하고 표시할 때 고른다 |
| `auth/` | 로그인·회원가입·이메일 인증·비밀번호 재설정 (`AuthViewModel`, `FirebaseAuthRepository`, 입력 검증 `AuthValidation`) |
| `group/` | 그룹 기능 전체. 아래 표 참고 |
| `photos/` | 공용 사진첩(`PhotoViewModel`, `FirebasePhotoRepository`, `PhotoScreen`)과 프로필 사진 업로드(`ProfilePhotos`) |
| `push/` | FCM 기기 등록·해제(`PushManager`), 푸시 수신·표시(`DogsMessagingService`), 표시 가능 여부 판단(`PushPolicy`), 설정 화면의 알림 항목(`PushSettings`) |
| `prototype/` | 홈·할 일·사진·그룹 탭으로 된 메인 화면 틀(`PrototypeApp`), 설정 화면, 언어 선택, 홈 문구, 기기 전용 샘플 체험 데이터(`PrototypeStore`, `CareController`) |
| `tips/` | 오늘의 건강 팁 데이터(`HealthTips`) |
| `ui/` | 로그인·언어 선택 화면(`ui/auth`), 공용 컴포넌트와 아이콘·진행 막대(`ui/components`), 색·글꼴·테마(`ui/theme`) |

### `group/` 세부

| 파일 | 내용 |
|---|---|
| `Models.kt` | Firestore 문서와 같은 이름의 데이터 클래스(`User`, `Group`, `Dog`, `Todo`, `TodoLog`, `CareRequest`, `ChangeRequest`, `Notification` 등)와 반복 일정·회차 ID 규칙 |
| `GroupRepository.kt` | Firestore 접근 interface(`TodoRepository`, `GroupLiveRepository`, `CareHistoryRepository`)와 구현 `FirestoreGroupRepository`, 사용자에게 보여 줄 오류 `UserFacingException` |
| `GroupRealtime.kt` | 문서·쿼리를 `Flow`로 바꾸는 실시간 구독(`watch`, `observeGroup`, `observeHistory`) |
| `GroupApp.kt` | 로그인 이후 그룹 화면의 시작점. `GroupViewModel`이 그룹 스냅샷을 구독하고, 그룹이 없으면 생성/초대 가입 화면, 있으면 메인 화면을 띄운다 |
| `GroupSetup.kt` | 초기 설정 입력 검증 |
| `GroupInvites.kt`, `GroupManagement.kt` | 초대 코드 발급·조회·가입, 그룹장 위임·탈퇴 |
| `TodoEditor.kt`, `TodoChanges.kt` | ToDo 추가·수정·삭제(그룹장), 변경 제안 제출·승인·거절 |
| `CareInbox.kt`, `CareInboxScreens.kt` | 돌봄 요청 보내기·응답, 공통 알림함 |
| `CareHistory.kt` | 날짜별 돌봄 기록, 직접 기록 추가 |
| `ProfileEditing.kt`, `GroupLoadingScreen.kt` | 내 프로필 편집, 그룹 정보 로딩 화면 |
| `TextFormat.kt` | 날짜·조사·시간 길이 같은 문구 도우미 |
| `ServerMessages.kt` | 서버가 보낸 한국어 문구의 영어 대응표 (아래 4장) |

## 3. 서버 함수 (`functions/`, `asia-northeast3`)

| 파일 | 함수 | 종류 | 하는 일 |
|---|---|---|---|
| `groups.js` | `createCareGroup` | 호출형 | 초기 설정: 사용자·1인 그룹·그룹장·반려견·초기 ToDo 생성 |
| | `manageGroupInvite`, `previewGroupInvite`, `joinCareGroup` | 호출형 | 초대 코드 발급·재발급·취소, 코드 미리보기, 가입 |
| | `changeGroupMembership` | 호출형 | 그룹장 위임, 탈퇴, 마지막 멤버 탈퇴 시 그룹 종료 |
| | `deleteDog` | 호출형 | 반려견 삭제(그룹장), 연결 ToDo 삭제·사진 태그 정리 |
| `todo-changes.js` | `proposeTodoChange`, `resolveTodoChange` | 호출형 | 변경 제안 제출, 그룹장 승인·거절 |
| `care-requests.js` | `sendCareRequest`, `respondCareRequest` | 호출형 | 돌봄 요청 보내기, 수락·거절 |
| | `onCareTodoWritten` | Firestore 트리거 | ToDo가 생기거나 바뀌면 다른 멤버에게 알림, 연결된 돌봄 요청 상태 재확인 |
| | `onCareLogCreated` | Firestore 트리거 | 완료 기록이 생기면 연결된 요청 재확인, 그 회차의 시간 알림을 모든 멤버에게 읽음 처리 |
| | `onCareMemberLeft` | Firestore 트리거 | 멤버가 나가면 그 사람이 보내거나 받은 요청 재확인 |
| | `onCareLeaderChanged` | Firestore 트리거 | 그룹장이 바뀌면 새 그룹장에게 대기 중인 변경 제안 알림 |
| `push.js` | `registerPushDevice`, `unregisterPushDevice` | 호출형 | 기기 FCM 토큰 등록·해제 |
| | `onInboxNotificationCreated` | Firestore 트리거 | 알림함에 알림이 생기면 FCM 푸시 발송 |
| `todo-reminders.js` | `sendTodoReminders` | 1분 스케줄 | 예정 시각이 된 ToDo를 찾아 알림함에 기록 (자세한 규칙은 [TODO_REMINDER.md](TODO_REMINDER.md)) |
| `profiles.js` | `setProfilePhoto`, `updateMyName` | 호출형 | 프로필·반려견 사진 재인코딩 후 게시, 이름 변경 |
| `index.js` | `preparePhotoUpload`, `completePhotoUpload`, `deletePhoto` | 호출형 | 공용 사진 업로드 준비·완료·삭제 |
| | `cleanLatePhotoFile`, `cleanAbandonedPhotos` | Storage 트리거·스케줄 | 늦게 올라온 파일, 버려진 임시 업로드 정리 |

공통 도우미: `inbox.js`(알림함 기록), `push-core.js`(푸시 발송 조건·재시도), `reminder-core.js`(시간 알림 판단), `schedule.js`(반복 요일·서울 시각 계산), `event-retry.js`(트리거 10분 처리 제한), `policy.js`(사진 권한·경로).

보안 규칙: `firestore.rules`, `storage.rules`. 인덱스: `firestore.indexes.json`.

## 4. 한국어·영어

| 문구 종류 | 쓰는 방법 |
|---|---|
| 화면에 바로 그리는 문구 | `stringResource(R.string.…)` (`res/values`=한국어, `res/values-en`=영어) |
| 화면 밖 문구(포맷터, 알림 등) | `localized("한국어", "English")` |
| ViewModel이 보관하는 안내·오류 | `LocalizedMessage("한국어", "English")`로 저장, 화면에서 `.text()` |
| 서버가 보낸 한국어 | `systemMessage()` / `serverMessage()`가 `ServerMessages.kt` 대응표로 번역 |

자세한 작업 절차는 [LOCALIZATION.md](LOCALIZATION.md)를 본다.

## 5. 상태와 오류 처리 원칙

- 각 ViewModel 상태는 `data class …State(…, val error: LocalizedMessage? = null)` 형태이고, `null`이면 오류가 없다는 뜻이다.
- 서버 함수 오류는 오류 코드(`FirebaseFunctionsException.Code`)로 문구를 고른다. 오류 메시지 원문이 서버의 사용자용 한국어일 때만 `serverMessage()`로 그대로 보여 준다.
- 실시간 구독이 끊기면 상태에 "다시 연결 중" 문구를 두고 점점 긴 간격으로 다시 구독한다.

## 6. 테스트 위치

| 위치 | 종류 | 실행 |
|---|---|---|
| `app/src/test` | JVM 단위 테스트 (ViewModel, 규칙, 문구) | PC에서 바로 |
| `app/src/androidTest` | 화면·기기 테스트, 로컬 Firebase 연동 테스트 | 에뮬레이터 또는 기기 |
| `functions/test/*.test.js` | 서버 단위 테스트 | `npm --prefix functions test` |
| `functions/test/*.integration.cjs`, `tests/*.mjs` | 서버 통합·보안 규칙 테스트 | Firebase 에뮬레이터 |

실행 방법과 자주 만나는 문제는 [TESTING.md](TESTING.md)에 있다.
