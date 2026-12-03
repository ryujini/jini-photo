package com.ryujini.jiniphoto.retouch

/**
 * 사용자가 한 번에 고를 수 있는 스튜디오 프리셋.
 *
 * v1.1.5 에서 피부 수치를 다시 잡았습니다. (v1.1.4 는 [fineMix] 0.55~0.86 으로
 * 얼굴을 블러로 덮어 흐려졌습니다.) 이제 수치는 모두 **경계를 넘지 않는 선에서**
 * 얼룩·잡티만 정리하는 세기이고, 피부결은 100% 이상 그대로 살립니다.
 *
 *  - fineMix  : 잡티를 덜어내는 세기
 *  - broadMix : 색 얼룩·붉은기를 정리하는 세기
 *  - highFreqTextureGain : 모공·피부결 배율 (1.0 = 원본 그대로, 1.14 = 14% 더 쨍하게)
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
            broadBlurRadiusRatio = 0.055f,
            fineMix = 0.42f,
            broadMix = 0.32f,
            highFreqTextureGain = 1.05f,
            maskFeatherRatio = 0.015f,
            idPhoto = true,
            idPhotoAspect = IdPhotoSpec.ID_CARD.aspect,
            idPhotoHeadRatio = IdPhotoSpec.ID_CARD.headRatio,
            idPhotoTopMargin = IdPhotoSpec.ID_CARD.topMargin,
            idPhotoBackground = 0.88f
        )
    ),

    /** 스튜디오 화보: 표준. 잡티 62% · 색 얼룩 47% 정리, 피부결 110%. */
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
            broadBlurRadiusRatio = 0.070f,
            fineMix = 0.62f,
            broadMix = 0.47f,
            highFreqTextureGain = 1.10f,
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
            broadBlurRadiusRatio = 0.060f,
            fineMix = 0.50f,
            broadMix = 0.38f,
            highFreqTextureGain = 1.05f,
            maskFeatherRatio = 0.018f
        )
    ),

    /** 뷰티 셀카: V라인·광대를 또렷하게, 잡티는 강하게, 피부결은 더 쨍하게. */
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
            broadBlurRadiusRatio = 0.085f,
            fineMix = 0.78f,
            broadMix = 0.60f,
            highFreqTextureGain = 1.14f,
            maskFeatherRatio = 0.022f
        )
    ),

    /** 피부만 깔끔: 윤곽·몸매 워핑 0, 경계 보존 피부 정돈만. */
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
            broadBlurRadiusRatio = 0.070f,
            fineMix = 0.66f,
            broadMix = 0.50f,
            highFreqTextureGain = 1.08f,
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
