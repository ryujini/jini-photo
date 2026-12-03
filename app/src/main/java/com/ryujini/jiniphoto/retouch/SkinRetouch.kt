package com.ryujini.jiniphoto.retouch

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * **경계 보존** 2단 주파수 분리 피부 보정.
 *
 * v1.1.4 까지는 피부를 균일 박스 블러 쪽으로 최대 86% 밀어 버리고 고주파는 6~22%만
 * 되살려서, 프리셋을 고르면 얼굴 전체가 안개 낀 것처럼 뿌옇게 뭉개졌습니다.
 *
 * 그래서 다음과 같이 고쳤습니다. (사진 한 장에 두 번의 O(1) 박스 블러만 씁니다)
 *
 *   fine  = 1차(모공 크기) 블러 — 고주파를 *떼어내는* 기준
 *   broad = 2차(얼룩 크기) 블러 — 피부 색·붉은기를 정리하는 기준
 *
 *   1) 색 정리(저주파) : original → broad 쪽으로 [RetouchSettings.broadMix] 만큼만,
 *      **명암 차이가 큰 경계(수염·콧대·턱선·눈가)에서는 멈춥니다** ([edgeProtection]).
 *      → 얼룩·붉은기만 정리되고 윤곽은 남습니다.
 *   2) 잡티 정리(중간 주파수) : `fine - base` 를 [RetouchSettings.fineMix] 만큼 덜어냅니다.
 *      → 모공보다 큰 잡티만 지우고, 경계에서는 역시 멈춥니다.
 *   3) 피부결(고주파) : `original - fine` 을 [RetouchSettings.highFreqTextureGain] 배로
 *      **100% 이상 그대로 살립니다**(기본 1.05~1.14). 모공·피부결·수염 한 올이 흐려지지 않습니다.
 *
 * 세 단계가 모두 0/1.0 이면 원본과 한 픽셀도 다르지 않습니다. (단위 테스트로 확인)
 */
object SkinRetouch {

    /** 이 정도(0~255) 안쪽의 명암 차이는 '피부 얼룩'으로 보고 정리합니다. */
    const val EDGE_LOW = 12f

    /** 이만큼 넘는 명암 차이는 '경계'로 보고 한 픽셀도 흐리지 않습니다. */
    const val EDGE_HIGH = 40f

    fun apply(
        pixels: IntArray,
        width: Int,
        height: Int,
        mask: FloatArray,
        settings: RetouchSettings
    ): IntArray {
        if (width <= 0 || height <= 0 || mask.size < width * height) return pixels.copyOf()
        val s = settings.sanitized()
        val textureOff = abs(s.highFreqTextureGain - 1f) < 0.0005f
        if (s.fineMix <= 0f && s.broadMix <= 0f && s.skinTone <= 0f && textureOff) {
            return pixels.copyOf()
        }

        val shortSide = minOf(width, height)
        val fineRadius = max(1, (shortSide * s.fineBlurRadiusRatio).roundToInt())
        val broadRadius = max(fineRadius + 1, (shortSide * s.broadBlurRadiusRatio).roundToInt())

        val fine = FastBlur.boxBlur(pixels, width, height, fineRadius)
        val broad = FastBlur.boxBlur(pixels, width, height, broadRadius)

        val toneShift = s.skinTone * 255f * 0.25f
        val out = IntArray(pixels.size)

        for (i in pixels.indices) {
            val weight = mask[i].coerceIn(0f, 1f)
            if (weight <= 0.002f) {
                out[i] = pixels[i]
                continue
            }
            out[i] = blend(
                src = pixels[i],
                finePx = fine[i],
                broadPx = broad[i],
                colorMix = s.broadMix * weight,
                blemishMix = s.fineMix * weight,
                toneShift = toneShift * weight,
                textureGain = 1f + (s.highFreqTextureGain - 1f) * weight
            )
        }
        return out
    }

    /**
     * 한 픽셀의 경계 보존 3단 합성. (순수 계산 · 단위 테스트 대상)
     *
     * @param colorMix    색(저주파)을 broad 쪽으로 정리하는 세기 0~1
     * @param blemishMix  잡티(중간 주파수)를 덜어내는 세기 0~1
     * @param toneShift   피부 톤 보정(밝게, 0~255)
     * @param textureGain 고주파(모공·피부결) 배율. 1.0 = 원본 그대로
     */
    fun blend(
        src: Int,
        finePx: Int,
        broadPx: Int,
        colorMix: Float,
        blemishMix: Float,
        toneShift: Float,
        textureGain: Float
    ): Int {
        // 경계 판단은 세 채널 중 가장 큰 차이로 한 번만 — 채널마다 다르게 흐려 색이 틀어지지 않게 합니다.
        val contrast = maxOf(
            abs(((broadPx shr 16) and 0xFF) - ((src shr 16) and 0xFF)),
            abs(((broadPx shr 8) and 0xFF) - ((src shr 8) and 0xFF)),
            abs((broadPx and 0xFF) - (src and 0xFF))
        ).toFloat()
        val protect = edgeProtection(contrast)
        // colorMix = 얼마나 큰 얼룩까지 볼지(2차 블러 쪽으로), blemishMix = 그 얼룩을 얼마나 덜어낼지
        val scale = colorMix * protect
        val midKeep = 1f - blemishMix * protect

        fun channel(shift: Int): Int {
            val original = ((src shr shift) and 0xFF).toFloat()
            val fine = ((finePx shr shift) and 0xFF).toFloat()
            val broad = ((broadPx shr shift) and 0xFF).toFloat()
            // 1) 저주파(색·얼룩) 기준: 1차(모공)와 2차(얼룩) 블러 중 어디까지 볼지
            val low = fine + (broad - fine) * scale
            // 2) 고주파(모공·피부결)는 그대로 또는 더 쨍하게
            val high = (original - fine) * textureGain
            // 3) 중간 주파수(잡티)만 덜어 냅니다
            val mid = (fine - low) * midKeep
            return (low + high + mid).roundToInt().coerceIn(0, 255)
        }

        val alpha = (src ushr 24) and 0xFF
        val r = (channel(16) + toneShift).roundToInt().coerceIn(0, 255)
        val g = (channel(8) + toneShift).roundToInt().coerceIn(0, 255)
        val b = (channel(0) + toneShift).roundToInt().coerceIn(0, 255)
        return (alpha shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 경계 보호 계수. 1 = 피부(정리해도 됨), 0 = 경계(그대로 둠).
     *
     * 12 이하의 차이는 얼룩으로 보고 그대로 정리하고, 40 이상(수염·턱선·눈썹)은
     * 전혀 건드리지 않습니다. 그 사이는 스무스스텝으로 부드럽게 넘어갑니다.
     */
    fun edgeProtection(contrast: Float): Float {
        if (contrast <= EDGE_LOW) return 1f
        if (contrast >= EDGE_HIGH) return 0f
        val t = (contrast - EDGE_LOW) / (EDGE_HIGH - EDGE_LOW)
        return 1f - t * t * (3f - 2f * t)
    }
}
