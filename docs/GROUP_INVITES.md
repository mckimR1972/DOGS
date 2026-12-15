# 그룹 초대·가입

## 정책과 화면

한 사람당 최대 한 그룹. 소속이 없는 로그인 사용자는 새 그룹 만들기/초대 코드 참여를 선택한다. 이메일 사용자는 인증을 마쳐야 한다. 참여 시 가족에게 표시할 이름, 코드 확인, 그룹 이름 확인, 참여하기 순서로 진행하며 반려견 등록을 반복하지 않는다.

그룹장만 가족 초대 화면을 연다. 코드 조회·복사·OS 공유, 발급·재발급·취소를 제공한다. 서버가 현재 그룹장과 멤버십을 재검증한다. 코드는 혼동 문자를 제외한 대문자/숫자 8자리, 24시간, 여러 명 사용 가능, 그룹당 유효 코드 1개다. 재발급/취소는 이전 코드를 무효화하고 기존 가입자는 유지한다. 다른 그룹에 소속된 사용자는 참여 불가. 그룹 관리 화면에서 위임·탈퇴를 지원한다. 여러 그룹의 동시 소속·전환은 지원하지 않는다.

## Callable API (asia-northeast3)

| 함수 | 입력 | 출력 |
|---|---|---|
| createCareGroup | name, groupName, pets[{id,name}], tasks[{id,petId,title,time,note}] | groupId |
| manageGroupInvite | groupId, action(get/issue/rotate/revoke), operationId | code, expiresAt(UTC epoch ms), 없으면 code:null |
| previewGroupInvite | code | groupId, groupName |
| joinCareGroup | groupId(미리보기 결과), code, name, operationId | groupId |

- 인증 UID·이메일은 서버 토큰에서 읽는다. 앱이 역할·리더 ID를 지정할 수 없다. Google/인증된 이메일 계정을 지원하며 익명 계정은 로컬 Functions 에뮬레이터 테스트에서만 허용한다.
- 생성/가입은 users.active_group_id와 members를 한 트랜잭션으로 기록한다. 동시 가입이나 생성과 가입 경쟁에서도 하나의 소속만 남긴다.
- 생성 재시도는 현재 소속을 반환하며 기존 반려견·할 일을 덮어쓰지 않는다. 동일 그룹 가입 재시도도 성공으로 반환한다. 다른 그룹 소속이면 차단한다.
- 가입은 확인 때와 별개로 코드 상태·만료·확인한 대상 그룹을 재검증한다. 미리보기는 그룹 이름만 제공하며 그룹 데이터 접근권을 주지 않는다.
- manage의 operationId는 네트워크 실패 재시도 시 유지하여 중복 재발급을 막는다. get/issue는 기존 유효 코드를 재사용한다. join은 operationId와 무관하게 사용자+대상 그룹의 실제 멤버십으로 멱등성을 보장한다.
- 서버 전용 초대/색인/시도 횟수 문서는 모든 클라이언트의 직접 읽기·쓰기를 금지한다. 만료는 서버 시각으로 판단하며 TTL 삭제 시점에 의존하지 않는다.
- 반복 조회/가입은 사용자별 10분당 20회 제한. 관리 60회, 생성 20회. 시도 제한은 계정별이며 별도의 전역/IP 방어는 도입하지 않았다.
- 모든 가족에게 공유하는 것은 members.display_name뿐이며 사용자 이메일·프로필 전체를 열지 않는다. 추후 이름 수정 기능에서 표시 이름 동기화도 연결해야 한다.

## 테스트 명령

빌드 후 테스트 APK를 업데이트 설치하고 직접 instrumentation을 실행한다. 실제 로그인된 앱에서 connectedDebugAndroidTest/앱 삭제/데이터 초기화를 사용하지 않는다.

```bash
./gradlew assembleDebug assembleDebugAndroidTest testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class com.teamdogs.dogs.GroupInviteScreenTest com.teamdogs.dogs.test/androidx.test.runner.AndroidJUnitRunner
npx firebase-tools emulators:exec --project demo-dogs-onboarding --only auth,firestore,functions 'node tests/firestore-rules.mjs && node tests/email-auth-rules.mjs && node functions/test/groups.integration.cjs'
npx firebase-tools emulators:exec --project demo-dogs-onboarding --only auth,firestore,functions 'adb shell am instrument -w -e class com.teamdogs.dogs.GroupRepositoryTest,com.teamdogs.dogs.EmailAuthRepositoryTest -e firestoreEmulator true -e authEmulator true com.teamdogs.dogs.test/androidx.test.runner.AndroidJUnitRunner'
```

## 수동 확인

1. 기존 그룹장 계정 A로 그룹 → 가족 초대 → 발급·복사.
2. 소속이 없는 계정 B로 로그인 → 초대 코드로 참여 → 이름·코드 → 그룹 확인 → 참여.
3. B에서 기존 반려견·사진·할 일 확인. 그룹 탭에 코드 관리 버튼이 없는지 확인.
4. A 화면을 열어 둔 채 B가 할 일을 완료하고, A에서 새로고침 없이 완료 상태·수행자 이름이 갱신되는지 확인.
5. A가 코드를 재발급/취소하면 미가입 C는 이전 코드로 가입 불가. B는 계속 이용 가능.
6. 다른 그룹에 이미 소속된 계정은 자동 이동/데이터 삭제 없이 가입 차단.

새 사용자 흐름은 서버 함수 배포가 필요하다. 규칙 변경 전후 구버전 앱의 초기 설정은 호환되지 않으므로 팀원에게 최신 APK/소스를 전달한다. 기존 그룹 데이터 이전·삭제는 하지 않는다.

## 그룹장 위임·탈퇴

`changeGroupMembership(groupId, action, targetUid?, closeIfLast, operationId)` → groupId/action/closed.

- transfer: 현재 그룹장만 같은 그룹의 다른 현재 멤버에게 위임한다. 그룹 leader_id와 두 멤버 role을 한 트랜잭션으로 변경하고 기존 초대 코드를 취소한다. 이전 그룹장은 일반 멤버로 남는다.
- leave: 일반 멤버는 자신의 멤버십을 제거하고 users.active_group_id를 null로 바꾼다. 나머지 그룹 데이터는 유지한다.
- 그룹장에게 다른 멤버가 있으면 선위임 필수. 혼자라면 closeIfLast=true를 명시적으로 확인받아 status=closed/closed_at/leader_id=null 처리하고 탈퇴한다. 초대는 무효화한다. 서버 데이터는 보관하며 앱 접근·복원 기능은 없다. 물리적 삭제·보관 기한 정책은 별도 기능으로 정한다.
- 종료된 그룹에 가입할 수 없다. 기존 그룹을 만든 사용자가 탈퇴 후 새 그룹을 만들면 새로운 ID를 할당한다. 이전 그룹이나 데이터는 덮어쓰지 않는다.
- formerMembers/{uid}에는 표시 이름과 left_at만 남겨 기록 작성자를 유지한다. 이 문서는 접근 권한을 부여하지 않는다. 재가입 시 현재 members를 생성하고 formerMembers 항목을 제거한다.
- groupOperations/{uid}_{operationId}에 성공 결과를 저장한다. 사용자별 요청 ID와 내용이 일치하는 재시도만 이전 결과를 반환하며, 재가입 후 옛 탈퇴 요청이 도착해도 현재 멤버십을 삭제하지 않는다. 위임 후 다시 위임된 상태도 이전 요청으로 되돌리지 않는다. 클라이언트 직접 접근 금지. 멤버십 변경은 사용자당 10분 30회로 제한한다.
- 멤버 목록·소속·그룹장을 트랜잭션 안에서 검증한다. 위임 대상 탈퇴, 그룹 종료 중 가입 등 동시 요청도 리더 없는 활성 그룹이나 중복 소속을 만들지 않는다.
- 앱은 성공 후 서버 소속을 다시 읽는다. 탈퇴한 그룹의 로컬 초기 설정·업로드 초안은 제거한다. 기존 계정을 자동으로 탈퇴시키지 않는다.

### 기존 계정으로 확인하기

1. A 그룹장 계정에서 초대 코드를 메모한다.
2. B 계정으로 로그인해 B의 그룹 → 그룹 관리 → 그룹 탈퇴를 선택한다. 종료한 B 그룹 데이터는 다른 그룹으로 옮겨지지 않으며 앱에서 다시 볼 수 없다는 확인을 읽는다.
3. B가 초대 코드로 A 그룹에 가입한다.
4. A로 로그인해 그룹 관리에서 B에게 그룹장 위임. B가 그룹장, A가 일반 멤버인지 확인한다.
5. A는 일반 멤버로 남거나 탈퇴할 수 있다. B는 그룹장으로 새 초대 코드를 발급할 수 있다.
