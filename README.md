# 📸 지니포토 (jini-photo)

사진 한 장을 고르고, 폰 안에서만 도는 AI 로 네 가지 편집을 해 보는 안드로이드 사진 편집 앱입니다.
**인터넷도, API 키도, 요금도 필요 없습니다.** (고화질 지우개 모델만 와이파이에서 한 번 내려받습니다.)

- 패키지: `com.ryujini.jiniphoto`
- 버전: `1.1.2` (versionCode 4)
- 지원: Android 8.0(API 26) 이상, targetSdk 34
- 언어: 한국어 UI

## v1.1.2 에서 달라진 점

1. **업데이트 다운로드가 화면을 떠나도 멈추지 않습니다.** 인앱 업데이트를 `UpdateDownloadService`
   (포그라운드 서비스 · `dataSync`)로 옮겨, 다른 앱으로 옮겨 가거나 화면이 꺼져도 APK 를 계속 받고
   알림바에 진행률을 보여 줍니다. 받는 동안에는 `cacheDir/updates/` 에 `.part` 로만 쓰고, 크기와
   APK 머리글을 확인한 뒤에만 진짜 이름으로 바꿉니다.
2. **완료 알림을 누르면 바로 설치 화면이 열립니다.** DownloadManager 기본 알림처럼 '내 파일'로 보내지 않고,
   앱 전용 FileProvider 주소(`FLAG_GRANT_READ_URI_PERMISSION`)를 `InstallPromptActivity` 가 넘겨
   안드로이드 패키지 설치 화면을 곧바로 띄웁니다.
3. **앱을 열면 새 버전을 조용히 미리 받아 둡니다.** 시작할 때 `releases/latest` 를 확인해 새 버전이 있으면
   와이파이(요금 없는 연결)에서 사용자 조작 없이 미리 받고, 다 받으면 인앱에서
   "새 버전(vX.Y.Z)이 준비됐어요. 지금 업데이트할까요?" 를 물어봅니다. '업데이트'를 누르면 기다림 없이
   바로 설치 화면이 열리고, '나중에'를 누르면 그 버전은 다시 묻지 않습니다(설정에서 직접 설치 가능).
4. Android 13+ 알림 권한(`POST_NOTIFICATIONS`)과 중복 내려받기 방지를 넣었습니다.

## v1.1.1 에서 달라진 점

1. **Google Gemini 를 걷어냈습니다.** 설정의 Gemini 모드·API 키·모델 선택 UI 와 `GeminiClient` 호출을 모두 없애고,
   **온디바이스 사진 처리 단일 모드**로 정리했습니다. 사진 편집에 쓰이지 않던 1.6GB 텍스트 모델(Gemma/Qwen)
   다운로드·공유 UI(`SharedModelDownloader`, `ModelShare`)도 함께 지워 APK 와 앱 구조가 가벼워졌습니다.
2. **저장하지 않고 탭을 옮기면 원본으로 돌아갑니다.** 한 탭에서 편집한 뒤 💾 저장을 누르지 않고 다른 모드 탭을
   누르면, 저장하지 않은 변경을 버리고 원본으로 자동 복원합니다. 저장을 마친 사진은 그대로 남습니다.
   저장 버튼은 가로 스크롤 밖에 고정해 늘 보이게 하고, 저장할 편집이 있으면 색을 꽉 채워 강조합니다.
3. **캐리커처 = 무료 온디바이스 만화 AI (AnimeGANv2 TFLite).** 모델 파일을 APK `assets/models/` 에 넣고
   TensorFlow Lite 로 직접 추론합니다.
4. **인물 보정 = Google ML Kit.** 인물·배경 분리(segmentation-selfie) + 얼굴 윤곽(face-detection) +
   포즈 관절(pose-detection)로 배경 아웃포커싱·피부 잡티·5~8% 슬림 보정을 합니다.
5. **물체 지우개 = APK 내장 MI-GAN + 와이파이에서 내려받는 LaMa.** 설치 직후에는 내장 MI-GAN 으로 바로 지우고,
   LaMa(고화질)를 다 받으면 자동으로 LaMa 로 바뀝니다.

## 기능

### 1. 🎨 캐리커처 — AnimeGANv2 (Hayao)
- 사진을 256×256 으로 맞춰 만화로 그리고, 원래 크기로 늘려 돌려줍니다(원본 결 15% 섞음).
- 모델: `assets/models/animeganv2_hayao_256.tflite` (4.2MB, fp16)
  - 원본 모델: [TachibanaYoshino/AnimeGANv2](https://github.com/TachibanaYoshino/AnimeGANv2) (Hayao 가중치)
  - 변환본: [PINTO_model_zoo 050_AnimeGANv2](https://github.com/PINTO0309/PINTO_model_zoo/tree/main/050_AnimeGANv2) float16
  - 입출력: `[1,256,256,3]` float32 (−1~1) → `[1,256,256,3]` tanh
- 라이선스: AnimeGANv2 원 저장소의 비상업적 사용 조건을 따릅니다(**개인·비상업용**).

### 2. ✨ 인물 보정 — ML Kit 인물 분리 + 얼굴 + 포즈
- `com.google.mlkit:segmentation-selfie` — 인물/배경 확률 마스크로 **배경만 아웃포커싱**(인물은 선명하게 유지)
- `com.google.mlkit:face-detection` — 얼굴 윤곽·눈·눈썹·입 윤곽을 찾아 **얼굴 안쪽 피부만** 매끈하게,
  눈·입·눈썹은 그대로 보존. 피부는 아주 조금 밝고 화사하게.
- `com.google.mlkit:pose-detection` — 어깨·팔·골반·허벅지 관절 좌표로 **5~8%만 슬림 워핑**
  (`SlimWarp`: 역방향 매핑이라 구멍·겹침이 없습니다)
- 모두 폰 안에서 도는 번들 모델이라 사진이 밖으로 나가지 않습니다.

### 3. 🪄 AI 지우개 — MI-GAN (내장) → LaMa (내려받기)
- 사진 위를 손가락으로 문질러 지울 곳을 표시하고 **‘표시한 부분 지우기’**를 누릅니다(붓 굵기·한 획 취소·전체 지우기).
- 모델은 512×512 한 장만 보므로, 지울 곳 주변을 넉넉히 담은 **정사각형 창**을 잘라 넣고 결과를 원래 자리에
  페더링해 붙입니다(`InpaintCrop` · `InpaintBlend`).
- 기본 모델: `assets/models/migan_512_places2.tflite` (15.6MB, fp16, **MIT**)
  - [Picsart-AI-Research/MI-GAN](https://github.com/Picsart-AI-Research/MI-GAN) (ICCV 2023)
  - 변환본: [litert-community/MI-GAN-512-Places2-LiteRT](https://huggingface.co/litert-community/MI-GAN-512-Places2-LiteRT)
  - 입력 `[1,4,512,512]` = concat(mask−0.5, rgb·mask), 출력 `[1,3,512,512]` (−1~1)
- 고화질 모델: **LaMa (Big-LaMa 512, fp16 · Apache-2.0)**
  - 배포본: [Xalcker/perspectia-models](https://huggingface.co/Xalcker/perspectia-models) `tflite/lama_big_dft_512_fp16.zip`
    (zip 95,116,821 B · 안의 `.tflite` 103,629,376 B · SHA-256 `c583378a…b394a81f`)
  - **와이파이일 때만**, 사용자를 방해하지 않고 백그라운드로 내려받습니다. 모바일 데이터로는 받지 않습니다.
  - `.part` 에 받고 → 압축을 풀어 → 크기와 SHA-256 을 확인한 뒤에만 진짜 모델 이름으로 바꿉니다.
    (중간에 꺼져도 반쯤 받은 파일이 모델로 쓰이지 않습니다. 다음에 이어받습니다.)
  - 다 받으면 지우개가 자동으로 LaMa 로 바뀌고, 파일이 깨졌거나 메모리가 모자라면 조용히 내장 MI-GAN 으로 돌아갑니다.

### 4. 📝 글자 추출 (OCR)
- **전체 인식** / **영역 지정** 후 인식, 결과 복사.
- ML Kit 한국어(`text-recognition-korean`) + 라틴(`text-recognition`) 인식기를 함께 돌려 줄 단위로 합칩니다.

### 공통
- **원본 비교**: 버튼을 누르고 있는 동안 갤러리 원본이 보입니다.
- **되돌리기**: 최근 4단계.
- **저장하지 않은 편집**: 다른 탭으로 옮기면 자동으로 버립니다(2번 항목).
- **갤러리에 저장**: `Pictures/지니포토` 앨범(MediaStore)에 JPEG 저장, Android 9 이하에서는 저장 권한 요청.
- **공유**: `FileProvider` + `ACTION_SEND`.
- **설정**: 고화질 지우개 모델 상태·내려받기·삭제, 앱 업데이트 확인.
- **인앱 업데이트**: GitHub 릴리스의 APK 를 백그라운드(포그라운드 서비스)로 내려받아, 알림을 누르면 바로 설치 화면을 엽니다.

## 폰 안의 AI 모델 (요약)

| 쓰임 | 파일 / 구성 | 크기 | 라이선스 |
| --- | --- | --- | --- |
| 캐리커처 | `assets/models/animeganv2_hayao_256.tflite` | 4.2MB | AnimeGANv2 (비상업) |
| 지우개(기본) | `assets/models/migan_512_places2.tflite` | 15.6MB | MIT |
| 인물 보정 | ML Kit segmentation-selfie · face-detection · pose-detection | (의존성에 포함) | Google ML Kit |
| 글자 추출 | ML Kit text-recognition(-korean) | (의존성에 포함) | Google ML Kit |
| 지우개(고화질) | LaMa 512 fp16, 첫 와이파이에서 내려받음 | 103.6MB | Apache-2.0 |

## 빌드

```bash
GEMINI 없음 · 키 설정 필요 없음
./gradlew :app:testDebugUnitTest     # 단위 + Robolectric 테스트
./gradlew assembleRelease            # 고정 서명 키가 있으면 그 키로 서명
```

CI(GitHub Actions `Build APK`)는 `app/build.gradle.kts` 의 `versionName` 을 읽어 `v{버전}` 릴리스에 APK 를 붙입니다.

## 테스트

- `EditSessionTest` — 저장/탭 이동 시 원본 복원 규칙
- `MainActivityModeSwitchTest` (Robolectric) — 실제 화면에서 탭 전환 복원, 저장 후 유지, 저장 버튼 고정·강조
- `ModelAssetsTest` — APK 에 들어간 `.tflite` 가 내려받은 그대로인지(크기·SHA-256) + 입출력 텐서 모양
- `InpaintCropTest` — 지우개 창 잡기·마스크 옮기기·채운 그림 붙이기(페더링)
- `ModelInstallerTest` — `.part` 내려받기 → 검증 → 이름 바꾸기, 실패 시 폐기, 모델 선택/폴백, 자동 다운로드 규칙
- `SlimWarpTest` — 허리 폭이 5~8% 줄고 머리·발은 그대로, 구멍 없음
- `SkinMaskTest` — 얼굴 피부만 고르고 눈·입·눈썹은 제외
- `PortraitPipelineTest` — 배경 아웃포커싱·피부 잡티·슬림이 함께 적용
- `StyleNetTest` — 캐리커처 모델 입출력 변환
- `OnDeviceEngineTest` · `MaskGeometryTest` · `ImageAndOcrUtilTest` · `ReleasesTest` — 기존 계산·유틸

## 알려진 한계

- 개발 환경에는 안드로이드 기기·에뮬레이터가 없어 **실기기 실행은 사용자가 확인**해야 합니다.
  모델 파일 자체는 호스트에서 `ai_edge_litert` 로 실제 추론까지 확인했습니다(AnimeGANv2 256×256 → 만화 결과,
  MI-GAN 512 마스크 채우기, LaMa 512 fp16 채우기).
- LaMa 는 103MB 모델이라 폰에서 첫 추론이 느립니다(수 초~수십 초). 그동안 화면에 진행 표시가 나옵니다.
- 인물 보정은 ML Kit 이 얼굴·포즈를 못 찾으면 그 단계만 건너뜁니다.
