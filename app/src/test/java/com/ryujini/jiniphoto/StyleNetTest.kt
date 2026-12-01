package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.engine.caricature.StyleNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 캐리커처 모델의 입력/출력 변환 — 모델이 기대하는 −1~1 범위와 픽셀 값 사이를 오갑니다. */
class StyleNetTest {

    private fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `사진 픽셀을 모델 입력 범위로 옮긴다`() {
        val pixels = intArrayOf(argb(255, 0, 128), argb(0, 255, 64), argb(0, 0, 0), argb(255, 255, 255))
        val values = StyleNet.toModelInput(pixels, size = 2)
        // 픽셀 1: 255 → 1.0, 0 → −1.0, 128 → 약 0.004
        assertEquals(1f, values[0], 0.01f)
        assertEquals(-1f, values[1], 0.01f)
        assertTrue(abs(values[2]) < 0.02f)
        // 픽셀 2: 0 → −1, 255 → 1, 64 → 약 −0.498
        assertEquals(-1f, values[3], 0.01f)
        assertEquals(1f, values[4], 0.01f)
        assertEquals(-0.498f, values[5], 0.01f)
    }

    @Test
    fun `모델 출력 tanh 범위를 다시 픽셀로 옮긴다`() {
        val values = FloatArray(3 * 3 * 3) { 0f }
        values[0] = 1f; values[1] = 1f; values[2] = 1f
        values[3] = -1f; values[4] = -1f; values[5] = -1f
        values[6] = 5f; values[7] = -5f; values[8] = 0f
        val pixels = StyleNet.fromModelOutput(values, size = 3)
        assertEquals(0xFFFFFFFF.toInt(), pixels[0])
        assertEquals(0xFF000000.toInt(), pixels[1])
        assertEquals("범위를 벗어난 값은 잘라 냅니다", 255, (pixels[2] shr 16) and 0xFF)
        assertEquals(0, (pixels[2] shr 8) and 0xFF)
    }

    @Test
    fun `원본 결을 0으로 두면 만화 그림 그대로다`() {
        val style = intArrayOf(argb(10, 20, 30), argb(200, 100, 50))
        val source = intArrayOf(argb(240, 240, 240), argb(0, 0, 0))
        val result = StyleNet.blend(style, source, detail = 0f)
        assertTrue(style.contentEquals(result))
    }

    @Test
    fun `원본 결을 조금 섞으면 만화 색에서 살짝만 움직인다`() {
        val style = intArrayOf(argb(100, 100, 100))
        val source = intArrayOf(argb(200, 200, 200))
        val result = StyleNet.blend(style, source, detail = 0.15f)
        val red = (result[0] shr 16) and 0xFF
        assertTrue("만화 색보다는 밝고 원본보다는 어두워야 합니다: $red", red in 101..135)
    }

    @Test
    fun `결 섞기는 0_5 를 넘지 않는다`() {
        val style = intArrayOf(argb(0, 0, 0))
        val source = intArrayOf(argb(255, 255, 255))
        val result = StyleNet.blend(style, source, detail = 1f)
        val red = (result[0] shr 16) and 0xFF
        assertEquals("최대 절반까지만 섞습니다", 128.0, red.toDouble(), 2.0)
    }
}
