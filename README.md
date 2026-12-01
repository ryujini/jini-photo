# 📸 지니포토 (jini-photo)

사진 한 장을 고르고, 폰 안에서만 도는 AI 로 다듬는 안드로이드 사진 편집 앱입니다.
**인터넷도, API 키도, 요금도 필요 없습니다.** 모델은 모두 APK 안에 들어 있습니다.

- 패키지: `com.ryujini.jiniphoto`
- 버전: `1.1.3` (versionCode 5)
- 지원: Android 8.0(API 26) 이상, targetSdk 34
- 언어: 한국어 UI

## v1.1.3 에서 달라진 점

1. **캐리커처와 AI 지우개를 완전히 삭제했습니다.** 탭·코드(`engine/caricature`, `engine/inpaint`)·
   모델(`animeganv2_hayao_256.tflite` 4.2MB, `migan_512_places2.tflite` 15.6MB)·LaMa 내려받기·지우개 브러시·
   관련 테스트를 모두 걷어냈습니다. ML Kit 인물분리/얼굴/포즈 의존성과 TensorFlow Lite 의존성도 함께 빠졌습니다.
2. **스튜디오급 인물 보정으로 새로 만들었습니다.**
   - **MediaPipe Face Landmarker(468점)** 로 얼굴 메시를 얻고, **Pose Landmarker Heavy** 로 관절과 인물 분할
     마스크를 얻습니다. 둘 다 APK 내장(`assets/models`)이라 오프라인에서 동작합니다.
   - **5차 스무스스텝(`quinticFalloff`) 메시 워핑** — 468점에서 턱선 · 광대 · 턱 길이를, 포즈+마스크에서 몸매를
     당깁니다. 이동량은 격자(128/160) 위에 계산해 픽셀마다 양선형으로 보간하므로, 경계에 선이나 계단이 생기지
     않고 배경 왜곡이 최소입니다(역방향 매핑이라 구멍·겹침 없음).
   - **2단 주파수 분리(`retouchSkinDualFreq`)** — 눈·입술·머리카락을 뺀 피부 마스크(페더링 적용)에만
     1차 미세 블러 + 2차 광역 블러로 저주파 잡티·얼룩을 정리하고, 고주파(모공·피부결)는 배율을 곱해 살립니다.
3. **프리셋 5종 + 상세 조절 + 품질 토글.**
   `증명·여권` · `스튜디오 화보` · `전신 스냅` · `뷰티 셀카` · `피부만 깔끔`, 그리고 슬라이더 7개
   (`V라인(턱선)` · `광대` · `턱 길이` · `몸매 슬림` · `미세 잡티` · `피부 톤` · `피부결`)로 직접 맞추는 `상세 조절`.
   **`빠른 보정`**(1280px 사본, 얼굴 1명, 몸매 슬림 생략)과 **`고퀄리티`**(1600px, 얼굴 3명, 포즈 Heavy + 분할)를
   버튼으로 오갑니다.

## 기능

### 1. ✨ 인물 보정 — 스튜디오 프리셋

| 프리셋 | 성격 |
| --- | --- |
| 증명·여권 | 윤곽은 거의 그대로, 잡티만 살짝 (격자 128) |
| 스튜디오 화보 | 표준. 턱선 2.8% · 광대 2.2% · 턱 -0.8% · 몸매 2.4% |
| 전신 스냅 | 몸매 위주(3.0%), 얼굴은 약하게 |
| 뷰티 셀카 | V라인·광대 강조, 잡티 강하게, 피부결 살리기 |
| 피부만 깔끔 | 윤곽·몸매 워핑 0 — 2단 주파수 피부 정돈만 |

- 품질: `빠른 보정`(1280px · 얼굴 1명 · 몸매 슬림 없음 · 격자 96) / `고퀄리티`(1600px · 얼굴 3명 ·
  Pose Landmarker Heavy + 분할 마스크 · 격자 128/160).
- GPU 델리게이트를 먼저 시도하고, 기기에서 안 되면 자동으로 CPU 로 내려갑니다(GPU→CPU 폴백).

### 2. 📝 글자 추출 (OCR)
- **전체 인식** / **영역 지정** 후 인식, 결과 복사.
- ML Kit 한국어(`text-recognition-korean`) + 라틴(`text-recognition`) 인식기를 함께 돌려 줄 단위로 합칩니다.

### 공통
- **원본 비교**: 버튼을 누르고 있는 동안 갤러리 원본이 보입니다.
- **되돌리기**: 최근 4단계.
- **저장하지 않은 편집**: 다른 탭으로 옮기면 자동으로 버립니다.
- **갤러리에 저장**: `Pictures/지니포토` 앨범(MediaStore)에 JPEG 저장, Android 9 이하에서는 저장 권한 요청.
- **공유**: `FileProvider` + `ACTION_SEND`.
- **인앱 업데이트**: GitHub 릴리스의 APK 를 백그라운드(포그라운드 서비스)로 내려받아, 알림을 누르면 바로 설치
  화면을 엽니다. 앱을 열 때 새 버전이 있으면 와이파이에서 조용히 미리 받아 둡니다.

## 폰 안의 AI 모델

| 쓰임 | 파일 / 구성 | 크기 | 라이선스 |
| --- | --- | --- | --- |
| 얼굴 메시 468점 | `assets/models/face_landmarker.task` (MediaPipe) | 3.7MB | Apache-2.0 |
| 몸매·관절·분할 | `assets/models/pose_landmarker_heavy.task` (MediaPipe) | 30.6MB | Apache-2.0 |
| 얼굴·포즈 실행 | `com.google.mediapipe:tasks-vision` | (의존성) | Apache-2.0 |
| 글자 추출 | ML Kit text-recognition(-korean) | (의존성) | Google ML Kit |

MediaPipe 모델 내려받기 주소(빌드 시 그대로 APK 에 넣음):
`https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task`,
`https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_heavy/float16/1/pose_landmarker_heavy.task`

## 빌드

```bash
./gradlew :app:testDebugUnitTest     # 단위 + Robolectric 테스트
./gradlew assembleRelease            # 고정 서명 키가 있으면 그 키로 서명
```

CI(GitHub Actions `Build APK`)는 `app/build.gradle.kts` 의 `versionName` 을 읽어 `v{버전}` 릴리스에 APK 를 붙입니다.

## 테스트

- `RetouchPresetTest` — 프리셋 5종의 수치, 상세 조절 슬라이더 왕복 변환
- `QuinticFalloffTest` — 5차 스무스스텝(양 끝 값·기울기 0·단조·대칭)
- `MeshWarpTest` — 이동량·격자 보간·당기는 방향, 턱선/광대/턱 길이, 몸매 슬림 실루엣
- `MeshSkinMaskTest` — 얼굴 안쪽 피부, 눈·입술 제외, 테두리 페더링
- `SkinRetouchTest` — 2단 주파수 분리, 잡티 감소, 고주파 보존, 피부 톤
- `FastBlurTest` — 미끄러지는 합 박스 흐림이 정석 구현과 같은 값
- `StudioPipelineTest` — 얼굴 없음/피부만/몸매, 품질별 격자
- `RetouchPanelUiTest` (Robolectric) — 프리셋·품질 토글·상세 슬라이더, 캐리커처/지우개 UI 부재
- `BuiltInModelsTest` — 내장 모델이 얼굴·포즈 두 개뿐인지
- `EditSessionTest` · `MainActivityModeSwitchTest` · `ImageAndOcrUtilTest` · `ReleasesTest` · `Update*` — 기존 규칙·유틸·업데이트

## 알려진 한계

- 개발 환경에는 안드로이드 기기·에뮬레이터가 없어 **실기기 실행은 사용자가 확인**해야 합니다.
- 기기에 따라 MediaPipe GPU 델리게이트가 느리거나 실패할 수 있어, 그때는 CPU 로 자동 전환됩니다.
  고퀄리티 모드는 사진 한 장에 수 초가 걸릴 수 있습니다.
- 얼굴을 찾지 못하면 보정하지 않고 안내만 합니다. 몸매 슬림은 포즈를 찾은 전신 사진에서만 동작합니다.
