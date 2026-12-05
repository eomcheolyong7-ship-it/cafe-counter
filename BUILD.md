# APK 만드는 방법

APK 파일은 한 번만 만들면 됩니다. 만들어진 `app-debug.apk`를 폰으로 옮겨서
탭하면 설치되고, **설치해서 쓰는 사람은 안드로이드 스튜디오나 SDK가 전혀 필요 없습니다.**

아래 세 가지 방법 중 하나만 선택하면 됩니다.

---

## 방법 A. 아무것도 설치하지 않고 GitHub에서 빌드 (추천)

내 컴퓨터에는 아무것도 설치하지 않습니다. GitHub 서버에 이미 안드로이드 SDK가
깔려 있어서 거기서 빌드하고 결과물만 내려받는 방식입니다.

1. GitHub에 로그인 → 우측 상단 `+` → **New repository** → 이름 아무거나(예: `cafe-counter`)
   → Private으로 만들어도 됩니다 → Create repository
2. 만들어진 저장소 페이지에서 **uploading an existing file** 링크 클릭
3. 압축을 푼 `CafeCounter` 폴더 **안의 내용물 전체**를 드래그해서 업로드 → Commit changes
   - 폴더째로 올리면 경로가 한 단계 깊어져서 빌드가 실패합니다. `app`, `.github`,
     `settings.gradle.kts`, `build.gradle.kts` 가 저장소 최상단에 보여야 맞습니다.
4. 업로드가 끝나면 자동으로 빌드가 시작됩니다. 상단 **Actions** 탭 클릭 →
   `Build APK` 실행 항목 클릭 (시작이 안 되어 있으면 좌측 `Build APK` →
   `Run workflow` 버튼으로 수동 실행)
5. 초록색 체크가 뜨면(3~5분 소요) 그 페이지 맨 아래 **Artifacts** 항목의
   `app-debug-apk` 를 클릭해서 다운로드
6. 받은 zip을 풀면 `app-debug.apk` 가 나옵니다. 이 파일을 폰으로 옮겨서 탭 → 설치
   - "출처를 알 수 없는 앱" 설치 허용을 한 번 켜줘야 할 수 있습니다

빌드가 빨간 X로 실패하면 Actions 로그의 마지막 에러 메시지를 확인하세요.

---

## 방법 B. Android Studio 설치 (가장 단순함)

1. `developer.android.com/studio` 에서 Android Studio 다운로드 → 설치
   (설치 마법사가 안드로이드 SDK를 자동으로 같이 받아줍니다. 용량 몇 GB)
2. Android Studio에서 **Open** → 압축 푼 `CafeCounter` 폴더 선택 → Gradle sync 대기
3. 메뉴 **Build → Build Bundle(s) / APK(s) → Build APK(s)**
4. 완료 알림의 **locate** 클릭 → `app/build/outputs/apk/debug/app-debug.apk`
5. 이 파일을 폰으로 옮겨서 탭 → 설치

---

## 방법 C. 커맨드라인 툴만 설치 (IDE 없이, 약 100MB)

1. JDK 17 설치 (예: Temurin 17)
2. `developer.android.com/studio` 페이지 맨 아래 **Command line tools only** 다운로드
3. 압축을 풀고 SDK 설치:
   ```
   sdkmanager "platform-tools" "platforms;android-34" "build-tools;34.0.0"
   ```
4. 환경변수 `ANDROID_HOME` 을 SDK 경로로 지정
5. `CafeCounter` 폴더에서:
   ```
   gradle assembleDebug
   ```
   (Gradle 8.7 이상 필요)
6. `app/build/outputs/apk/debug/app-debug.apk` 생성 → 폰으로 옮겨서 설치

---

## 설치 후 반드시 해야 하는 설정

앱을 설치한 뒤 **"알림 접근 권한 설정"** 버튼을 눌러 시스템 설정으로 이동해서
이 앱의 알림 접근을 켜줘야 카운트가 동작합니다. 이 권한은 앱 내부 팝업으로는
받을 수 없고, 반드시 설정 화면에서 수동으로 켜야 합니다. 이 설정은 **첫 설치
때 한 번만** 하면 되고, 이후 새 APK로 덮어 설치해도 유지됩니다.

## 두 번째 빌드부터: 패치처럼 덮어쓰기

이 프로젝트는 `keystore/debug.keystore` 라는 고정된 서명 키를 쓰도록 설정돼
있습니다. 그래서:

- 코드를 조금 고치고 다시 빌드해도(방법 A/B/C 어떤 걸로든) **항상 같은 서명**으로
  APK가 나옵니다.
- 새로 받은 `app-debug.apk` 를 폰에서 그냥 탭해서 설치하면, 기존 앱을 지우지
  않아도 **자동으로 업데이트**됩니다 (안드로이드가 "앱 업데이트" 취급).
- 저장된 카운트(SharedPreferences)와 알림 접근 권한이 그대로 유지됩니다.

즉 한 번만 위 단계를 따라 설치해 두면, 이후 `Targets.kt` 에 가게를 추가하거나
사소한 로직을 바꿀 때마다 매번 삭제 후 재설치할 필요 없이 **새 APK를 덮어
설치하는 것만으로** 끝납니다.
