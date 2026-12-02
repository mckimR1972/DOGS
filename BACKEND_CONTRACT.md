# DOGS 백엔드 협업 기준

팀에서 논의한 그룹 중심 설계에 따라 구현한다. [팀 목표](TEAM_SPEC.md)와 [현재 데이터 계약](GROUP_SCHEMA.md)을 기준으로 협업한다.

- Firebase 프로젝트: `dogs-dev-f9a4e` / Android: `com.teamdogs.dogs` / Firestore: `(default)`, `asia-northeast3`.
- Firebase Authentication의 UID를 사용자 식별자로 사용한다.
- 사용자·그룹·멤버·반려견·할 일·완료 기록을 각각 문서로 저장한다. 반려견과 돌봄 데이터는 그룹에 속한다.
- 사용자 프로필은 본인만 읽는다. 그룹 데이터는 현재 멤버만 읽고, ToDo 생성·수정·삭제는 그룹장만 가능하다.
- 정확한 경로·필드·권한·구현 범위는 [GROUP_SCHEMA.md](GROUP_SCHEMA.md)에 정의한다.
- 공용 사진첩은 Firebase Storage와 photos 코드베이스의 Cloud Functions를 사용한다. 반려견 프로필 사진은 아직 기기 전용이다. Supabase는 도입하지 않는다.
- 사진 조회·업로드는 현재 그룹 멤버, 삭제는 현재 그룹에 속한 업로더 또는 그룹장만 가능하다. 태그는 선택 1개이며 미선택은 공통이다.
- 현재 Blaze 요금제다. Storage·Functions 도입 시 사용량과 비용을 확인한다. 사진첩 후속 설계는 [PHOTO_ALBUM_DESIGN.md](PHOTO_ALBUM_DESIGN.md)를 참고한다.
- 앱 로직 담당: 인증·사진·FCM 수신·알림함·Repository·ViewModel.
- 서버/DB 담당: Firestore 스키마·보안 규칙·Functions 승인/알림 처리.
- 프론트엔드 담당: Compose 화면·Navigation.
- 스키마와 권한을 변경할 때 코드·테스트·문서를 함께 검토한다. 모델만 선언된 기능과 화면·서버까지 연결된 기능을 구분한다.
- `main` 직접 push 금지. `dev`에서 기능 브랜치 생성 → `dev` 대상 PR → 팀원 1명 이상 리뷰 후 merge.
- 같은 Firebase DB는 Git 브랜치별로 분리되지 않는다. 코드 push만으로 규칙이나 Functions가 배포되지 않는다.

실행·검증 절차는 [FIRESTORE_SETUP.md](FIRESTORE_SETUP.md)를 참고한다.

- 예정 시간 `due_at`은 빈 문자열(시간 미정)을 허용한다. `careRecords`는 멤버가 직접 남긴 완료 사건이며 반복 Todo를 만들지 않는다. 화면은 기존 `todoLogs`와 이를 합쳐 돌봄 기록으로 표시한다. 직접 기록은 본인만 작성하고 작성자/그룹장만 삭제한다.

- 한 사람당 한 그룹. createCareGroup/joinCareGroup만 users.active_group_id와 members를 변경한다. 프로필 수정은 name/profile_img만 갱신한다.
- 초대 관리 callable은 현재 그룹장만 호출 가능하다. 그룹 문서의 invite_code는 null 유지, 별도 서버 전용 groupInvites/inviteCodeIndex 사용.
- 그룹 멤버의 표시용 이름은 members.display_name 사용. 개인정보가 있는 users 컬렉션을 가족에게 공개하지 않는다.
- FCM은 배포·실제 수신·클릭 검증 완료 상태이며 위임·탈퇴는 changeGroupMembership으로 처리한다. 상세 API는 GROUP_INVITES.md 참고.

- 마지막 그룹장 탈퇴는 확인 후 그룹 종료(접근 차단, 서버 데이터 보관). 활성 가족 그룹의 탈퇴는 기록·사진을 유지한다. 데이터 이동/종료 그룹 복원/영구 삭제 UI는 제공하지 않는다.
- 위임/탈퇴/종료는 groupOperations 영수증으로 재시도를 처리한다. 재가입 후 과거 탈퇴 요청으로 멤버십을 제거하지 않는다. formerMembers는 표시용 이력일 뿐 권한 근거가 아니다.

- ToDo 편집: TodoRepository.saveTodo(신규), updateTodo(기존 필드 수정), deleteTodo(일정만 삭제)를 사용한다. 수정에서 created_by는 변경하지 않는다. UI와 서버 규칙 모두 현재 그룹장 권한을 확인하며 기존 todoLogs는 유지한다.

- 실시간 조회: GroupLiveRepository.observe()는 사용자 active_group_id → 그룹·멤버·반려견·일정·오늘 todoLogs·formerMembers를 구독한다. 그룹 변경 시 이전 구독을 해제하고 다른 그룹 데이터를 비운다. 같은 그룹 재연결 시 현재 화면을 유지한다.
- CareHistoryRepository.observeCareHistory(groupId, day, timezone)는 선택 날짜의 todoLogs와 careRecords, 기존 기록 제목 보완용 todos를 구독한다. 날짜 변경/화면 종료 시 이전 구독을 해제한다.
- fromCache 또는 pending writes 메타데이터가 있으면 최신 서버 상태로 표시하지 않으며, 완료 요청은 연결 확인 후 허용한다. 구독 오류는 자동 재시도, 권한 오류는 기존 그룹 화면을 비운 후 소속 재확인한다. 앱 START/STOP 및 계정 ViewModel 해제에 맞춰 리스너를 관리한다.
- 완료 요청은 setCompleted(..., completed=true/false)의 명시적 의도다. UI에서 받은 완료 요청을 수신 시점 서버 상태의 반대로 바꾸지 않는다. todoLogs/{todoId}_{occurrenceDay} 트랜잭션과 기존 보안 규칙으로 같은 회차 기록 1개 및 최초 완료자/시각을 유지한다. 데이터 모델·보안 규칙·Functions 배포 변경은 없다.

- 변경 제안: TodoChangeRepository.propose(ChangeSubmission) → proposeTodoChange(groupId, requestId, todoId, base, payload, reason), resolve(groupId, request, approve) → resolveTodoChange(groupId, requestId, todoId, decision=approve/reject). 응답은 status다.
- 변경 제안 문서는 callable만 작성한다. 멤버의 검증된 원본과 제안을 저장하고 현재 그룹장 승인 시 원본 일치/반려견/제안자 소속을 재검사한다. 승인·Todo 업데이트는 한 트랜잭션이다. 거절은 Todo를 건드리지 않는다. 종료 상태 재시도로 적용/시각을 덮어쓰지 않는다.
- GroupSnapshot.changes를 실시간 구독한다. 앱은 현재 역할에 맞는 제안/검토 진입을 제공하며 제출·결정 중 중복 동작을 차단한다. 제안함과 공통 알림함에 결과를 표시하며 FCM은 배포·실제 수신·클릭 검증 완료 상태다.

## 돌봄 요청·공통 알림 계약

- CareInboxRepository / CareInboxViewModel → 요청 작성·수락/거절, 개인 알림 조회·읽음과 실시간 상태를 제공한다. 요청/알림 화면은 팀원 공통 컴포넌트를 사용한다.
- 기존 GroupRepository.sendRequest/respondRequest도 새 callable로 연결한다. 요청 문서 직접 쓰기는 허용하지 않는다.
- Todo 업데이트에는 updated_by=계정 UID가 필요하며 부분 update를 사용해 서버 전용 last_change_request_id를 보존한다.
- API·문서 필드·알림 이벤트·경쟁 처리: [CARE_REQUESTS.md](CARE_REQUESTS.md). 서버 함수와 규칙 배포 상태는 PROTOTYPE_TESTING.md에서 확인한다.

## FCM 연결

기존 개인 알림 문서 생성 → 기기별 푸시 발송을 추가한다. 기기 등록/해제는 callable 전용이고 토큰·설치 소유권·전송 상태는 클라이언트에 공개하지 않는다. 10분 유효시간과 계정/연결별 중복 방지를 적용한다. [FCM_PUSH.md](FCM_PUSH.md)를 참고한다. 실제 서버 배포와 FCM 발송을 확인했다. 실제 수신·클릭·읽음 검증 결과는 테스트 기록을 참고한다. ToDo 시간 알림은 미구현이다.
