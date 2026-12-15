# ToDo 시간 도래 알림 설계안

기준일: 2026-12-04. 브랜치 `feature/todo-reminder`. 상태: **구현·로컬 검증·개발 프로젝트 배포 완료**. 2026-12-13 실기기 수신을 확인했고, 잠금 화면 표시 확인이 남았다.

## 0. 확정한 결정 (2026-12-04)

| 항목 | 결정 |
|---|---|
| 알림 시점 | 예정 시간 **정각 1회만**. 미리 알림·재알림 없음 |
| 수신 대상 | 그 회차에 **수락된 돌봄 요청이 있으면 수락자 1명**, 없으면 **그룹 멤버 전원** (4장 ①) |
| 표시 형태 | 휴대폰 푸시 + 앱 알림함 기록. 클릭 시 해당 ToDo로 이동 |
| 푸시 문구 | 제목 "돌봄 할 시간이에요", 본문 "ToDo 제목 · 시간". 잠금 화면용 공개 버전은 "돌봄 할 시간이에요"만 (6.1) |

완료 시 자동 읽음: 2026-12-04 적용(7장). 팀 명세 [TEAM_SPEC.md](TEAM_SPEC.md)의 공통 알림 중 "ToDo 시간 도래" 항목을 다룬다. 기존 알림함·FCM 계약([FCM_PUSH.md](FCM_PUSH.md), [CARE_REQUESTS.md](CARE_REQUESTS.md))을 재사용하고 바꾸지 않는 것을 원칙으로 한다.

## 1. 목표와 범위

"저녁 7시 산책"처럼 예정 시간이 있는 ToDo가 해당 회차의 시간이 되면, 대상 가족에게 앱 내 알림함 기록과 FCM 푸시를 보낸다.

포함:

- `due_at`(HH:mm)이 있는 ToDo의 **오늘 회차**에 대해 정각(분 단위) 1회 알림
- 매일 / 요일별 반복 규칙 반영, 그룹 시간대(`groups.timezone`, 현재 모두 `Asia/Seoul`) 기준
- 시간 미정·이미 완료·삭제·오늘 회차 아님·종료 그룹은 제외
- 알림함 기록(`users/{uid}/notifications`) 생성 → 기존 `onInboxNotificationCreated`가 푸시 발송

제외(후속 과제):

- "10분 전 미리 알림"·사용자별 알림 시각 조정
- 미완료 시 재알림(예: 30분 뒤 한 번 더)
- 시간 알림만 따로 끄는 설정(1차는 기존 "가족 소식 푸시" 스위치를 그대로 따른다)
- `Asia/Seoul` 이외 시간대의 그룹(현재 생성 경로가 모두 `Asia/Seoul`이라 1차에서는 건너뛰고 로그만 남긴다)

## 2. 현재 코드에서 확인한 전제

| 항목 | 현재 구현 | 설계에 주는 의미 |
|---|---|---|
| ToDo | `groups/{gid}/todos/{tid}`, `due_at`은 `HH:mm` 또는 빈 문자열, `repeat_rule = {frequency: daily\|weekly, weekdays: [1..7]}` (월=1 … 일=7) | `due_at` 값으로 바로 조회 가능. 빈 문자열은 자동 제외 |
| 완료 | `groups/{gid}/todoLogs/{tid}_{YYYY-MM-DD}` 문서 ID 고정 | 문서 1개 조회로 "이미 완료" 판단 |
| 회차 판단 | 서버 `care-requests.js`의 `due(todo, day)`, 앱 `Todo.isDue(day)` | 같은 규칙을 공용 함수로 분리해 재사용 |
| 알림함 | `inbox.js`의 `deliver(gid, uid, key, data, eventTime)` — 키 해시로 문서 ID 고정, 그룹·멤버·`active_group_id`·가입 시각 검사 | 같은 키로 여러 번 호출해도 알림 1개. 중복 방지를 여기에 맡긴다 |
| 푸시 | `push-core.js`의 `TYPES` 집합에 있는 type만 발송, 알림 `created_at`부터 10분 이내만 발송 | `todo_due` type 추가만으로 푸시 연결 |
| 앱 클릭 | `GroupApp.kt`에서 type별 분기, `todo_created/todo_changed`는 ToDo 상세 안내 | `todo_due`를 같은 분기에 추가 |
| 담당자 | ToDo에 담당자 필드 없음. 수락된 돌봄 요청(`requests`: `todo_id`, `occurrence_day`, `to_user_id`, `status=accepted`)만 "이 회차 담당" 정보가 있음 | 수신 대상 정책(4장)에 활용 |
| 스케줄러 | `index.js`의 `cleanAbandonedPhotos`가 이미 `onSchedule` 사용 | 같은 방식으로 함수 1개 추가 |

## 3. 방식 선택

| 방식 | 설명 | 장점 | 단점 |
|---|---|---|---|
| **A. 1분 주기 스케줄러가 조회 (추천)** | 매분 "지금 시각 = `due_at`"인 ToDo를 찾아 알림 생성 | ToDo 수정·삭제·반복 변경이 자동 반영(그 순간의 현재 값만 봄). 예약 취소 관리 불필요. 기존 코드 구조와 동일 | 매분 함수 실행(월 약 4.3만 회, 무료 한도 내). 조회용 인덱스 1개 필요 |
| B. 회차마다 Cloud Tasks 예약 | ToDo 생성·수정 시 다음 회차 작업 예약 | 정확한 시각 실행, 빈 실행 없음 | 수정·삭제·반복 변경마다 예약 취소/재예약 필요, 매일 다음 회차 재예약 체인, 신규 GCP 서비스·권한 설정 |
| C. 앱 로컬 알람(AlarmManager) | 각 기기가 직접 예약 | 서버 비용 없음 | 다른 가족이 바꾼 일정·완료 여부를 기기가 놓치기 쉬움, 정확 알람 권한, 알림함 기록이 남지 않아 명세(알림함+푸시)와 불일치 |

A를 채택한다. 발표 일정(12/08) 안에 구현·검증 가능한 가장 단순하고 안전한 방식이다.

## 4. 수신 대상 정책 (①로 확정)

| 안 | 내용 | 비고 |
|---|---|---|
| **① 기본 전원 + 수락자 우선 (추천)** | 그 회차에 **수락된 돌봄 요청이 있으면 수락자 1명**에게만, 없으면 **그룹 멤버 전원**에게 | 기존 돌봄 요청 기능과 자연스럽게 연결. 담당 필드 신설 불필요 |
| ② 전원 | 항상 그룹 멤버 전원 | 가장 단순. 가족이 많으면 알림 피로 |
| ③ 담당자 지정 | ToDo에 `assignee_id` 필드 신설, 담당자에게만 | 스키마·편집 UI·보안 규칙·변경 제안 비교 필드까지 수정 필요. 1차 범위 초과 |

①로 구현한다. 수신자 선택은 함수 하나(`recipientsFor`)로 분리해 나중에 ②로 바꾸기 쉽게 둔다.

## 5. 서버 동작

새 파일 `functions/todo-reminders.js`, `index.js`에서 export (`codebase: photos`, 리전 `asia-northeast3`, 기존 options와 동일).

```
exports.sendTodoReminders = onSchedule({schedule: 'every 1 minutes', timeZone: 'Asia/Seoul', retryCount: 0, ...options}, run)
```

### 5.1 처리할 분(minute) 결정 — 누락 보완

스케줄러는 가끔 늦거나 한 번 건너뛸 수 있다. 서버 전용 커서 문서 `system/todoReminderCursor { last_minute: "YYYY-MM-DDTHH:mm" }`를 둔다.

1. 현재 서울 시각을 분 단위로 내림 → `nowMinute`
2. 처리 범위 = `last_minute` 다음 분 ~ `nowMinute`. 단, **최대 10분 전까지만** 거슬러 올라간다(기존 10분 처리 제한과 동일 원칙. 그보다 오래된 회차는 알림을 보내지 않는다)
3. 각 분을 처리한 뒤 커서를 트랜잭션으로 갱신(되돌아가지 않도록 `max` 비교)

두 실행이 겹쳐 같은 분을 두 번 처리해도 5.3의 고정 키 덕분에 알림은 1개만 생긴다.

### 5.2 대상 ToDo 조회

```
collectionGroup('todos').where('due_at', '==', 'HH:mm')
```

- 그룹 문서를 읽어 `status === 'closed'`면 제외, `timezone !== 'Asia/Seoul'`이면 로그 후 제외(1차 범위)
- 회차 날짜 `day` = 그 분의 서울 날짜(`YYYY-MM-DD`)
- `due(todo, day)`가 false면 제외(오늘 반복 요일 아님)
- `todoLogs/{tid}_{day}`가 있으면 제외(이미 완료)
- 삭제된 ToDo는 조회되지 않으므로 자동 제외. 시간이 바뀐 ToDo는 바뀐 시각에만 조회된다

`collectionGroup` 조회에는 `todos.due_at`의 컬렉션 그룹 단일 필드 인덱스가 필요하다. 기존 `photos.cleanup_at`과 같은 방식으로 `firestore.indexes.json`의 `fieldOverrides`에 추가한다. 필드 재정의는 기본 인덱스를 대체하므로 `COLLECTION_GROUP` 오름차순과 함께 기존 `COLLECTION` 오름차순·내림차순도 반드시 적는다(빠뜨리면 앱의 기존 ToDo 조회가 깨질 수 있음).

### 5.3 알림 생성

수신자마다 기존 `deliver()` 호출:

```
deliver(gid, uid, `due:${tid}:${day}`, {
  type: 'todo_due', ref_id: tid, occurrence_day: day,
  title: '돌봄 시간이에요', body: `${todo.title} · ${todo.due_at}`
}, scheduledAt)
```

- 키가 `ToDo + 회차 날짜`로 고정 → 재실행·중복 실행에도 알림 1개. 같은 날 시간을 바꿔 다시 그 시각이 와도 추가 알림 없음(하루 1회 보장)
- `deliver()`가 이미 그룹 종료·탈퇴·다른 그룹 활성·**예정 시각 이후 가입자**를 걸러낸다
- `push-core.js`의 `TYPES`에 `todo_due` 추가 → 기존 트리거가 10분 이내 FCM 발송
- `push-core.js`의 FCM data에 **`todo_due`일 때만** 표시용 필드 2개 추가: `kind: 'todo_due'`, `text: '<ToDo 제목> · <HH:mm>'` (제목은 최대 80자로 자름). 값은 알림 문서의 `body`에서 가져온다. 다른 type의 data는 지금과 동일(내용 없음)

### 5.4 수신자 계산 (`recipientsFor`)

```
accepted = requests where todo_id == tid and occurrence_day == day and status == 'accepted'
accepted 있음 → [accepted.to_user_id]
없음         → members 전원
```

`requests` 조회에 `todo_id + occurrence_day + status` 복합 인덱스가 필요한지 에뮬레이터에서 확인하고, 필요하면 `firestore.indexes.json`에 추가한다.

### 5.5 성능·비용

- 1회 실행 = 인덱스 조회 1번 + (해당 ToDo 수 × 그룹/완료/요청/멤버 읽기). 현재 규모(그룹 수십 개 이하)에서는 문제없음
- 함수 실행 월 약 43,200회: Cloud Functions 무료 한도(월 200만 회) 내
- Cloud Scheduler: 결제 계정당 무료 작업 3개 중 1개 추가 사용(기존 `cleanAbandonedPhotos` 1개)
- 같은 분의 ToDo가 많아질 경우 그룹 단위 병렬 처리·상한(예: 1회 500건)을 두고 초과분은 다음 실행에서 처리

## 6. 앱 변경

| 파일 | 변경 |
|---|---|
| `group/GroupApp.kt` | 알림 클릭 분기에 `todo_due` 추가: 해당 ToDo가 있으면 오늘 탭의 그 ToDo로 이동 또는 기존 상세 안내 표시, 이미 완료면 "이미 완료됐어요", 삭제면 기존 "이미 삭제된 일정이에요" |
| 알림함 목록 | `todo_due` 아이콘/라벨("돌봄 시간") 추가 |
| `push/DogsMessagingService.kt` | `kind == todo_due`이고 `text`가 있으면 6.1의 시간 알림 형태로 표시. 그 외에는 기존 공통 문구 그대로 |
| `push/PushPolicy.kt` (`PushEnvelope.parse`) | 선택 필드 `kind`, `text` 읽기. 없거나 형식이 이상하면 무시하고 공통 문구로 표시 |
| `Models.kt` | `Notification`에 `occurrence_day` 선택 필드 추가(없어도 기존 알림 읽기에 영향 없음) |

### 6.1 푸시 표시 형태

잠금 해제 상태(알림창):

```
🐾 DOGS · 지금            ← 앱 이름·아이콘(안드로이드가 자동 표시)
돌봄 할 시간이에요         ← setContentTitle
저녁 산책 · 19:00          ← setContentText (FCM data의 text)
```

잠금 화면(공개 버전, `setPublicVersion`):

```
🐾 DOGS · 지금
돌봄 할 시간이에요
```

- 본 알림은 `VISIBILITY_PRIVATE`로 두고, 같은 채널·아이콘으로 만든 공개 버전에는 제목만 넣는다.
- 잠금 화면에서 내용을 숨길지는 **기기 설정**(설정 → 알림 → 잠금 화면 알림)이 최종 결정한다. 사용자가 "모든 알림 내용 표시"를 선택했다면 잠금 상태에서도 본문이 보인다. 앱이 강제로 숨길 수는 없다.
- 기존 수신 검사(현재 로그인 UID·연결·그룹·설정·만료)를 통과한 경우에만 표시하므로, 계정을 바꾼 기기에 이전 계정의 ToDo 제목이 뜨지 않는다.
- 기존 가족 소식 알림의 문구("DOGS · 가족 소식 / 새 돌봄 소식이 있어요")는 이번 범위에서 바꾸지 않는다.

### 6.2 FCM 내용 미포함 원칙의 변경

[FCM_PUSH.md](FCM_PUSH.md)는 "요청 본문·이름 등은 FCM에 싣지 않는다"고 정했다. 시간 알림에 한해 **ToDo 제목과 예정 시간만** 싣는 것으로 예외를 둔다. 사람 이름·메모(`note`)·요청 내용은 계속 싣지 않는다. 구현 시 FCM_PUSH.md의 해당 문장과 서버 통합 테스트의 "data-only 메시지는 공통 문구" 검사를 이에 맞게 고친다.

다른 방법(푸시 수신 후 앱이 Firestore에서 제목을 읽어 표시)은 원칙을 유지하지만, 앱이 꺼져 있거나 네트워크가 느릴 때 표시가 늦거나 실패할 수 있어 채택하지 않는다.

### 6.3 보안 규칙

알림·커서는 서버만 쓴다. 규칙에 명시가 없는 경로는 기본 거부지만, 기존 서버 전용 경로(`pushDevices` 등)와 같은 관례로 `firestore.rules`에 `match /system/{id} { allow read, write: if false; }` 한 줄을 추가한다. 그 외 규칙 변경은 없다.

## 7. 경계 사례

| 상황 | 동작 |
|---|---|
| 19:00 ToDo를 18:59에 만듦 | 19:00에 알림 |
| 19:00이 이미 지난 뒤 생성/시간 변경 | 오늘은 알림 없음(최대 10분 이내면 보완 범위에 들어가 발송될 수 있음), 다음 회차부터 |
| 19:00 직전에 완료 | 알림 없음 |
| 완료된 회차의 알림을 열기 | "이미 완료됐어요"와 완료자·완료 시각 표시(`dueNoticeText`) |
| 알림 후 완료 | 그 회차 시간 알림을 모든 멤버의 알림함에서 읽음 처리(`onCareLogCreated`). 휴대폰 알림창에 이미 뜬 푸시는 자동으로 지우지 않음. 완료를 취소해도 다시 안 읽음으로 돌리지 않음 |
| 같은 날 시간을 19:00 → 20:00으로 변경(19:00 알림 이미 발송) | 20:00 추가 알림 없음(하루 1회 키) |
| ToDo 삭제 | 이후 알림 없음. 이미 보낸 알림 클릭 시 "삭제된 일정" 안내 |
| 반복 요일에서 오늘 제외 | 알림 없음 |
| 그룹 탈퇴·종료 / 다른 그룹 활성 | `deliver()`에서 제외 |
| 수락자가 그 사이 탈퇴 | 수락자 `deliver()`가 걸러져 아무도 못 받음 → 수락자가 현재 멤버가 아니면 전원으로 대체 |
| 스케줄러 15분 장애 | 마지막 10분치만 보완 발송, 그 이전 회차는 누락(로그) |
| 기기 꺼짐·절전 | 알림함에는 남고, 푸시는 FCM 특성상 지연·누락 가능(기존 계약과 동일) |

## 8. 테스트 계획

1. **순수 함수 단위 테스트** (`functions/test/todo-reminders.test.js`, `node --test`)
   - 분 범위 계산(커서·10분 상한·자정 넘김), 서울 날짜·요일 계산, `due()` 판단, 수신자 선택
2. **에뮬레이터 통합 테스트** (`functions/test/todo-reminders.integration.cjs`, 기존 통합 테스트 방식)
   - 시각 주입으로 실행 → 알림 생성 대상/제외(완료·요일·시간 미정·종료 그룹·수락자 우선)
   - 같은 분 2회 실행 시 알림 1개
   - `todo_due` 알림 → 대체 송신기로 푸시 발송, data에 `kind`·`text`가 있고 다른 type에는 없는지 확인
3. **앱**: `PushEnvelope` 단위 테스트(`kind`/`text` 있음·없음·이상한 값), `todo_due` 알림 표시 문구 테스트, 알림 클릭 분기 UI 테스트 1개, 기존 단위 테스트 회귀
4. **실기기**: 개발 프로젝트 배포 후 2~3분 뒤 시각의 ToDo를 만들어 실제 푸시 수신·클릭 확인. 잠금 화면/해제 상태 표시 확인(두 계정이면 수락자 우선까지)

## 9. 배포

```bash
npx firebase-tools deploy --project dogs-dev-f9a4e --only functions:photos:sendTodoReminders,functions:photos:onInboxNotificationCreated,firestore:indexes,firestore:rules
```

`onInboxNotificationCreated`는 `TYPES` 변경 때문에 함께 재배포한다. 인덱스는 생성 완료(수 분)까지 조회가 실패할 수 있으므로 인덱스를 먼저 배포한다. 배포 전 팀 확인을 받는다.

## 10. 작업 순서와 예상 분량

| 순서 | 작업 | 예상 |
|---|---|---|
| 1 | 수신 대상·시점·문구 결정 | 완료(0장) |
| 2 | `schedule.js`(회차·서울 시각 공용화) + 단위 테스트 | 완료 |
| 3 | `reminder-core.js`·`todo-reminders.js` 스케줄러·커서·조회·`deliver` 연결, `TYPES`·인덱스·규칙 | 완료 |
| 4 | 에뮬레이터 통합 테스트 | 완료 |
| 5 | 푸시 data `kind`·`text`, 앱 시간 알림 표시(공개 버전 포함)·클릭 분기 + 테스트 | 완료 |
| 6 | 문서 갱신 | 완료 |
| 7 | Firebase 배포(인덱스 → 함수·규칙) | 완료(2026-12-04) |
| 8 | 실기기 수신·잠금 화면 표시 확인 | 수신 확인 완료(2026-12-13), 잠금 화면 표시 확인 남음 |

### 구현 파일

- 서버: `functions/schedule.js`(공용 회차 규칙, `care-requests.js`도 사용), `functions/reminder-core.js`(엔진·순수 함수), `functions/todo-reminders.js`(`sendTodoReminders` 스케줄 함수), `functions/push-core.js`(`todo_due`·표시 필드), `functions/index.js`(export)
- 설정: `firestore.indexes.json`(`todos.due_at` 컬렉션 그룹 인덱스), `firestore.rules`(`system/*` 서버 전용)
- 앱: `push/PushPolicy.kt`(`kind`·`text`, `display()`), `push/DogsMessagingService.kt`(문구·잠금 화면 공개 버전), `group/GroupApp.kt`(`todo_due` 클릭)
- 테스트: `functions/test/todo-reminders.test.js`(5), `functions/test/todo-reminders.integration.cjs`(14), `functions/test/push.integration.cjs`(+2), `app/src/test/.../PushPolicyTest.kt`(+3)

수신자 결정에서 요청 조회는 `todo_id` 단일 조건만 쓰고 날짜·상태는 메모리에서 거른다. 복합 인덱스가 필요 없다.

## 11. 남은 확인 사항

1. ~~ToDo 완료 시 시간 알림 자동 읽음~~ → 적용(2026-12-04, 테스트 `functions/test/due-read.integration.cjs`)
2. 기존 가족 소식 푸시(요청·제안 등)도 같은 방식으로 내용을 보여 줄지(이번 범위 밖)
