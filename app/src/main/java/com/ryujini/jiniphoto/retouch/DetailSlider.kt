package com.ryujini.jiniphoto.retouch

import kotlin.math.roundToInt

/**
 * '상세 조절' 슬라이더(0~1000)와 실제 보정 수치 사이의 변환.
 *
 * 화면 코드와 계산 코드가 따로 놀지 않도록 한곳에 모아 두고, 단위 테스트로 확인합니다.
 *
 * 슬라이더 값과 프리셋 수치가 서로 되돌아오도록([blemish]·[fineMix]·[broadMix]) 비율을
 * 맞춰 두었습니다. (프리셋은 `broadMix ≈ fineMix * 0.765` 규칙을 지킵니다)
 */
object DetailSlider {

    const val MAX = 1000

    /** V라인(턱선) — 0 ~ 6% */
    fun jaw(progress: Int): Float = progress.coerceIn(0, MAX) / MAX.toFloat() * 0.06f

    fun jawProgress(strength: Float): Int = ((strength / 0.06f) * MAX).roundToInt().coerceIn(0, MAX)

    /** 광대 — 0 ~ 5% */
    fun cheek(progress: Int): Float = progress.coerceIn(0, MAX) / MAX.toFloat() * 0.05f

    fun cheekProgress(strength: Float): Int = ((strength / 0.05f) * MAX).roundToInt().coerceIn(0, MAX)

    /** 턱 길이 — -2% ~ +2% (가운데가 0) */
    fun chin(progress: Int): Float = (progress.coerceIn(0, MAX) / MAX.toFloat() - 0.5f) * 0.04f

    fun chinProgress(offset: Float): Int = ((offset / 0.04f + 0.5f) * MAX).roundToInt().coerceIn(0, MAX)

    /** 몸매 슬림 — 0 ~ 5% */
    fun body(progress: Int): Float = progress.coerceIn(0, MAX) / MAX.toFloat() * 0.05f

    fun bodyProgress(strength: Float): Int = ((strength / 0.05f) * MAX).roundToInt().coerceIn(0, MAX)

    /** 미세 잡티 정리 — 0~1 을 잡티·색 얼룩 세기로 나눠 씁니다. */
    fun fineMix(blemish: Float): Float = (0.85f * blemish).coerceIn(0f, 1f)

    fun broadMix(blemish: Float): Float = (0.65f * blemish).coerceIn(0f, 1f)

    fun blemish(fineMix: Float, broadMix: Float): Float {
        // 슬라이더는 하나뿐이라, 1차(미세) 블러를 기준으로 되돌립니다.
        return if (fineMix > 0f) {
            (fineMix / 0.85f).coerceIn(0f, 1f)
        } else {
            (broadMix / 0.75f).coerceIn(0f, 1f)
        }
    }

    fun blemishProgress(blemish: Float): Int = (blemish.coerceIn(0f, 1f) * MAX).roundToInt()

    /** 피부 톤 — 0 ~ 8% */
    fun tone(progress: Int): Float = progress.coerceIn(0, MAX) / MAX.toFloat() * 0.08f

    fun toneProgress(tone: Float): Int = ((tone / 0.08f) * MAX).roundToInt().coerceIn(0, MAX)

    /** 피부결 선명도 — 100% ~ 135% */
    fun texture(progress: Int): Float = 1f + progress.coerceIn(0, MAX) / MAX.toFloat() * 0.35f

    fun textureProgress(gain: Float): Int = (((gain - 1f) / 0.35f) * MAX).roundToInt().coerceIn(0, MAX)

    /** 슬라이더 값들을 [RetouchSettings] 에 반영합니다. (윤곽·피부 수치는 그대로) */
    fun apply(
        base: RetouchSettings,
        jawProgress: Int,
        cheekProgress: Int,
        chinProgress: Int,
        bodyProgress: Int,
        blemishProgress: Int,
        toneProgress: Int,
        textureProgress: Int
    ): RetouchSettings {
        val blemish = blemishProgress.coerceIn(0, MAX) / MAX.toFloat()
        return base.copy(
            jawSlimStrength = jaw(jawProgress),
            cheekSlimStrength = cheek(cheekProgress),
            chinLengthOffset = chin(chinProgress),
            bodySlimStrength = body(bodyProgress),
            fineMix = fineMix(blemish),
            broadMix = broadMix(blemish),
            skinTone = tone(toneProgress),
            highFreqTextureGain = texture(textureProgress)
        ).sanitized()
    }
}
