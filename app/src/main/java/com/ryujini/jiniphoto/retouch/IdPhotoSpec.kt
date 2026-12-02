package com.ryujini.jiniphoto.retouch

import kotlin.math.abs

/**
 * 증명·여권 사진 규격.
 *
 * - 증명사진 : 3×4 cm (가로/세로 = 0.75), 머리(정수리~턱)가 사진 높이의 약 60~65%
 * - 여권사진 : 3.5×4.5 cm (가로/세로 = 0.778), 머리 길이 3.2~3.6cm → 높이의 약 71~80%
 *
 * 수치는 '비율'만 씁니다. 실제 인화 크기(mm)는 안내용이고, 폰에서는 사진 픽셀 비율로
 * 자르기 때문에 해상도와 상관없이 같은 구도가 나옵니다.
 */
data class IdPhotoSpec(
    val title: String,
    val widthMm: Float,
    val heightMm: Float,
    /** 사진 높이에서 정수리~턱이 차지해야 하는 비율. */
    val headRatio: Float,
    /** 사진 위쪽에서 정수리까지의 여백 비율. */
    val topMargin: Float
) {
    val aspect: Float get() = widthMm / heightMm

    companion object {
        val ID_CARD = IdPhotoSpec(
            title = "증명 3×4",
            widthMm = 30f,
            heightMm = 40f,
            headRatio = 0.64f,
            topMargin = 0.11f
        )

        val PASSPORT = IdPhotoSpec(
            title = "여권 3.5×4.5",
            widthMm = 35f,
            heightMm = 45f,
            headRatio = 0.74f,
            topMargin = 0.09f
        )

        val all: List<IdPhotoSpec> = listOf(ID_CARD, PASSPORT)

        fun byTitle(title: String?): IdPhotoSpec? = all.firstOrNull { it.title == title }

        /** 비율이 가장 가까운 규격. (상세 조절에서 비율만 바뀌어도 규격을 찾습니다) */
        fun nearest(aspect: Float): IdPhotoSpec =
            all.minByOrNull { abs(it.aspect - aspect) } ?: ID_CARD
    }
}

/** 이 규격의 비율·머리 위치·여백을 보정 수치에 담습니다. */
fun RetouchSettings.withSpec(spec: IdPhotoSpec): RetouchSettings = copy(
    idPhoto = true,
    idPhotoAspect = spec.aspect,
    idPhotoHeadRatio = spec.headRatio,
    idPhotoTopMargin = spec.topMargin
)
