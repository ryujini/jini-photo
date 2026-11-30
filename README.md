# 📸 지니포토 (jini-photo)

사진 한 장을 고르고, 네 가지 AI 편집을 바로 해 보는 안드로이드 사진 편집 앱입니다.
캐리커처 · 인물 보정 · AI 지우개는 Google Gemini 이미지 모델을 쓰고,
글자 추출(OCR)은 휴대폰 안에서만 도는 ML Kit 으로 처리합니다.

- 패키지: `com.ryujini.jiniphoto`
- 버전: `1.0.0` (versionCode 1)
- 지원: Android 8.0(API 26) 이상, targetSdk 34
- 언어: 한국어 UI

## 기능

### 1. 🎨 캐리커처
고른 사진을 손그림 캐리커처로 바꿉니다. 얼굴 특징은 살짝 과장하되
사람을 알아볼 수 있게, 원본의 구도와 배경은 그대로 유지하도록 프롬프트를 넣었습니다.

### 2. ✨ 인물 보정
피부결과 모공을 살린 자연스러운 리터칭을 요청합니다. 이목구비·헤어·옷·배경은
건드리지 않고, 플라스틱처럼 뭉개진 피부가 나오지 않도록 지시합니다.
인물 사진에서 안전 필터가 과하게 막지 않도록 `BLOCK_ONLY_HIGH` 로 요청합니다.

### 3. 🪄 AI 지우개
사진 위를 손가락으로 문지르면 지울 자리가 마젠타색으로 표시됩니다.

- 붓 굵기 슬라이더
- 한 획 취소 / 전체 지우기
- ‘표시한 부분 지우기’를 누르면, 표시가 구워진 사본과
  “마젠타로 칠한 부분을 지우고 배경을 자연스럽게 채워 달라”는 프롬프트를 함께 보냅니다.
  선택 영역의 위치(%)도 프롬프트에 들어갑니다.

### 4. 📝 글자 추출 (OCR)
- **전체 인식**: 사진 전체의 글자를 읽습니다.
- **영역 지정**: 사진 위를 끌어 사각형을 만든 뒤 그 부분만 읽습니다.
- 결과는 대화상자에 보여 주고 **복사** 버튼으로 클립보드에 담습니다.

ML Kit 한국어 인식기(`text-recognition-korean`)와 기본 라틴 인식기(`text-recognition`)를
함께 돌려 줄 단위로 합칩니다. 인터넷도 API 키도 필요 없습니다.

### 공통
- **원본 비교**: 버튼을 누르고 있는 동안 원본이 보입니다.
- **되돌리기**: 최근 4단계까지 되돌립니다.
- **갤러리에 저장**: `Pictures/지니포토` 앨범(MediaStore)에 JPEG 로 저장합니다.
  Android 9 이하에서는 저장 권한을 요청합니다.
- **공유**: `FileProvider` + `ACTION_SEND` 로 다른 앱에 사진을 넘깁니다.
- **설정**: Gemini API 키와 이미지 모델을 앱 안에서 바꿀 수 있습니다.

## Gemini 이미지 모델

2026-12 기준 [공식 문서](https://ai.google.dev/gemini-api/docs/image-generation)의
Nano Banana 계열 모델을 `generateContent` 의 `responseModalities: ["TEXT", "IMAGE"]` 로 호출합니다.

| 모델 | 설명 |
| --- | --- |
| `gemini-nano-banana-2.1` | 기본값. 문서가 권장하는 이미지 생성·편집 모델 |
| `gemini-3.1-flash-image` | Nano Banana 2 (이전 세대 주력) |
| `gemini-2.5-flash-image` | Nano Banana (레거시) |

선택한 모델이 404 이거나 “모델이 이 기능을 지원하지 않는다”는 400 응답이면
다음 모델로 자동 재시도합니다. 키 오류(401/403), 할당량(429), 서버 오류(5xx)는
모델을 바꿔도 같으므로 재시도하지 않고 안내만 합니다.

요청은 다음 모양입니다.

```json
POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent
x-goog-api-key: <API 키>

{
  "contents": [{ "role": "user", "parts": [
    { "text": "<프롬프트>" },
    { "inline_data": { "mime_type": "image/jpeg", "data": "<base64>" } }
  ]}],
  "generationConfig": { "responseModalities": ["TEXT", "IMAGE"], "candidateCount": 1 }
}
```

## API 키 넣는 방법

키는 저장소에 절대 들어가지 않습니다. 두 가지 방법이 있습니다.

1. **앱 안에서**: 오른쪽 위 ⚙ → Gemini API 키에 붙여 넣고 저장.
   키는 기기의 `SharedPreferences` 에만 남습니다.
2. **빌드할 때**: 환경 변수로 심습니다.

   ```bash
   GEMINI_API_KEY=AIza... ./gradlew :app:assembleDebug
   ```

앱에 저장한 키가 있으면 그 키가 우선하고, 없으면 빌드에 심은 키를 씁니다.
글자 추출은 키 없이 동작합니다.

## 빌드

```bash
export JAVA_HOME=/workspace/.toolchain/jdk
export ANDROID_HOME=/workspace/.toolchain/sdk
export GRADLE_USER_HOME=/workspace/.gradle-home
export GRADLE_OPTS="-Xmx2g -XX:MaxMetaspaceSize=512m -XX:ActiveProcessorCount=1 -XX:+UseSerialGC -Xss256k -Duser.home=/workspace"

/workspace/.toolchain/gradle-8.7/bin/gradle :app:testDebugUnitTest --no-daemon --no-build-cache
/workspace/.toolchain/gradle-8.7/bin/gradle :app:assembleDebug --no-daemon --no-build-cache
```

- JDK 17, Gradle 8.7, Android Gradle Plugin 8.5.2, Kotlin 1.9.24
- `local.properties` 의 `sdk.dir` 는 저장소에 올리지 않습니다(`.gitignore`).
- 이 작업 환경은 프로세스/스레드 수 제한이 있어 `gradle.properties` 에서
  Kotlin 컴파일을 in-process 로 돌리고 워커를 1개로 줄였습니다.
  `-Duser.home` 은 디버그 키스토어(`~/.android/debug.keystore`)를 찾기 위한 것입니다.

APK: `app/build/outputs/apk/debug/app-debug.apk` (약 47MB, ML Kit 한국어 모델 포함)

## release 서명

`app/build.gradle.kts` 는 다음 환경 변수가 모두 준비되면 **고정 release 키**로 서명합니다.
같은 키로 계속 서명하면 새 버전을 지우지 않고 덮어 설치할 수 있습니다.

| 환경 변수 | 뜻 |
| --- | --- |
| `SIGNING_KEY_FILE` | 키스토어 파일 경로 |
| `SIGNING_KEYSTORE_B64` | 키스토어를 base64 로 담은 값(파일 경로 대신 사용) |
| `SIGNING_STORE_PASS` | 키스토어 비밀번호 |
| `SIGNING_ALIAS` (또는 `SIGNING_KEY_ALIAS`) | 키 별칭 |
| `SIGNING_KEY_PASS` | 키 비밀번호 |

준비되지 않으면 debug 키로 서명합니다.
GitHub Actions 로 빌드하려면 `artifacts/build.yml.proposed` 를
`.github/workflows/build.yml` 로 붙여 넣고 secret 을 등록하세요.

## 구조

```
app/src/main/java/com/ryujini/jiniphoto/
├── MainActivity.kt            화면·흐름·권한·대화상자
├── ai/PromptTemplates.kt      기능별 프롬프트(순수 Kotlin)
├── data/ApiKeyStore.kt        키·모델 저장(SharedPreferences)
├── data/ApiKeyResolver.kt     앱 키 → 빌드 키 대체 규칙(순수 Kotlin)
├── image/BitmapLoader.kt      EXIF 회전, 축소, 자르기
├── image/ImageSaver.kt        MediaStore 저장, FileProvider 공유
├── image/Scaling.kt           크기 계산(순수 Kotlin)
├── mask/MaskOverlayView.kt    손가락 브러시·영역 선택 overlay
├── mask/MaskCompositor.kt     마스크를 사본에 굽기
├── mask/MaskGeometry.kt       화면↔사진 좌표 변환(순수 Kotlin)
├── net/GeminiRequestBuilder.kt  요청 JSON 생성(순수 Kotlin)
├── net/GeminiResponseParser.kt  응답 이미지 파싱(순수 Kotlin)
├── net/GeminiModels.kt          모델 목록·자동 재시도(순수 Kotlin)
├── net/GeminiErrors.kt          오류 분류(순수 Kotlin)
├── net/GeminiImageClient.kt     HTTP 호출
└── ocr/TextOcr.kt, OcrTextMerger.kt  ML Kit 글자 인식·결과 합치기
```

## 테스트

`app/src/test/java/...` 에 JVM 단위 테스트 55개가 있습니다.

- `GeminiRequestBuilderTest` — 요청 JSON 모양, 파트 순서, responseModalities, 안전 설정, 이스케이프
- `GeminiResponseParserTest` — inlineData/inline_data, 글만 온 응답, API 오류, 안전 차단, 깨진 JSON
- `MaskGeometryTest` — fitCenter 변환, 브러시 굵기, 자국 경계, 영역 최소 크기, 영역 자르기
- `ApiKeyResolverTest` — 앱 키 우선, 빌드 키 대체, 공백 처리, 마스킹
- `GeminiModelsTest` — 모델 순서·중복 제거, 404/400 재시도 판단
- `GeminiErrorsTest` — 키/할당량/모델/차단/네트워크 분류
- `PromptTemplatesTest` — 기능별 프롬프트 문구

```bash
./gradlew :app:testDebugUnitTest
```

## 라이선스

GNU General Public License v3.0 (`LICENSE`)
