# 테스트 실행 안내

DOGS의 테스트 종류와 실행 방법, 실행하다 자주 만나는 문제를 정리했다. 명령은 저장소 최상위 폴더에서 실행한다. Windows PowerShell에서는 `./gradlew` 대신 `.\gradlew.bat`를 쓴다.

## 1. 테스트 종류

| 종류 | 위치 | 필요한 것 | 시간 |
|---|---|---|---|
| 앱 단위 테스트 | `app/src/test` | JDK | 1~2분 |
| 서버 단위 테스트 | `functions/test/*.test.js` | Node.js 22 | 수 초 |
| 서버 통합·보안 규칙 테스트 | `functions/test/*.integration.cjs`, `tests/*.mjs` | Firebase 에뮬레이터(Java 21 이상) | 수 분 |
| 화면·기기 테스트 | `app/src/androidTest` | 에뮬레이터 또는 실제 기기 | 수 분 |

변경을 올리기 전 최소 확인은 **앱 단위 테스트 + 앱 빌드 + 서버 단위 테스트**다.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin --console=plain
npm --prefix functions test
```

앱 빌드에는 `app/google-services.json`이 있어야 한다(저장소에 없음, 팀에서 따로 받음). 없으면 `processDebugGoogleServices` 단계에서 실패한다.

## 2. 앱 단위 테스트

- PC(JVM)에서 바로 돈다. ViewModel은 가짜 Repository를 넣어 검사한다.
- 결과: `app/build/test-results/testDebugUnitTest/*.xml`, 보고서: `app/build/reports/tests/testDebugUnitTest/index.html`
- 한 클래스만: `./gradlew :app:testDebugUnitTest --tests 'com.teamdogs.dogs.TextFormatTest'`
- 단위 테스트는 기본 언어(한국어)로 돈다. `AppLanguage.english`는 테스트에서 바꿀 수 없으므로, 영어 결과는 언어를 인자로 받는 함수(`durationText(…, english = true)`, `systemMessage(…, english = true)`)나 `LocalizedMessage.text(useEnglish = true)`로 확인한다.
- `FirebaseFunctionsException.Code`처럼 안드로이드 클래스를 불러오는 타입은 JVM에서 초기화되지 않는다. 이런 분기는 기기 테스트로 확인한다.

## 3. 서버 테스트

**단위 테스트**

```sh
npm --prefix functions ci   # 처음 한 번
npm --prefix functions test
```

`android-server-messages.test.js`는 서버의 한국어 문구가 앱 번역 대응표(`ServerMessages.kt`)에 모두 있는지 검사한다([LOCALIZATION.md](LOCALIZATION.md)).

**통합·보안 규칙 테스트 (Firebase 에뮬레이터)**

```sh
npx firebase-tools emulators:exec --project demo-dogs-onboarding --only auth,firestore,storage,functions "node functions/test/groups.integration.cjs"
```

- `demo-` 프로젝트라 실제 서버에 연결되지 않는다.
- 파일 목록: `groups`, `care-requests`, `todo-changes`, `todo-reminders`, `due-read`, `push`, `dogs`, `profiles`, `profile-cleanup`의 `*.integration.cjs`, `tests/firestore-rules.mjs`, `tests/email-auth-rules.mjs`
- 사진첩 통합 테스트는 버킷이 다르다: [PHOTO_ALBUM_DESIGN.md](PHOTO_ALBUM_DESIGN.md) 참고.

## 4. 화면·기기 테스트

- **에뮬레이터를 권장한다.** 기기 테스트는 설치된 DOGS 앱과 같은 앱으로 돌고, 언어 설정 등을 바꾼다. Gradle 명령으로 돌리면 끝난 뒤 앱이 삭제될 수 있어 실제로 쓰는 휴대폰의 로그인 상태가 사라질 수 있다.
- Android Studio에서 테스트 파일을 열고 클래스 옆 ▶ → Run, 또는:

```sh
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.teamdogs.dogs.LanguageTest
```

| 테스트 | 실행 조건 |
|---|---|
| 대부분의 화면 테스트 (`LanguageTest`, `EnglishLayoutTest`, `LoginScreenTest` 등) | 에뮬레이터만 있으면 됨 |
| `GroupRepositoryTest`, `EmailAuthRepositoryTest` | 로컬 Firebase 에뮬레이터 + 인자 `firestoreEmulator=true`, `authEmulator=true` (없으면 건너뜀) |
| `CareProductionTest`, `PhotoRepositoryTest` | 실제 서버 확인용. 로그인된 테스트 기기 + 인자 `productionCareSmoke=true` / `productionPhotoSmoke=true` (없으면 건너뜀) |

로컬 Firebase를 쓰는 기기 테스트 예:

```sh
npx firebase-tools emulators:exec --project demo-dogs-onboarding --only auth,firestore,functions "adb shell am instrument -w -e class com.teamdogs.dogs.GroupRepositoryTest -e firestoreEmulator true -e authEmulator true com.teamdogs.dogs.test/androidx.test.runner.AndroidJUnitRunner"
```

에뮬레이터 안의 앱은 PC를 `10.0.2.2`로 찾는다. 디버그 빌드만 이 주소로 암호화 없는 연결을 허용한다(`app/src/debug/res/xml/debug_network_security.xml`).

## 5. 자주 만나는 문제

| 증상 | 원인과 해결 |
|---|---|
| 에뮬레이터 통합 테스트에서 함수가 `Failed to load function`, `functions.config() has been removed` | 설치된 Firebase CLI가 `firebase-functions` 7과 맞지 않는 옛 버전. 전역 `firebase` 대신 `npx firebase-tools`(최신)를 쓰거나 `npm i -g firebase-tools`로 업데이트 |
| `Could not start Firestore Emulator, port taken` | 이전 실행이 남긴 에뮬레이터가 8080 포트를 잡고 있음. PowerShell에서 `Get-NetTCPConnection -LocalPort 8080 -State Listen`으로 프로세스 번호를 확인하고, 그 에뮬레이터 프로세스만 종료 |
| 통합 테스트를 한꺼번에 돌리면 매번 다른 테스트가 시간 초과 | 느린 PC에서 함수 작업자가 처음 뜰 때 몇 초씩 걸려 이벤트가 밀림. 실패한 파일을 하나씩 따로 실행해 확인 |
| `processDebugGoogleServices FAILED` | `app/google-services.json` 없음 |
| Google 로그인이 계속 "취소됨" | 이 PC의 디버그 서명 SHA-1이 Firebase 앱에 등록되지 않음. `./gradlew :app:signingReport`의 debug SHA1을 담당자에게 전달하고, 갱신된 `google-services.json`을 받음. 이메일 로그인은 영향 없음 |
| Android Studio에서 Run 버튼 없이 `Add Configuration…`만 보임 | Gradle 동기화가 안 됨. Android Studio가 프로젝트의 Android Gradle Plugin 버전을 지원하는지 확인(오래된 버전이면 업데이트) 후 Sync |
| 변경 줄 수가 Git과 다르게 크게 보임 | 줄 끝 문자(LF/CRLF) 차이. 저장소는 LF, Windows 작업 폴더는 CRLF로 자동 변환된다(`core.autocrlf=true`). 커밋 시 LF로 맞춰지므로 실제 변경량은 `git diff --stat` 기준으로 본다 |
