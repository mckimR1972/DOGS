# 한국어·영어 문구 작업 안내

앱은 한국어와 영어를 지원한다. 새 화면이나 문구를 추가할 때, 서버 문구를 바꿀 때 이 문서의 절차를 따른다. 코드 구조는 [ARCHITECTURE.md](ARCHITECTURE.md)를 본다.

## 1. 언어가 정해지는 과정

| 상황 | 동작 |
|---|---|
| 처음 설치하고 로그인 전 | 언어 선택 화면(`ui/auth/LanguageDialog.kt`)에서 한국어·English 중 고른다 |
| 언어 설정이 없지만 이미 로그인했거나 이메일 인증을 기다리는 사용자 (언어 기능 이전부터 쓰던 사용자) | 선택 화면 없이 한국어로 저장하고 시작한다 |
| 개발용 데모 실행(`preview`) | 로그인 여부와 상관없이 처음 설치한 것처럼 선택 화면을 띄운다 |
| 설정 화면 → 언어 | `AppLanguage.select()`로 저장한 뒤 `recreate()`로 화면을 다시 만든다 |

- 저장 위치: `SharedPreferences` `display_preferences`의 `selected_language`(`"ko"`/`"en"`)
- 앱 시작 시 `DogsApplication`이 값을 읽고(`AppLanguage.load`), `MainActivity.attachBaseContext`가 화면 언어를 적용한다(`AppLanguage.wrap`).
- 휴대폰의 시스템 언어와는 별개다.

## 2. 문구를 어디에 둘까

| 어디서 쓰는 문구인가 | 방법 | 예 |
|---|---|---|
| Composable 안에서 바로 그리는 문구 | 리소스 + `stringResource` | `Text(stringResource(R.string.dogs_add_task))` |
| 화면 밖 코드(날짜 포맷터, 알림 생성, 모델 검증 등) | `localized("한국어", "English")` | `localized("매일", "Daily")` |
| ViewModel 상태에 저장했다가 나중에 보여 주는 안내·오류 | `LocalizedMessage("한국어", "English")`로 저장, 화면에서 `.text()` | `TodoEditorState(error = LocalizedMessage(…))` → `Text(it.text())` |
| 서버가 한국어로 보낸 문구 | `systemMessage(문구)` 또는 `serverMessage(문구)` | 알림 제목, 변경 제안 처리 사유 |

**왜 ViewModel 문구는 `LocalizedMessage`인가**

언어를 바꾸면 화면은 다시 만들어지지만 ViewModel은 그대로 남는다. 문장 하나(`String`)로 저장하면 바꾸기 전 언어가 그대로 남는다. `LocalizedMessage`는 두 언어를 함께 들고 있다가 그릴 때 현재 언어를 고르므로, 떠 있던 오류도 바로 새 언어로 바뀐다.

## 3. 리소스 파일

| 파일 | 내용 |
|---|---|
| `app/src/main/res/values/dogs_strings.xml` | 한국어(기본값) |
| `app/src/main/res/values-en/dogs_strings.xml` | 영어 |
| `app/src/main/res/values/strings.xml` | 앱 이름 |

**새 문구 추가 절차**

1. `values/dogs_strings.xml`에 한국어를, `values-en/dogs_strings.xml`에 같은 `name`으로 영어를 넣는다. 두 파일의 키 개수는 항상 같아야 한다.
2. 키 이름은 `dogs_` + 뜻이 드러나는 영어로 짓는다(예: `dogs_add_task`, `dogs_loading_your_group`). 숫자만 붙은 이름은 쓰지 않는다.
3. 숫자가 들어가는 문구는 서식 인자(`%1$d`, `%2$s`)를 쓰고, 개수에 따라 단어가 바뀌면 `plurals`를 쓴다(예: `1 member` / `3 members`).
4. 화면에서 `stringResource(R.string.키)`로 읽는다.

**영어 문구 기준**

- 문장 구분은 쉼표나 콜론을 쓴다. 가운뎃점(`·`)은 한국어 나열에만 쓴다.
- 좁은 카드에 들어가는 시간 길이는 줄여 쓴다(`2 hr 43 min`). 줄바꿈으로 단어가 홀로 떨어지지 않게 묶음 공백(` `)을 쓴다.
- 브랜드명 `DOGS`는 번역하지 않는다.

## 4. 서버 문구

서버 함수(`functions/*.js`)는 알림 제목·본문과 처리 사유를 **한국어 문장으로** 저장한다. 앱은 영어 모드일 때 `group/ServerMessages.kt`의 대응표에서 **글자까지 똑같은 문장**을 찾아 영어로 바꾼다.

```kotlin
"돌봄 요청이 도착했어요" -> "New care request"
```

- 가족이 직접 쓴 내용(요청 내용, 할 일 제목)은 번역하지 않는다. 대응표에 없는 문장은 그대로 보인다.
- `functions/test/android-server-messages.test.js`가 `care-requests.js`, `todo-changes.js`, `reminder-core.js`의 한국어 문구가 대응표에 모두 있는지 검사한다. 이 테스트는 대응표의 `"한국어" -> "영어"` 모양을 읽으므로 형식을 바꾸지 않는다.

**서버 문구를 바꾸거나 추가할 때**

1. `functions/*.js`의 문구를 고친다.
2. `ServerMessages.kt` 대응표에 새 한국어 문장과 영어를 넣는다(바꾼 경우 옛 문장은 이미 저장된 알림을 위해 남겨 둘지 판단한다).
3. `npm --prefix functions test`로 대조 테스트를 확인한다.
4. 서버 함수를 다시 배포해야 실제 알림에 반영된다.

## 5. 확인 방법

| 확인 | 방법 |
|---|---|
| 리소스 짝 | 두 `dogs_strings.xml`의 키 개수 비교 |
| 서버 문구 대응표 | `npm --prefix functions test` |
| 문구 함수 | `./gradlew :app:testDebugUnitTest` (`TextFormatTest`, `ErrorMessagesTest`, `DisplayLabelsTest` 등) |
| 화면 전체 | 에뮬레이터에서 `LanguageTest`, `EnglishLayoutTest` 실행 ([TESTING.md](TESTING.md)) |
| 눈으로 | 설정에서 English로 바꾼 뒤 홈·할 일·사진·그룹·알림함을 훑어보고, 오류 문구가 떠 있는 상태에서 언어를 바꿔 문구가 따라 바뀌는지 본다 |
