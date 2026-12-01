package com.ryujini.jiniphoto.retouch

import com.ryujini.jiniphoto.engine.PixelOps
import com.ryujini.jiniphoto.engine.util.SoftMask
import kotlin.math.roundToInt

/**
 * 인물 보정 파이프라인 — 인물 분리 · 얼굴 피부 · 포즈 슬림.
 * ML Kit 결과를 받아 픽셀만 계산하는 부분이라 단위 테스트로 확인합니다.
 *
 * 1) 배경 아웃포커싱 : 인물 마스크 바깥만 흐리게 (인물은 그대로 선명)
 * 2) 얼굴 잡티 정리   : 얼굴 윤곽 안쪽 피부만 매끈하게, 눈·입·눈썹은 그대로
 * 3) 슬림 워핑        : 어깨·팔·골반·허벅지 관절로 5~8%만 좁히기
 */
class PortraitPipeline(
    private val bokehStrength: Float = 0.6f,
    private val skinStrength: Float = 0.6f,
    private val skinBrighten: Float = 0.05f,
    private val slimAmount: Float = 0.07f
) {

    data class Input(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        /** 255 = 인물, 0 = 배경 (ML Kit selfie segmentation). null 이면 배경 흐림을 건너뜁니다. */
        val personAlpha: ByteArray? = null,
        val faces: List<FaceShape> = emptyList(),
        val pose: List<Pt?> = emptyList()
    )

    fun run(input: Input): IntArray {
        val width = input.width
        val height = input.height
        if (width <= 0 || height <= 0) return input.pixels.copyOf()

        var pixels = input.pixels.copyOf()
        input.personAlpha?.let { alpha ->
            if (alpha.size >= width * height) {
                pixels = bokeh(pixels, width, height, alpha)
            }
        }
        if (input.faces.isNotEmpty()) {
            pixels = smoothSkin(pixels, width, height, input.faces)
        }
        val curves = SlimWarp.fromPose(width, height, input.pose, slimAmount)
        if (curves.isNotEmpty()) {
            pixels = SlimWarp.apply(pixels, width, height, curves)
        }
        return pixels
    }

    /** 인물은 선명하게, 배경만 흐리게. 경계는 부드럽게 섞습니다. */
    fun bokeh(pixels: IntArray, width: Int, height: Int, personAlpha: ByteArray): IntArray {
        val radius = (minOf(width, height) / 45).coerceIn(3, 24)
        val blurred = PixelOps.boxBlur(pixels, width, height, radius)
        val coverage = SoftMask.blur(
            FloatArray(width * height) { ((personAlpha[it].toInt() and 0xFF) / 255f) },
            width,
            height,
            2
        )
        val out = IntArray(pixels.size)
        for (i in pixels.indices) {
            // 인물(coverage 1)은 그대로, 배경(coverage 0)만 bokehStrength 만큼 흐리게.
            val blurAmount = (1f - coverage[i]).coerceIn(0f, 1f) * bokehStrength
            out[i] = if (blurAmount <= 0.004f) pixels[i] else mix(pixels[i], blurred[i], blurAmount)
        }
        return out
    }

    /**
     * 얼굴 피부만 부드럽게. 눈·입·눈썹(마스크 0)은 건드리지 않습니다.
     * 피부 쪽은 아주 조금 밝고 화사하게(hi-key) 만듭니다.
     */
    fun smoothSkin(pixels: IntArray, width: Int, height: Int, faces: List<FaceShape>): IntArray {
        val mask = SkinMask.build(width, height, faces)
        if (mask.none { it > 0.01f }) return pixels.copyOf()
        val softened = PixelOps.boxBlur(pixels, width, height, 2)
        val out = IntArray(pixels.size)
        for (i in pixels.indices) {
            val strength = mask[i] * skinStrength
            if (strength <= 0.004f) {
                out[i] = pixels[i]
                continue
            }
            val smoothed = mix(pixels[i], softened[i], strength)
            out[i] = brighten(smoothed, skinBrighten * mask[i])
        }
        return out
    }

    private fun brighten(pixel: Int, amount: Float): Int {
        if (amount <= 0f) return pixel
        val r = (((pixel shr 16) and 0xFF) + 255f * amount * 0.25f).roundToInt().coerceIn(0, 255)
        val g = (((pixel shr 8) and 0xFF) + 255f * amount * 0.25f).roundToInt().coerceIn(0, 255)
        val b = ((pixel and 0xFF) + 255f * amount * 0.25f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun mix(base: Int, over: Int, amount: Float): Int {
        val r = ((base shr 16) and 0xFF) + (((over shr 16) and 0xFF) - ((base shr 16) and 0xFF)) * amount
        val g = ((base shr 8) and 0xFF) + (((over shr 8) and 0xFF) - ((base shr 8) and 0xFF)) * amount
        val b = (base and 0xFF) + ((over and 0xFF) - (base and 0xFF)) * amount
        return (0xFF shl 24) or
            (r.roundToInt().coerceIn(0, 255) shl 16) or
            (g.roundToInt().coerceIn(0, 255) shl 8) or
            b.roundToInt().coerceIn(0, 255)
    }
}
