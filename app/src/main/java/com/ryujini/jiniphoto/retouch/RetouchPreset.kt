package com.ryujini.jiniphoto.retouch

/**
 * 사용자가 한 번에 고를 수 있는 스튜디오 프리셋.
 *
 * 수치는 류지니가 정한 값 그대로입니다. (증명·여권 / 스튜디오 화보 / 전신 스냅은
 * 요구사항에 적힌 숫자를 그대로 쓰고, 뷰티 셀카·피부만 깔끔은 같은 규칙 안에서 정했습니다)
 */
enum class RetouchPreset(val title: String, val settings: RetouchSettings) {

    /**
     * 증명·여권: 얼굴 윤곽은 거의 그대로, 잡티만 살짝.
     * 규격 크롭(증명 3×4 · 여권 3.5×4.5), 얼굴 정렬, 배경 정리까지 함께 합니다.
     */
    ID_PHOTO(
        "증명·여권",
        RetouchSettings(
            meshGridSize = 128,
            jawSlimStrength = 0.016f,
            cheekSlimStrength = 0.012f,
            chinLengthOffset = -0.004f,
            warpRadiusRatio = 0.42f,
            bodySlimStrength = 0.012f,
            fineBlurRadiusRatio = 0.005f,
            broadBlurRadiusRatio = 0.018f,
            fineMix = 0.55f,
            broadMix = 0.45f,
            highFreqTextureGain = 1.08f,
            maskFeatherRatio = 0.015f,
            idPhoto = true,
            idPhotoAspect = IdPhotoSpec.ID_CARD.aspect,
            idPhotoHeadRatio = IdPhotoSpec.ID_CARD.headRatio,
            idPhotoTopMargin = IdPhotoSpec.ID_CARD.topMargin,
            idPhotoBackground = 0.88f
        )
    ),

    /** 스튜디오 화보: 표준. */
    STUDIO_PORTRAIT(
        "스튜디오 화보",
        RetouchSettings(
            meshGridSize = 160,
            jawSlimStrength = 0.028f,
            cheekSlimStrength = 0.022f,
            chinLengthOffset = -0.008f,
            warpRadiusRatio = 0.48f,
            bodySlimStrength = 0.024f,
            fineBlurRadiusRatio = 0.006f,
            broadBlurRadiusRatio = 0.024f,
            fineMix = 0.72f,
            broadMix = 0.65f,
            highFreqTextureGain = 1.14f,
            maskFeatherRatio = 0.020f
        )
    ),

    /** 전신 스냅: 몸매 위주, 얼굴은 약하게. */
    FULL_BODY(
        "전신 스냅",
        RetouchSettings(
            meshGridSize = 160,
            jawSlimStrength = 0.018f,
            cheekSlimStrength = 0.014f,
            chinLengthOffset = -0.003f,
            warpRadiusRatio = 0.36f,
            bodySlimStrength = 0.030f,
            fineBlurRadiusRatio = 0.005f,
            broadBlurRadiusRatio = 0.020f,
            fineMix = 0.60f,
            broadMix = 0.50f,
            highFreqTextureGain = 1.06f,
            maskFeatherRatio = 0.018f
        )
    ),

    /** 뷰티 셀카: V라인·광대를 또렷하게, 잡티는 강하게, 피부결은 살리기. */
    BEAUTY_SELFIE(
        "뷰티 셀카",
        RetouchSettings(
            meshGridSize = 160,
            jawSlimStrength = 0.036f,
            cheekSlimStrength = 0.030f,
            chinLengthOffset = -0.012f,
            warpRadiusRatio = 0.44f,
            bodySlimStrength = 0.014f,
            fineBlurRadiusRatio = 0.007f,
            broadBlurRadiusRatio = 0.028f,
            fineMix = 0.86f,
            broadMix = 0.78f,
            highFreqTextureGain = 1.22f,
            maskFeatherRatio = 0.022f
        )
    ),

    /** 피부만 깔끔: 윤곽·몸매 워핑 0, 2단 주파수 분리 피부 정돈만. */
    SKIN_ONLY(
        "피부만 깔끔",
        RetouchSettings(
            meshGridSize = 128,
            jawSlimStrength = 0f,
            cheekSlimStrength = 0f,
            chinLengthOffset = 0f,
            warpRadiusRatio = 0.44f,
            bodySlimStrength = 0f,
            fineBlurRadiusRatio = 0.006f,
            broadBlurRadiusRatio = 0.024f,
            fineMix = 0.70f,
            broadMix = 0.60f,
            highFreqTextureGain = 1.10f,
            maskFeatherRatio = 0.020f
        )
    );

    companion object {
        /** '상세 조절'을 처음 열었을 때의 시작값(스튜디오 화보). */
        val DETAIL_BASE: RetouchSettings = STUDIO_PORTRAIT.settings

        /** 화면 버튼 순서. */
        val ordered: List<RetouchPreset> = listOf(
            ID_PHOTO,
            STUDIO_PORTRAIT,
            FULL_BODY,
            BEAUTY_SELFIE,
            SKIN_ONLY
        )

        fun byTitle(title: String): RetouchPreset? = values().firstOrNull { it.title == title }
    }
}
