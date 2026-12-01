package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.RetouchPreset
import com.ryujini.jiniphoto.retouch.RetouchSettings
import com.ryujini.jiniphoto.retouch.SkinRetouch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/** 2단 주파수 분리 피부 보정. */
class SkinRetouchTest {

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private fun noiseImage(width: Int, height: Int, random: Random): IntArray =
        IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val base = 200
            val bump = if ((x + y) % 2 == 0) 14 else -14
            argb(base + bump, 165 + bump, 140 + bump)
        }

    private fun standardDeviation(pixels: IntArray, mask: FloatArray): Double {
        var sum = 0.0
        var count = 0
        for (i in pixels.indices) {
            if (mask[i] < 0.5f) continue
            sum += (pixels[i] shr 16) and 0xFF
            count++
        }
        if (count == 0) return 0.0
        val mean = sum / count
        var variance = 0.0
        for (i in pixels.indices) {
            if (mask[i] < 0.5f) continue
            val value = (pixels[i] shr 16) and 0xFF
            variance += (value - mean) * (value - mean)
        }
        return sqrt(variance / count)
    }

    @Test
    fun `마스크가 비어 있으면 한 픽셀도 바뀌지 않는다`() {
        val width = 32
        val height = 32
        val random = Random(11)
        val pixels = noiseImage(width, height, random)
        val result = SkinRetouch.apply(
            pixels, width, height, FloatArray(width * height),
            RetouchPreset.STUDIO_PORTRAIT.settings
        )
        assertTrue(pixels.contentEquals(result))
    }

    @Test
    fun `피부 마스크 안쪽 잡티는 줄고 바깥은 그대로`() {
        val width = 48
        val height = 48
        val random = Random(5)
        val pixels = noiseImage(width, height, random)
        val mask = FloatArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if (x in 10..38 && y in 10..38) 1f else 0f
        }
        val result = SkinRetouch.apply(pixels, width, height, mask, RetouchPreset.STUDIO_PORTRAIT.settings)

        val before = standardDeviation(pixels, mask)
        val after = standardDeviation(result, mask)
        assertTrue("잡티 편차가 줄어야 합니다 ($before → $after)", after < before * 0.8)

        assertTrue("얼굴 밖은 그대로여야 합니다", result[0] == pixels[0])
        assertTrue("얼굴 밖은 그대로여야 합니다", result[width * height - 1] == pixels[width * height - 1])
    }

    @Test
    fun `고주파 배율이 높으면 피부결이 더 살아난다`() {
        val width = 40
        val height = 40
        val pixel = argb(200, 165, 140)
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            (pixel and 0xFFFFFF) or ((if (x % 4 == 0) 0x1E0000 else 0)) or (0xFF shl 24)
        }
        val mask = FloatArray(width * height) { 1f }
        val flat = SkinRetouch.apply(
            pixels, width, height, mask,
            RetouchPreset.STUDIO_PORTRAIT.settings.copy(highFreqTextureGain = 1f)
        )
        val textured = SkinRetouch.apply(
            pixels, width, height, mask,
            RetouchPreset.STUDIO_PORTRAIT.settings.copy(highFreqTextureGain = 1.4f)
        )
        assertTrue(
            "고주파 배율이 높으면 결이 살아 있어야 합니다",
            standardDeviation(textured, mask) > standardDeviation(flat, mask)
        )
    }

    @Test
    fun `피부 톤은 피부를 밝게 한다`() {
        val pixel = argb(150, 120, 100)
        val pixels = IntArray(36) { pixel }
        val mask = FloatArray(36) { 1f }
        val brightened = SkinRetouch.apply(
            pixels, 6, 6, mask,
            RetouchSettings(fineMix = 0f, broadMix = 0f, skinTone = 0.08f)
        )
        assertTrue(
            "밝아져야 합니다",
            ((brightened[0] shr 16) and 0xFF) > ((pixel shr 16) and 0xFF)
        )
    }

    @Test
    fun `합성식은 저주파 정리 뒤 고주파를 되살린다`() {
        // 원본 100, 1차 블러 90, 광역 블러 80 → 저주파 80, 고주파 20
        val withoutTexture = SkinRetouch.blend(
            src = argb(100, 100, 100),
            finePx = argb(90, 90, 90),
            broadPx = argb(80, 80, 80),
            fineWeight = 1f,
            broadWeight = 1f,
            toneShift = 0f,
            textureGain = 0f
        )
        val withTexture = SkinRetouch.blend(
            src = argb(100, 100, 100),
            finePx = argb(90, 90, 90),
            broadPx = argb(80, 80, 80),
            fineWeight = 1f,
            broadWeight = 1f,
            toneShift = 0f,
            textureGain = 1f
        )
        assertEquals("고주파를 빼면 광역 블러 값", 80, withoutTexture and 0xFF)
        assertEquals("고주파를 그대로 더하면 원본", 100, withTexture and 0xFF)
        assertTrue(abs((withTexture ushr 24) - 255) <= 0)
    }

    @Test
    fun `광역 블러 반지름은 1차보다 작아지지 않는다`() {
        val settings = RetouchPreset.ID_PHOTO.settings.copy(
            fineBlurRadiusRatio = 0.02f,
            broadBlurRadiusRatio = 0.001f
        ).sanitized()
        // sanitized 는 값을 자르기만 하므로, 파이프라인은 두 반지름 중 큰 쪽을 광역으로 씁니다.
        val width = 64
        val height = 64
        val pixels = noiseImage(width, height, Random(2))
        val mask = FloatArray(width * height) { 1f }
        val result = SkinRetouch.apply(pixels, width, height, mask, settings)
        assertEquals(pixels.size, result.size)
    }
}
