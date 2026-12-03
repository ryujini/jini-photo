package com.ryujini.jiniphoto.retouch

/**
 * 스튜디오 인물 보정 한 벌의 수치.
 *
 * 모든 값은 사진 크기에 대한 **비율**이라, 작은 썸네일이든 1600px 사본이든
 * 같은 느낌으로 보정됩니다. (픽셀 단위가 아니라서 기기·해상도에 흔들리지 않습니다)
 *
 *  - [jawSlimStrength]      : 턱선을 얼굴 폭의 몇 %만큼 안으로 당길지
 *  - [cheekSlimStrength]    : 광대/볼을 얼굴 폭의 몇 %만큼 안으로 당길지
 *  - [chinLengthOffset]     : 턱 길이 보정(음수 = 짧게). 얼굴 높이에 대한 비율
 *  - [warpRadiusRatio]      : 워핑이 영향을 주는 반경(얼굴 폭에 대한 비율)
 *  - [bodySlimStrength]     : 몸매 실루엣을 몸 반폭의 몇 %만큼 안으로 당길지
 *  - [fineBlurRadiusRatio]  : 1차 미세 블러 반지름(사진 짧은 변에 대한 비율)
 *  - [broadBlurRadiusRatio] : 2차 광역 블러 반지름(사진 짧은 변에 대한 비율) — '피부 색'의 기준
 *  - [fineMix]              : 잡티(중간 주파수)를 덜어내는 세기 0~1
 *  - [broadMix]             : 피부 색 얼룩·붉은기를 정리하는 세기 0~1
 *  - [highFreqTextureGain]  : 보존할 고주파(모공·피부결) 배율. 1.0 = 원본 그대로
 *
 * v1.1.5 부터는 두 블러 모두 **경계(수염·턱선·눈가)를 넘지 않는 선에서만** 섞습니다.
 * 그래서 [fineMix]·[broadMix] 는 '흐림'이 아니라 '얼룩만 정리하는 세기'입니다.
 *  - [maskFeatherRatio]     : 피부 마스크 테두리를 흐리는 폭(짧은 변 대비)
 *  - [skinTone]             : 피부 톤을 밝게 하는 정도(0~)
 *  - [idPhoto]              : 증명·여권 규격 크롭(정렬·배경 정리 포함)을 할지
 *  - [idPhotoAspect]        : 규격 비율(가로/세로). 증명 0.75, 여권 0.778
 *  - [idPhotoHeadRatio]     : 사진 높이에서 정수리~턱이 차지할 비율
 *  - [idPhotoTopMargin]     : 사진 위쪽에서 정수리까지의 여백 비율
 *  - [idPhotoBackground]    : 배경을 밝은 단색으로 정리하는 세기(0~1)
 */
data class RetouchSettings(
    val meshGridSize: Int = 160,
    val jawSlimStrength: Float = 0.028f,
    val cheekSlimStrength: Float = 0.022f,
    val chinLengthOffset: Float = -0.008f,
    val warpRadiusRatio: Float = 0.48f,
    val bodySlimStrength: Float = 0.024f,
    val fineBlurRadiusRatio: Float = 0.006f,
    val broadBlurRadiusRatio: Float = 0.024f,
    val fineMix: Float = 0.72f,
    val broadMix: Float = 0.65f,
    val highFreqTextureGain: Float = 1.14f,
    val maskFeatherRatio: Float = 0.020f,
    val skinTone: Float = 0f,
    val idPhoto: Boolean = false,
    val idPhotoAspect: Float = 0.75f,
    val idPhotoHeadRatio: Float = 0.64f,
    val idPhotoTopMargin: Float = 0.11f,
    val idPhotoBackground: Float = 0f
) {

    /** 손가락 슬라이더·프리셋에서 온 값이 범위를 벗어나도 사진을 망치지 않게 다듬습니다. */
    fun sanitized(): RetouchSettings = copy(
        meshGridSize = meshGridSize.coerceIn(16, 320),
        jawSlimStrength = jawSlimStrength.coerceIn(0f, MAX_SLIM),
        cheekSlimStrength = cheekSlimStrength.coerceIn(0f, MAX_SLIM),
        chinLengthOffset = chinLengthOffset.coerceIn(-MAX_CHIN, MAX_CHIN),
        warpRadiusRatio = warpRadiusRatio.coerceIn(0.15f, 0.9f),
        bodySlimStrength = bodySlimStrength.coerceIn(0f, MAX_SLIM),
        fineBlurRadiusRatio = fineBlurRadiusRatio.coerceIn(0f, 0.05f),
        broadBlurRadiusRatio = broadBlurRadiusRatio.coerceIn(0f, 0.10f),
        fineMix = fineMix.coerceIn(0f, 1f),
        broadMix = broadMix.coerceIn(0f, 1f),
        highFreqTextureGain = highFreqTextureGain.coerceIn(0.5f, 2f),
        maskFeatherRatio = maskFeatherRatio.coerceIn(0f, 0.08f),
        skinTone = skinTone.coerceIn(0f, 0.2f),
        idPhotoAspect = idPhotoAspect.coerceIn(0.5f, 1.1f),
        idPhotoHeadRatio = idPhotoHeadRatio.coerceIn(0.45f, 0.9f),
        idPhotoTopMargin = idPhotoTopMargin.coerceIn(0f, 0.3f),
        idPhotoBackground = idPhotoBackground.coerceIn(0f, 1f)
    )

    /** 윤곽을 전혀 건드리지 않는지(피부만 깔끔 모드). */
    val warpsNothing: Boolean
        get() = jawSlimStrength <= 0f && cheekSlimStrength <= 0f &&
            chinLengthOffset == 0f && bodySlimStrength <= 0f

    /**
     * 백그라운드 서비스(다른 화면·잠금 상태에서 처리)로 수치를 넘길 때 쓰는 한 줄 배열.
     * 화면과 서비스가 따로 놀지 않도록 이 한 곳에서만 변환합니다.
     */
    fun toFloatArray(): FloatArray = floatArrayOf(
        meshGridSize.toFloat(),
        jawSlimStrength,
        cheekSlimStrength,
        chinLengthOffset,
        warpRadiusRatio,
        bodySlimStrength,
        fineBlurRadiusRatio,
        broadBlurRadiusRatio,
        fineMix,
        broadMix,
        highFreqTextureGain,
        maskFeatherRatio,
        skinTone,
        if (idPhoto) 1f else 0f,
        idPhotoAspect,
        idPhotoHeadRatio,
        idPhotoTopMargin,
        idPhotoBackground
    )

    companion object {
        const val MAX_SLIM = 0.08f
        const val MAX_CHIN = 0.04f

        /** [toFloatArray] 로 넘어온 수치를 되살립니다. 형식이 다르면 null. */
        fun fromFloatArray(values: FloatArray?): RetouchSettings? {
            if (values == null || values.size < 18) return null
            return RetouchSettings(
                meshGridSize = values[0].toInt(),
                jawSlimStrength = values[1],
                cheekSlimStrength = values[2],
                chinLengthOffset = values[3],
                warpRadiusRatio = values[4],
                bodySlimStrength = values[5],
                fineBlurRadiusRatio = values[6],
                broadBlurRadiusRatio = values[7],
                fineMix = values[8],
                broadMix = values[9],
                highFreqTextureGain = values[10],
                maskFeatherRatio = values[11],
                skinTone = values[12],
                idPhoto = values[13] >= 0.5f,
                idPhotoAspect = values[14],
                idPhotoHeadRatio = values[15],
                idPhotoTopMargin = values[16],
                idPhotoBackground = values[17]
            ).sanitized()
        }
    }
}
