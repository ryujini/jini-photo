package com.ryujini.jiniphoto.retouch

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 2단 주파수 분리(`retouchSkinDualFreq`) 피부 보정.
 *
 * 피부 마스크 안쪽에서만
 *   1차(미세 블러)  : 작은 잡티·모공 구멍을 1차로 눅이고
 *   2차(광역 블러)  : 넓은 얼룩·붉은 기를 저주파로 정리하고
 *   고주파(피부결)  : 원본 - 광역블러 를 [RetouchSettings.highFreqTextureGain] 배로 되살립니다.
 *
 * 눈·입술·머리카락은 마스크가 0 이라 한 픽셀도 바뀌지 않습니다.
 */
object SkinRetouch {

    fun apply(
        pixels: IntArray,
        width: Int,
        height: Int,
        mask: FloatArray,
        settings: RetouchSettings
    ): IntArray {
        if (width <= 0 || height <= 0 || mask.size < width * height) return pixels.copyOf()
        val s = settings.sanitized()
        if (s.fineMix <= 0f && s.broadMix <= 0f && s.skinTone <= 0f) return pixels.copyOf()

        val shortSide = minOf(width, height)
        val fineRadius = max(1, (shortSide * s.fineBlurRadiusRatio).roundToInt())
        val broadRadius = max(fineRadius, (shortSide * s.broadBlurRadiusRatio).roundToInt())

        val fine = FastBlur.boxBlur(pixels, width, height, fineRadius)
        val broad = if (broadRadius == fineRadius) fine else FastBlur.boxBlur(pixels, width, height, broadRadius)

        val toneShift = s.skinTone * 255f * 0.25f
        val textureGain = s.highFreqTextureGain - 1f
        val out = IntArray(pixels.size)

        for (i in pixels.indices) {
            val weight = mask[i].coerceIn(0f, 1f)
            if (weight <= 0.002f) {
                out[i] = pixels[i]
                continue
            }
            val src = pixels[i]
            val finePx = fine[i]
            val broadPx = broad[i]

            val fineWeight = (s.fineMix * weight).coerceIn(0f, 1f)
            val broadWeight = (s.broadMix * weight).coerceIn(0f, 1f)

            val a = blend(src, finePx, broadPx, fineWeight, broadWeight, toneShift * weight, textureGain * weight)
            out[i] = a
        }
        return out
    }

    /**
     * 한 픽셀의 2단 주파수 합성. (순수 계산 · 단위 테스트 대상)
     *
     * 저주파 = 1차 블러와 2차 블러를 [broadWeight] 로 섞은 값
     * 결과   = 원본 → 저주파 로 [fineWeight] 만큼 → 고주파(원본-광역) 를 [textureGain] 만큼 되살림
     */
    fun blend(
        src: Int,
        finePx: Int,
        broadPx: Int,
        fineWeight: Float,
        broadWeight: Float,
        toneShift: Float,
        textureGain: Float
    ): Int {
        fun channel(shift: Int): Int {
            val original = (src shr shift) and 0xFF
            val fineChannel = (finePx shr shift) and 0xFF
            val broadChannel = (broadPx shr shift) and 0xFF
            val lowFreq = fineChannel + (broadChannel - fineChannel) * broadWeight
            var value = original + (lowFreq - original) * fineWeight
            // 고주파(모공·피부결)를 되살립니다.
            value += (original - broadChannel) * textureGain
            return value.roundToInt().coerceIn(0, 255)
        }
        val alpha = (src ushr 24) and 0xFF
        val r = (channel(16) + toneShift).roundToInt().coerceIn(0, 255)
        val g = (channel(8) + toneShift).roundToInt().coerceIn(0, 255)
        val b = (channel(0) + toneShift).roundToInt().coerceIn(0, 255)
        return (alpha shl 24) or (r shl 16) or (g shl 8) or b
    }
}
