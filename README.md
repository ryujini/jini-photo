# 📸 지니포토 (jini-photo)

사진 한 장을 고르고, 폰 안에서만 도는 AI 로 다듬는 안드로이드 사진 편집 앱입니다.
**인터넷도, API 키도, 요금도 필요 없습니다.** 모델은 모두 APK 안에 들어 있습니다.

- 패키지: `com.ryujini.jiniphoto`
- 버전: `1.1.5` (versionCode 7)
- 지원: Android 8.0(API 26) 이상, targetSdk 34
- 언어: 한국어 UI

## v1.1.5 에서 달라진 점

1. **피부가 흐려지던 문제를 고쳤습니다.** v1.1.4 는 피부를 균일 박스 블러 쪽으로 최대 86% 밀어 버리고
   고주파(모공·피부결)는 6~22%만 되살려서, 어느 프리셋을 골라도 수염·턱선·눈가까지 안개 낀 것처럼 뭉개졌습니다.
   `SkinRetouch` 를 **경계 보존 3단 합성**으로 다시 썼습니다.
   - 명암 차이 12 이하만 '얼룩'으로 보고 정리하고, 40 이상(수염·콧대·턱선·눈가)은 **한 픽셀도 건드리지 않습니다**.
   - 고주파(모공·피부결)는 **100% 이상** 그대로 살립니다(프리셋 105~114%).
   - 2차 블러를 0.055~0.085(짧은 변 기준)로 키워, 잡티 크기의 얼룩을 제대로 덮게 했습니다.
   - 같은 사진에서 측정: v1.1.4 는 선명도 49%·피부결 45%로 떨어졌고, v1.1.5 는 선명도 123%·피부결 126%를 유지합니다.
     (`tools/retouch-check` 로 눈으로 확인하는 비교 이미지를 만들 수 있습니다)
2. **"얼굴을 찾을 수 없다"는 간헐적 실패를 없앴습니다.** 얼굴 탐지를 `@Synchronized` 로 감싸고
   **다단계 폴백**(GPU→CPU → 신뢰도 0.25 → 긴 변 640px 축소본)을 넣었습니다. 성공한 조건은 기억해 다음 사진에서 먼저 씁니다.
3. **상세 조절 슬라이더가 실시간으로 반영됩니다.** '적용'을 누르지 않아도 150ms 뒤 960px 미리보기로 바로 보여 주고,
   손을 뗀 뒤(700ms)에는 2048px 고화질로 다시 그립니다. 계산 중에 값을 바꾸면 이전 결과는 버리고 최신 값만 반영합니다.
4. **원본 비교가 확대·이동 상태를 유지합니다.** 핀치로 확대해 둔 배율·위치 그대로 원본과 보정본이 바뀝니다.
   (미리보기 갱신에도 같은 방식을 써서 사진이 튀지 않습니다)

## 이전 버전 (v1.1.4 · v1.1.3) 에서 달라진 점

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
| 피부만 깔끔 | 윤곽·몸매 워핑 0 — 경계 보존 피부 정돈만 |

- 피부 수치(v1.1.5): 잡티 세기 0.42~0.78 · 색 얼룩 세기 0.32~0.60 · 피부결 105~114% (프리셋마다 다름)
- `상세 조절` 슬라이더는 움직이는 즉시 사진에 반영되고, 손을 떼면 고해상도로 다시 그립니다.

- 품질: `빠른 보정`(1280px · 얼굴 1명 · 몸매 슬림 없음 · 격자 96) / `고퀄리티`(1600px · 얼굴 3명 ·
  Pose Landmarker Heavy + 분할 마스크 · 격자 128/160).
- GPU 델리게이트를 먼저 시도하고, 기기에서 안 되면 자동으로 CPU 로 내려갑니다(GPU→CPU 폴백).

### 2. 📝 글자 추출 (OCR)
- **전체 인식** / **영역 지정** 후 인식, 결과 복사.
- ML Kit 한국어(`text-recognition-korean`) + 라틴(`text-recognition`) 인식기를 함께 돌려 줄 단위로 합칩니다.

### 공통
- **원본 비교**: 버튼을 누르고 있는 동안 갤러리 원본이 보입니다(확대·이동한 위치 그대로).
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

### 눈으로 확인하는 피부 보정 검사

`tools/retouch-check/RetouchCheck.java` 는 사진 한 장에 **앱과 똑같은 `SkinRetouch` + `BEAUTY_SELFIE`** 를
실행해서 `BEFORE / v1.1.4 / v1.1.5` 비교 이미지를 만듭니다. (JVM 에는 MediaPipe 가 없으므로 피부 마스크는
얼굴 자리 타원 + 피부톤으로 근사) 선명도·피부결·얼룩 수치를 함께 찍어 줍니다.

```bash
javac -cp app/build/tmp/kotlin-classes/debug -d out tools/retouch-check/RetouchCheck.java
java  -cp out:app/build/tmp/kotlin-classes/debug:<kotlin-stdlib.jar> RetouchCheck <사진> <출력.png>
```

## 테스트

- `RetouchPresetTest` — 프리셋 5종의 수치, 상세 조절 슬라이더 왕복 변환
- `QuinticFalloffTest` — 5차 스무스스텝(양 끝 값·기울기 0·단조·대칭)
- `MeshWarpTest` — 이동량·격자 보간·당기는 방향, 턱선/광대/턱 길이, 몸매 슬림 실루엣
- `MeshSkinMaskTest` — 얼굴 안쪽 피부, 눈·입술 제외, 테두리 페더링
- `SkinRetouchTest` — 경계 보존 합성, 잡티 감소, 고주파 보존(95% 이상), 수염·턱선 경계 유지(90% 이상), 피부 톤
- `FaceDetectPlanTest` — 얼굴 탐지 다단계 폴백 순서·축소 크기·좌표 변환
- `PreviewGateTest` — 슬라이더 미리보기 합치기(최신 값만)·디바운스 시간
- `ZoomImageViewTest` · `CompareZoomTest` — 확대·이동 상태 유지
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
