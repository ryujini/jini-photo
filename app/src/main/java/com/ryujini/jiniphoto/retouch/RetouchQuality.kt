package com.ryujini.jiniphoto.retouch

/**
 * 보정 품질 모드.
 *
 * - [FAST] '빠른 보정' : 사본을 작게(1280), 얼굴은 한 명만, 몸매 슬림은 건너뜁니다.
 * - [HQ]   '고퀄리티' : 사본 1600, 얼굴 최대 3명(minConfidence 0.75), 포즈 Heavy 모델로
 *           몸매 슬림 + 분할 마스크까지 씁니다.
 *
 * 모델 자체는 둘 다 폰에 들어 있어서, 인터넷 없이도 두 모드 모두 동작합니다.
 */
enum class RetouchQuality(
    val title: String,
    /** 처리용 사본의 긴 변 최대 길이. */
    val workMaxDim: Int,
    /** 한 사진에서 찾을 얼굴 수. */
    val numFaces: Int,
    /** FaceLandmarker / PoseLandmarker 신뢰도 문턱. */
    val minConfidence: Float,
    /** 포즈(몸매) 분석을 할지. */
    val usePose: Boolean,
    /** 포즈 분할 마스크를 받을지. */
    val poseSegmentation: Boolean,
    /** 메시 격자 상한(프리셋 값과 비교해 작은 쪽을 씁니다). */
    val meshGridCap: Int
) {
    FAST(
        title = "빠른 보정",
        workMaxDim = 1280,
        numFaces = 1,
        minConfidence = 0.50f,
        usePose = false,
        poseSegmentation = false,
        meshGridCap = 96
    ),
    HQ(
        title = "고퀄리티",
        workMaxDim = 1600,
        numFaces = 3,
        minConfidence = 0.75f,
        usePose = true,
        poseSegmentation = true,
        meshGridCap = 512
    );

    val isHighQuality: Boolean get() = this == HQ
}
