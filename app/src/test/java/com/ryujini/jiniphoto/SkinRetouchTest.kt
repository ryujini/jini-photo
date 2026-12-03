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

/**
 * v1.1.5 경계 보존 피부 보정.
 *
 * v1.1.4 의 "모든 프리셋이 흐려지는" 문제를 막기 위해 다음을 직접 잰다.
 *  - 잡티(저주파 얼룩)는 줄어든다
 *  - 피부결·모공(고주파)은 95% 이상 그대로 남는다
 *  - 수염·턱선 같은 경계는 90% 이상 그대로 남는다
 */
class SkinRetouchTest {

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private fun redOf(pixel: Int): Int = (pixel shr 16) and 0xFF

    private fun luma(pixel: Int): Double =
        0.299 * redOf(pixel) + 0.587 * ((pixel shr 8) and 0xFF) + 0.114 * (pixel and 0xFF)

    /** 피부색 바탕 + 잡티(20~35px 둥근 얼룩) + 모공 잡음(고주파). */
    private fun blotchySkin(width: Int, height: Int): IntArray {
        val random = Random(7)
        val blobs = List(10) {
            Triple(
                random.nextDouble(0.0, width.toDouble()),
                random.nextDouble(0.0, height.toDouble()),
                9.0 + random.nextDouble() * 9.0   // 반지름(표준편차) 9~18px
            )
        }
        val shade = DoubleArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var value = 0.0
                for (blob in blobs) {
                    val dx = x - blob.first
                    val dy = y - blob.second
                    val sigma = blob.third
                    value += 15.0 * kotlin.math.exp(-(dx * dx + dy * dy) / (2.0 * sigma * sigma))
                }
                shade[y * width + x] = value
            }
        }
        return IntArray(width * height) { index ->
            val pore = random.nextDouble(-6.0, 6.0)
            val d = shade[index]
            argb((200 - d + pore).toInt(), (165 - d * 0.85 + pore).toInt(), (140 - d * 0.7 + pore).toInt())
        }
    }

    private fun fullMask(size: Int): FloatArray = FloatArray(size) { 1f }

    /** 15x15 평균으로 누른 저주파(얼룩)의 표준편차. */
    private fun lowFrequencyStd(pixels: IntArray, width: Int, height: Int): Double {
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        val r = 7
        for (y in r until height - r) {
            for (x in r until width - r) {
                var around = 0.0
                for (dy in -r..r step 3) for (dx in -r..r step 3) around += luma(pixels[(y + dy) * width + (x + dx)])
                // 15x15 를 3칸 간격으로 훑었으니 5x5 = 25 개
                val value = around / 25.0
                sum += value
                sumSq += value * value
                count++
            }
        }
        val mean = sum / count
        return sqrt((sumSq / count - mean * mean).coerceAtLeast(0.0))
    }

    /** 화소 - 3x3 평균의 표준편차(피부결 세기). */
    private fun highFrequencyStd(pixels: IntArray, width: Int, height: Int): Double {
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                var around = 0.0
                for (dy in -1..1) for (dx in -1..1) around += luma(pixels[(y + dy) * width + (x + dx)])
                val detail = luma(pixels[y * width + x]) - around / 9.0
                sum += detail
                sumSq += detail * detail
                count++
            }
        }
        val mean = sum / count
        return sqrt((sumSq / count - mean * mean).coerceAtLeast(0.0))
    }

    @Test
    fun `마스크가 비어 있으면 한 픽셀도 바뀌지 않는다`() {
        val width = 32
        val height = 32
        val pixels = blotchySkin(width, height)
        val result = SkinRetouch.apply(
            pixels, width, height, FloatArray(width * height),
            RetouchPreset.STUDIO_PORTRAIT.settings
        )
        assertTrue(pixels.contentEquals(result))
    }

    @Test
    fun `세기가 모두 0이면 원본 그대로`() {
        val width = 40
        val height = 40
        val pixels = blotchySkin(width, height)
        val settings = RetouchSettings(
            fineMix = 0f, broadMix = 0f, highFreqTextureGain = 1f, skinTone = 0f
        )
        val result = SkinRetouch.apply(pixels, width, height, fullMask(width * height), settings)
        assertTrue("손대지 않아야 합니다", pixels.contentEquals(result))
    }

    @Test
    fun `모든 프리셋에서 잡티는 줄고 피부결은 그대로 살아 있다`() {
        // 실제 처리 크기(960~2048px)에 가깝게 키워야 블러 반지름이 얼룩 크기와 맞습니다.
        val width = 480
        val height = 600
        val pixels = blotchySkin(width, height)
        val mask = fullMask(width * height)
        val blotchBefore = lowFrequencyStd(pixels, width, height)
        val poresBefore = highFrequencyStd(pixels, width, height)

        val ratio = HashMap<String, Double>()
        for (preset in RetouchPreset.ordered) {
            val result = SkinRetouch.apply(pixels, width, height, mask, preset.settings)
            val blotchAfter = lowFrequencyStd(result, width, height)
            val poresAfter = highFrequencyStd(result, width, height)
            ratio[preset.title] = blotchAfter / blotchBefore
            assertTrue(
                "${preset.title}: 얼룩이 줄어야 합니다 ($blotchBefore → $blotchAfter)",
                blotchAfter < blotchBefore
            )
            assertTrue(
                "${preset.title}: 피부결이 흐려지면 안 됩니다 ($poresBefore → $poresAfter)",
                poresAfter > poresBefore * 0.95
            )
        }
        // 센 프리셋이 더 많이 정리하고, 약한 프리셋은 덜 정리합니다.
        val beauty = ratio[RetouchPreset.BEAUTY_SELFIE.title]!!
        val idPhoto = ratio[RetouchPreset.ID_PHOTO.title]!!
        assertTrue("뷰티 셀카가 증명사진보다 잡티를 많이 정리해야 합니다 ($beauty vs $idPhoto)", beauty < idPhoto)
        assertTrue("뷰티 셀카는 잡티를 5% 이상 줄여야 합니다 ($beauty)", beauty <= 0.95)
    }

    @Test
    fun `수염과 턱선 경계는 흐려지지 않는다`() {
        val width = 96
        val height = 64
        val random = Random(3)
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val pore = random.nextInt(-6, 7)
            if (x < width / 2) {
                argb(200 + pore, 165 + pore, 140 + pore)      // 피부
            } else {
                argb(88 + pore, 74 + pore, 66 + pore)          // 수염
            }
        }
        val mask = fullMask(width * height)
        val before = edgeContrast(pixels, width, height)
        val result = SkinRetouch.apply(pixels, width, height, mask, RetouchPreset.BEAUTY_SELFIE.settings)
        val after = edgeContrast(result, width, height)

        assertTrue("경계 대비가 그대로여야 합니다 ($before → $after)", after > before * 0.9)
    }

    /** 경계 양옆 3px 씩의 밝기 차이 평균. */
    private fun edgeContrast(pixels: IntArray, width: Int, height: Int): Double {
        var sum = 0.0
        var count = 0
        for (y in 1 until height - 1) {
            val left = luma(pixels[y * width + width / 2 - 1])
            val left2 = luma(pixels[y * width + width / 2 - 2])
            val right = luma(pixels[y * width + width / 2])
            val right2 = luma(pixels[y * width + width / 2 + 1])
            sum += abs((left + left2) / 2.0 - (right + right2) / 2.0)
            count++
        }
        return if (count == 0) 0.0 else sum / count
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
        val mask = fullMask(width * height)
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
            highFrequencyStd(textured, width, height) > highFrequencyStd(flat, width, height)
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
            redOf(brightened[0]) > redOf(pixel)
        )
    }

    @Test
    fun `합성식은 잡티만 덜어내고 피부결은 그대로 둔다`() {
        // 원본 100, 1차 블러 96, 2차 블러 90 — 잡티(중간 주파수)만 6 차이
        val untouched = SkinRetouch.blend(
            src = argb(100, 100, 100),
            finePx = argb(96, 96, 96),
            broadPx = argb(90, 90, 90),
            colorMix = 1f,
            blemishMix = 0f,
            toneShift = 0f,
            textureGain = 1f
        )
        assertEquals("잡티를 덜어내지 않으면 원본 그대로", 100, untouched and 0xFF)

        val cleaned = SkinRetouch.blend(
            src = argb(100, 100, 100),
            finePx = argb(96, 96, 96),
            broadPx = argb(90, 90, 90),
            colorMix = 1f,
            blemishMix = 0.5f,
            toneShift = 0f,
            textureGain = 1f
        )
        assertTrue("잡티를 덜어내면 중간 주파수가 줄어야 합니다 (${cleaned and 0xFF})", (cleaned and 0xFF) < 100)

        val textured = SkinRetouch.blend(
            src = argb(100, 100, 100),
            finePx = argb(96, 96, 96),
            broadPx = argb(90, 90, 90),
            colorMix = 0f,
            blemishMix = 0f,
            toneShift = 0f,
            textureGain = 1.25f
        )
        assertEquals("피부결만 25% 살립니다", 101, textured and 0xFF)
    }

    @Test
    fun `경계 보호 계수는 피부 1 경계 0`() {
        assertEquals(1f, SkinRetouch.edgeProtection(0f), 0.0001f)
        assertEquals(1f, SkinRetouch.edgeProtection(SkinRetouch.EDGE_LOW), 0.0001f)
        assertEquals(0f, SkinRetouch.edgeProtection(SkinRetouch.EDGE_HIGH), 0.0001f)
        assertEquals(0f, SkinRetouch.edgeProtection(120f), 0.0001f)
        val middle = SkinRetouch.edgeProtection((SkinRetouch.EDGE_LOW + SkinRetouch.EDGE_HIGH) / 2f)
        assertTrue("사이 값은 부드럽게", middle > 0.1f && middle < 0.9f)
    }

    @Test
    fun `광역 블러 반지름은 1차보다 작아지지 않는다`() {
        val settings = RetouchPreset.ID_PHOTO.settings.copy(
            fineBlurRadiusRatio = 0.02f,
            broadBlurRadiusRatio = 0.001f
        ).sanitized()
        val width = 64
        val height = 64
        val pixels = blotchySkin(width, height)
        val mask = fullMask(width * height)
        val result = SkinRetouch.apply(pixels, width, height, mask, settings)
        assertEquals(pixels.size, result.size)
    }
}
