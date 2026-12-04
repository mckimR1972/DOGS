# 돌봄 요청과 공통 알림함

## 화면과 사용 흐름

팀원 UI의 색상·입력·카드·하단 탭을 유지한다. 그룹 → 돌봄 요청 → 요청 보내기 또는 할 일 행의 가족에게 부탁하기에서 시작한다. 본인을 제외한 현재 가족 1명, 내용(1~1000자), 날짜(오늘 기본값)를 입력한다. 기존 ToDo 연결은 선택이며 날짜가 반복 규칙과 맞아야 한다. 전송 후 보낸 요청 탭으로 이동한다.

홈의 받은 요청 카드는 나에게 온 처리 가능한 대기 요청을 최대 2개 표시한다. 전체 보기는 받은 요청/보낸 요청 목록으로 이동한다. 수신자만 제가 할게요/어려워요로 응답하며 그룹장도 대신 응답할 수 없다. 수락은 맡겠다는 의사 표시이며 완료 기록을 만들지 않는다. 실제 수행은 기존 완료 체크 또는 이미 한 일 기록을 사용한다.

상단 종 버튼은 공통 알림함이며 읽지 않은 알림이 있으면 점을 표시한다. 최신 알림 50개부터 조회하고 이전 알림 더 보기로 50개씩 늘린다. 읽음 표시와 요청 응답은 독립적이다. 요청/제안은 상세 화면, ToDo는 현재 일정 정보로 이동하며 삭제된 대상·이전 그룹·로딩 중인 대상은 안내한다. 이전 그룹 알림 본문은 목록에서 숨긴다. 소속 없는 초기 진입 화면에는 아직 알림함 진입 버튼이 없다.

## API와 저장 계약

- sendCareRequest(groupId, requestId, toUserId, content, day, todoId?) → status
- respondCareRequest(groupId, requestId, decision=accept/reject) → status
- groups/{gid}/requests/{rid}: id, group_id, from_user_id, to_user_id, content, todo_id?, occurrence_day, todo_title, todo_time, status, created_at, responded_at?, responded_by?, decision, resolution, from_joined_at, to_joined_at.
- status: pending → accepted/rejected/unavailable. responded_at은 서버 시각이다. 일정 완료·삭제·반복 변경이나 구성원 탈퇴로 대기 요청이 무효화되면 unavailable이다. 날짜가 지난 요청은 UI와 응답 시 차단하며 별도 자정 서버 배치는 없다.
- groups/{gid}/careRequestSlots/{todoId}_{day}: request_id. 같은 날짜의 같은 ToDo에는 대기/수락 요청 하나만 허용한다. 거절하거나 소속/일정 조건이 무효이면 새 요청이 슬롯을 대체할 수 있다. 자유 요청에는 슬롯을 사용하지 않는다.
- users/{uid}/notifications/{nid}: id, user_id, group_id, type, ref_id, title, body, is_read, created_at, occurrence_day(요청 알림). ID는 이벤트 키 해시다.
- notification type: care_request, care_result, change_request, change_result, todo_created, todo_changed.

서버는 매 호출에서 인증/이메일 인증 여부, 활성 그룹과 멤버십을 확인한다. 요청 생성 시 양측 가입 시각을 저장해 탈퇴 후 재가입한 경우에도 옛 요청을 수락하지 못하게 한다. 요청 생성+수신 알림, 응답+발신 알림은 각 트랜잭션으로 저장한다. 새 요청은 사용자당 10분 60회 제한이며 같은 요청 ID/내용 재시도는 새 요청으로 계산하지 않는다. 네트워크 오류 후 같은 초안은 동일 ID로 재시도하고 성공 후 새 작성은 새 ID를 사용한다.

## 알림 이벤트와 경쟁 처리

- 변경 제안 제출/결정 함수도 각각 그룹장/제안자 알림을 원자적으로 작성한다.
- ToDo 트리거는 내용이 바뀐 경우 현재 그룹 멤버에게 알린다. 앱 수정 시 updated_by=로그인 UID를 필수 기록하고 규칙으로 위조를 막는다. 제안 승인 서버는 last_change_request_id도 기록하며 이 필드는 클라이언트가 변경할 수 없다.
- 승인된 제안자는 change_result를 받으므로 같은 변경의 todo_changed 알림은 받지 않는다. 작업자 자신도 ToDo 알림 대상에서 제외한다.
- 트리거의 고정 event ID로 중복 전달을 막는다. 재실행으로 is_read=true를 false로 덮어쓰지 않는다. 이미 탈퇴한 사용자나 이벤트 발생 후 가입한 사용자에게 과거 이벤트를 새로 전달하지 않는다.
- 그룹장 위임 트리거는 새 그룹장에게 현재 대기 제안을 알린다. 실제 승인 권한은 항상 현재 그룹장을 다시 확인한다.
- ToDo 변경/삭제, 완료 로그 생성, 구성원 탈퇴 트리거는 현재 데이터를 다시 읽어 pending 요청의 유효성을 재검사한다. 응답 함수도 같은 검사를 수행하므로 트리거 지연 중 응답해도 안전하다. 완료와 수락이 동시에 발생하면 먼저 확정된 순서대로 accepted 또는 unavailable이 되며 실제 완료자/시각은 바꾸지 않는다.
- 이미 수락된 요청은 완료 처리와 별개인 수락 이력으로 유지한다. 요청 취소/수락 철회/담당자 강제 변경은 이번 범위에 없다.

## 권한과 실시간 연결

그룹 요청은 현재 그룹원에게 읽기 허용, 쓰기는 서버 전용이다. 요청 슬롯은 클라이언트 접근을 허용하지 않는다. 개인 알림은 본인만 조회·읽음 변경 가능하고 생성/삭제는 서버 전용이다.

CareInboxViewModel은 그룹별로 요청, 개인 알림, 읽지 않은 알림 수를 구독한다. 앱 STOP/그룹 변경/로그아웃 시 해제하며 캐시 상태에서는 요청 쓰기를 막는다. 알림 목록에는 단계별 조회를 적용했지만 그룹 요청 이력과 미읽음 집계는 아직 전체 구독이다. 대규모 그룹용 페이지 분할·보관 정책은 후속 작업이다.

## 적용 범위

이 문서는 앱 내 알림 계약을 다룬다. 기존 알림함의 FCM 연결과 서버 배포·실제 발송을 확인했다. 실제 수신·클릭·읽음 검증 결과는 [FCM_PUSH.md](FCM_PUSH.md)를 참고한다. ToDo 시간 도래 알림은 미구현이다. 테스트는 로컬 demo-dogs-onboarding 에뮬레이터로 진행한다. 실제 Firebase 반영에는 아래 함수와 최신 보안 규칙 배포가 별도로 필요하다. 기존 계정·일정·사진을 삭제/이전하지 않는다.

배포 함수: sendCareRequest, respondCareRequest, onCareTodoWritten, onCareLogCreated, onCareMemberLeft, onCareLeaderChanged, proposeTodoChange, resolveTodoChange. Functions 코드베이스는 photos, 리전은 asia-northeast3다. 앱과 규칙을 함께 업데이트해야 한다. 이전 앱의 ToDo 수정은 updated_by가 없어 거절될 수 있다.

## 백그라운드 이벤트 재시도 제한

onCareTodoWritten, onCareLogCreated, onCareMemberLeft, onCareLeaderChanged는 원래 CloudEvent의 time을 기준으로 10분 미만일 때만 처리한다. 실패하면 오류를 그대로 전달하여 재시도하고, 다음 실행 시 10분 이상이면 DB 작업 없이 경고 로그를 남기고 성공 반환해 재시도를 끝낸다. 시각이 없거나 잘못된 이벤트도 로그 후 포기한다. 로그에는 이벤트 ID·타입·경과 시간·사유만 기록한다. 요청 생성/수락/거절 callable에는 이 제한을 적용하지 않는다.

이는 처리 시작 시 검사이며 실행 중인 작업을 10분 경계에서 강제 취소하지 않는다. 함수가 아예 시작되지 않는 장애에서는 이 검사가 실행되지 않으므로 플랫폼 재시도가 더 이어질 수 있다. 오래된 이벤트를 포기하면 일부 알림이나 대기 요청의 자동 무효화가 누락될 수 있다. 응답 함수는 현재 상태를 다시 검증하므로 완료·삭제·탈퇴 등으로 무효인 요청을 수락하지 않는다. 자동 보충 작업은 없다. 2026-11-29 사용자 승인 후 실제 Firebase에 함수 8개와 Firestore 규칙을 배포했다. 10분 처리 시작 제한도 반영됐다.
