# 기존 알림함의 FCM 푸시 연결

기준일: 2026-11-29. 이번 범위는 기존 알림함의 가족 소식 푸시다. ToDo 예정 시각 판단·시간 알림은 구현하지 않는다. 실제 Firebase 배포와 실제 FCM 통신 검증은 로컬 코드 검증과 구분한다.

## 흐름과 화면

기존 서버가 `users/{uid}/notifications/{nid}`를 생성하면 `onInboxNotificationCreated`가 현재 그룹·멤버·기기를 확인하고 FCM을 보낸다. 기존 요청·제안 처리 함수와 알림함은 유지한다. 푸시 실패는 이미 저장된 요청이나 알림함 기록을 취소하지 않는다.

오른쪽 위 톱니바퀴 **설정** 화면의 알림 영역에 **가족 소식 푸시** 스위치와 연결 상태·재확인 버튼이 있다(2026-12-04 그룹 탭에서 이동). 그 아래 **돌봄 시간 알림** 스위치는 이 기기에서 `todo_due` 푸시만 표시하지 않게 한다(사용자별·기기별 로컬 설정 `due_enabled_{uid}`, 기본 켜짐). 서버 발송과 알림함 기록은 그대로다. 가족 소식 푸시를 끄면 시간 알림도 오지 않는다. 설정은 사용자별·기기별이다. 휴대폰 알림 권한/채널이 꺼져 있으면 등록을 비활성화하며 앱에 돌아오면 다시 확인한다. 앱 내 알림함은 푸시를 꺼도 사용할 수 있다. 기존 테스트 알림 버튼은 로컬 표시 검사이며 FCM 송신 검사가 아니다.

대상은 `care_request`, `care_result`, `change_request`, `change_result`, `todo_created`, `todo_changed`다. 수신자는 기존 알림 문서의 소유자이므로 기존 대상 정책을 바꾸지 않는다. 이미 읽은 알림, 종료·탈퇴한 그룹, 이벤트 이후 가입·기기 연결한 사용자에게는 과거 푸시를 보내지 않는다.

## 기기 등록과 계정 전환

- Android FCM SDK로 토큰을 얻고 `registerPushDevice` callable에 등록한다. 토큰 갱신, 로그인, 앱 복귀 및 설정 변경 시 동기화한다. 실패 시 프로세스가 살아 있는 동안 간격을 늘려 최대 60초 간격으로 재시도하며 앱 재실행에서도 다시 등록한다.
- 설치 ID와 32바이트 무작위 비밀값을 생성한다. 다른 계정이 설치 ID만 알아서 기기를 탈취할 수 없게 서버가 비밀값 해시를 확인한다. 토큰 역시 한 설치에만 연결한다.
- 같은 설치의 계정 전환은 연결 ID(binding)와 증가하는 revision으로 구분한다. 늦게 도착한 이전 등록/로그아웃이 최신 연결을 덮어쓰지 못한다.
- 로그아웃은 먼저 로컬 연결·표시 알림을 지우고, 인증이 남아 있는 동안 최대 4초 동안 서버 해제를 시도한다. 오프라인이면 서버 해제가 늦을 수 있지만 로컬 계정/연결 검사로 이전 푸시를 표시하지 않는다. 다음 등록 시 서버 소유자를 교체한다.
- 설치 비밀값·연결·중복 수신 기록은 Android 백업/기기 이전 대상에서 제외한다. 서버에는 비밀값 원문을 저장하지 않는다.

API:

- `registerPushDevice(installationId, secret, bindingId, revision, token, enabled)` → bindingId, revision.
- `unregisterPushDevice(installationId, secret, revision)` → disabled.

## 서버 저장 및 발송

| 경로 | 역할 |
|---|---|
| `pushDevices/{installationId}` | 사용자·토큰·비밀값 해시·현재 연결 ID·revision·활성 여부·등록/갱신 시각 |
| `pushTokenIndex/{tokenHash}` | 같은 토큰의 설치 중복 연결 차단 |
| `pushDeliveries/{hash(uid, notificationId, installationId, bindingId)}` | 기기별 sending/sent/retry/permanent_failure 및 처리 임대·실패 코드 |

세 경로는 클라이언트 읽기·쓰기를 모두 금지하고 서버 함수만 사용한다. 설치 등록은 사용자당 10분 60번으로 제한한다. 토큰이나 비밀값을 로그에 남기지 않는다.

발송 작업을 트랜잭션에서 먼저 확보하고, 실제 FCM 전송은 트랜잭션 밖에서 실행한다. 성공한 기기는 재전송하지 않고 일시적 실패만 재시도한다. 유효하지 않은 토큰은 현재 토큰/연결이 여전히 같은 경우에만 비활성화한다. 임시 발송 임대는 3분이다.

알림 문서의 원래 `created_at`부터 10분까지만 발송한다. 재시도 때 FCM TTL도 남은 시간으로 줄인다. 트리거 자체에도 기존 이벤트 10분 제한을 적용한다. 서버 함수가 시작하지 못하는 장애까지 정확히 10분에 종료하는 인프라 정책은 아니다.

FCM 성공 직후 서버가 중단되면 성공 기록을 남기지 못해 재전송할 수 있다. Android도 사용자+알림 ID로 중복 수신을 기록하고 알림 ID를 고정한다. 완벽한 exactly-once 전달은 보장하지 않는다. 장기간 저장 데이터의 보관/정리 정책은 별도 운영 과제다.

## Android 표시와 클릭

FCM은 data-only 메시지를 사용한다. 포함하는 값은 수신 UID, 알림 ID, 그룹 ID, 연결 ID, 만료 시각이며 요청 본문·이름 등은 싣지 않는다. 예외로 ToDo 시간 알림(`todo_due`)만 표시용 `kind=todo_due`와 `text`(ToDo 제목·예정 시간, 최대 120자)를 싣는다. 메모·사람 이름은 싣지 않는다. [TODO_REMINDER.md](TODO_REMINDER.md) 참고. 기기는 현재 로그인 UID, 로컬 연결·그룹, 설정·권한, 만료 여부를 검사한다. 기기 시계가 조금 느린 경우를 위해 미래 시각 허용 범위는 최대 2분 여유를 두며 서버의 원래 10분 만료/FCM TTL은 늘리지 않는다.

표시는 `DOGS · 가족 소식 / 새 돌봄 소식이 있어요. 앱에서 확인해 주세요.`로 통일한다. 시간 알림은 `돌봄 할 시간이에요 / <ToDo 제목> · <시간>`으로 표시하고, 잠금 화면 공개 버전에는 `돌봄 할 시간이에요`만 넣는다. 상세 정보는 눌렀을 때 확인한다. 앱 전경·백그라운드에서 같은 수신 코드를 사용하며 잠금 화면에는 private 알림으로 표시한다. 기기 절전·오프라인·앱 강제 중지 등으로 수신이 지연/누락될 수 있다.

PendingIntent는 사용자·알림별로 구분하고 수정 불가능하게 만든다. 앱이 이미 켜져 있으면 onNewIntent, 새로 열리면 onCreate에서 처리한다. 로그인/그룹 조회 후 본인 알림을 서버에서 읽고 현재 소속을 확인해 기존 요청·제안·ToDo 화면으로 연결한다. 최신 목록 50개 밖의 알림도 문서 ID로 직접 읽는다. 다른 계정·탈퇴 그룹·삭제된 대상·네트워크 오류는 안내하며 권한 없는 상세를 열지 않는다.

## 검증과 적용

서버 로직 검사는 실제 FCM 대신 대체 송신기를 주입한다. Firebase Emulator에는 FCM 에뮬레이터가 없으므로 로컬 functions 트리거도 실제 FCM 발송을 막는다. 앱의 수신 정책 단위 검사, 독립 Android 기기의 알림 표시·설정 UI 검사와 구분한다. 상세 결과는 PROTOTYPE_TESTING.md에 기록한다.

배포 대상은 새 함수 `registerPushDevice`, `unregisterPushDevice`, `onInboxNotificationCreated` 및 Firestore 규칙이다. 기존 요청·알림 생성 함수는 바꾸지 않는다.

```bash
npx firebase-tools deploy --project dogs-dev-f9a4e --only functions:photos:registerPushDevice,functions:photos:unregisterPushDevice,functions:photos:onInboxNotificationCreated,firestore:rules
```

2026-11-29 사용자 승인으로 위 함수 3개와 Firestore 규칙을 dogs-dev-f9a4e에 배포했다. 세 함수 모두 ACTIVE이고 트리거의 retry 설정이 적용됐다. 원래 이벤트/알림 생성 시각부터 10분까지만 처리하는 코드가 포함돼 있다. 실제 기기 검증 결과와 남은 범위는 PROTOTYPE_TESTING.md의 배포 검증 기록을 참고한다. 개발용 최신 APK는 기존 로그인 데이터를 유지하는 install -r 방식으로 설치한다.


### 실제 연결 검증 (2026-11-29)

Pixel 8에서 실제 기기 등록·토큰 재등록·백그라운드 FCM 수신·알림 클릭·ToDo 상세 표시·서버 읽음 처리를 확인했다. 본인 알림함의 임시 문서로 실제 배포 트리거와 FCM을 통과시켰고 테스트 기록은 정리했다. 초기 기기 서비스 오류와 복구 과정, 검증 범위는 PROTOTYPE_TESTING.md를 참고한다. 두 계정 전체 흐름은 추가 회귀 대상이다.
