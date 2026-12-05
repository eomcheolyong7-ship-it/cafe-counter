# APK 만드는 방법

APK는 **GitHub가 대신 만들어 줍니다.** 내 컴퓨터에 안드로이드 스튜디오나 SDK를
설치할 필요가 없습니다.

한 번 만들어 둔 `app-debug.apk`를 폰으로 옮겨 탭하면 설치되고, **설치해서 쓰는
사람은 아무것도 설치할 필요가 없습니다.**

---

## 1. 저장소에 파일 올리기 (GitHub Desktop)

브라우저 드래그 앤 드롭은 `app` 같은 하위 폴더를 통째로 빠뜨리는 경우가 있어서,
GitHub Desktop 쓰는 쪽이 확실합니다.

1. GitHub Desktop에서 `cafe-counter` 저장소를 클론 (이미 했다면 생략)
2. **Repository → Show in Explorer** 로 클론된 폴더 열기
3. 그 폴더 안의 내용물을 **전부 지우기** (단, 숨김 폴더 `.git` 은 절대 지우지 말 것)
4. 이 프로젝트(`CafeCounter`) 폴더 안의 내용물을 **전부 복사해 넣기**
   - `app`, `keystore`, `.github`, `menu`, `scripts` 폴더와
     `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`,
     `README.md`, `BUILD.md`, `.gitignore`
   - 저장소 최상단에 `app` 폴더가 바로 보여야 맞습니다
5. GitHub Desktop으로 돌아오면 변경사항이 자동으로 잡힙니다 →
   커밋 메시지 입력 → **Commit to main** → **Push origin**

## 2. 빌드

push 하면 자동으로 빌드가 시작됩니다.

1. 저장소 웹페이지 → **Actions** 탭
2. `Build APK` 실행 항목을 열어 초록 체크가 뜰 때까지 대기 (3~5분)
   - 자동으로 안 돌았으면 좌측 `Build APK` → **Run workflow** 로 수동 실행
3. 성공하면 그 페이지 맨 아래 **Artifacts** → `app-debug-apk` 다운로드
4. 받은 zip을 풀면 `app-debug.apk`

## 3. 설치

1. `app-debug.apk`를 폰으로 옮겨서 탭 → 설치
   - "출처를 알 수 없는 앱" 설치 허용을 한 번 켜 줘야 할 수 있습니다
2. 앱 실행 → **설정 → 알림 접근 권한 설정** → 목록에서 CafeCounter 켜기
   - 이 권한은 앱 내부 팝업으로 받을 수 없고, 반드시 시스템 설정에서 수동으로
     켜야 합니다
   - **첫 설치 때 한 번만** 하면 됩니다

---

## 두 번째 빌드부터: 덮어쓰기 설치

`keystore/debug.keystore` 로 서명이 고정돼 있어서, 코드를 고치고 다시 빌드해도
**항상 같은 서명**으로 APK가 나옵니다. 그래서 새 APK를 그냥 탭해서 설치하면
기존 앱을 지우지 않아도 업데이트되고, **저장된 카운트와 알림 접근 권한이 그대로
유지됩니다.**

---

## 빌드가 실패하면

Actions 실행 항목을 열고, 빨간 X가 난 단계를 클릭해서 펼치면 로그가 나옵니다.
마지막 부분의 에러 메시지가 원인입니다.

이미 해결한 것들 (참고):

- **`android-actions/setup-android` 액션**: SDK 라이선스 동의를 사람이 터미널에서
  `y`를 눌러야 하는 방식으로 띄워서, 답해 줄 사람이 없는 자동화 환경에서는 거기서
  멈춥니다. 이 프로젝트는 그 액션을 쓰지 않고, `yes`를 미리 흘려보내 비대화형으로
  동의시킵니다.
- **`gradle.properties` 누락**: `android.useAndroidX=true` 가 없으면
  "This project uses AndroidX dependencies, but the 'android.useAndroidX' property
  is not enabled" 로 실패합니다. 이 파일이 저장소 최상단에 있어야 합니다.
