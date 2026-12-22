# CNC 절삭조건 계산기 (Android WebView 앱 프로젝트)

최신 `CNC_절삭조건_계산기-v7.html`이 `app/src/main/assets/index.html`에 내장된 안드로이드 WebView 앱 프로젝트입니다.
인터넷 없이 오프라인에서 바로 동작하며, 저장된 조건(`localStorage`)과 클립보드 복사, 국내 7개 공구사 공식 카탈로그 외부 링크 열기를 모두 지원합니다.

---

## 방법 1: PC에 프로그램 설치 없이 무료로 APK 뽑기 (GitHub Actions 자동 빌드)

1. [GitHub](https://github.com)에 로그인 후 새 저장소(New repository)를 하나 만듭니다.
2. 이 ZIP 파일의 압축을 푼 뒤, 안의 모든 파일/폴더를 해당 저장소에 업로드(Commit)합니다.
3. 저장소 상단 **Actions** 탭을 열면 `Build Android APK` 작업이 자동으로 실행됩니다. (약 2~3분 소요)
4. 녹색 체크(완료)가 뜨면 해당 작업을 클릭하고, 하단 **Artifacts → `CNC-Cutting-Calculator-APK`**를 눌러 `.apk` 파일을 다운로드합니다.
5. 다운로드한 `app-debug.apk`를 스마트폰으로 옮겨 설치하면 완료됩니다.

## 방법 2: Android Studio에서 직접 빌드하기

1. Android Studio에서 압축을 푼 폴더를 **Open** 합니다.
2. Gradle 동기화가 끝나면 상단 메뉴 **Build → Build Bundle(s) / APK(s) → Build APK(s)**를 클릭합니다.
3. `app/build/outputs/apk/debug/app-debug.apk` 파일이 생성됩니다.

## 나중에 HTML만 업데이트하고 싶을 때

`app/src/main/assets/index.html` 파일만 새 HTML 내용으로 교체한 뒤 다시 빌드하면 앱이 즉시 업데이트됩니다.
