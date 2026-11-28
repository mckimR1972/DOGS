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
- FCM은 미구현이며 위임·탈퇴는 changeGroupMembership으로 처리한다. 상세 API는 GROUP_INVITES.md 참고.

- 마지막 그룹장 탈퇴는 확인 후 그룹 종료(접근 차단, 서버 데이터 보관). 활성 가족 그룹의 탈퇴는 기록·사진을 유지한다. 데이터 이동/종료 그룹 복원/영구 삭제 UI는 제공하지 않는다.
- 위임/탈퇴/종료는 groupOperations 영수증으로 재시도를 처리한다. 재가입 후 과거 탈퇴 요청으로 멤버십을 제거하지 않는다. formerMembers는 표시용 이력일 뿐 권한 근거가 아니다.

- ToDo 편집: TodoRepository.saveTodo(신규), updateTodo(기존 필드 수정), deleteTodo(일정만 삭제)를 사용한다. 수정에서 created_by는 변경하지 않는다. UI와 서버 규칙 모두 현재 그룹장 권한을 확인하며 기존 todoLogs는 유지한다.
