package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.engine.Engine
import com.ryujini.jiniphoto.engine.PixelOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 폰 안에서 도는 처리 알고리즘 검증. */
class OnDeviceEngineTest {

    private fun fill(width: Int, height: Int, color: Int): IntArray = IntArray(width * height) { color }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `처리 방식 기본값은 온디바이스이고 알 수 없는 값도 온디바이스로 돌아온다`() {
        assertEquals(Engine.ON_DEVICE, Engine.fromId(null))
        assertEquals(Engine.ON_DEVICE, Engine.fromId(""))
        assertEquals(Engine.ON_DEVICE, Engine.fromId("gemini-2"))
        assertEquals(Engine.GEMINI, Engine.fromId("gemini"))
        assertEquals(Engine.ON_DEVICE, Engine.fromId(" ON_DEVICE "))
    }

    @Test
    fun `피부색 판정 - 피부는 잡고 회색과 파랑은 거른다`() {
        assertTrue(PixelOps.isSkin(224, 172, 140))
        assertTrue(PixelOps.isSkin(200, 150, 120))
        assertFalse(PixelOps.isSkin(128, 128, 128))
        assertFalse(PixelOps.isSkin(0, 0, 255))
        assertFalse(PixelOps.isSkin(20, 120, 30))
    }

    @Test
    fun `박스 흐림은 한 가지 색 사진을 그대로 둔다`() {
        val color = argb(51, 102, 204)
        val blurred = PixelOps.boxBlur(fill(9, 7, color), 9, 7, 3)
        assertEquals(63, blurred.size)
        assertTrue(blurred.all { it == color })
    }

    @Test
    fun `인물 보정은 피부의 잔주름을 부드럽게 하고 사진 크기를 유지한다`() {
        val width = 32
        val height = 32
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val bump = if ((x + y) % 2 == 0) 12 else -12
            argb(200 + bump, 150 + bump, 120 + bump)
        }
        val result = PixelOps.retouch(pixels, width, height, 0.85f)
        assertEquals(pixels.size, result.size)

        fun spread(values: IntArray): Int {
            val reds = values.map { PixelOps.red(it) }
            return reds.max() - reds.min()
        }

        assertTrue(
            "피부 요철이 줄어야 합니다 (before=${spread(pixels)}, after=${spread(result)})",
            spread(result) < spread(pixels) * 0.7
        )
        assertEquals(PixelOps.alpha(pixels[100]), PixelOps.alpha(result[100]))
    }

    @Test
    fun `지우개는 마스크 안쪽을 주변 색으로 메우고 바깥은 건드리지 않는다`() {
        val width = 10
        val height = 10
        val background = argb(51, 102, 204)
        val objectColor = argb(240, 30, 30)
        val pixels = fill(width, height, background)
        val mask = BooleanArray(width * height)
        for (y in 4..5) {
            for (x in 4..5) {
                pixels[y * width + x] = objectColor
                mask[y * width + x] = true
            }
        }

        val result = PixelOps.inpaint(pixels, width, height, mask)
        for (y in 4..5) {
            for (x in 4..5) {
                val px = result[y * width + x]
                assertEquals("메운 픽셀 빨강", PixelOps.red(background), PixelOps.red(px))
                assertEquals("메운 픽셀 파랑", PixelOps.blue(background), PixelOps.blue(px))
            }
        }
        assertEquals(background, result[0])
        assertEquals(background, result[width * height - 1])
    }

    @Test
    fun `마스크 크기 바꾸기 - 같은 크기는 그대로 복사한다`() {
        val mask = booleanArrayOf(true, false, false, true)
        val same = PixelOps.resampleMask(mask, 2, 2, 2, 2)
        assertTrue(mask.contentEquals(same))
        assertNotSame(mask, same)
    }

    @Test
    fun `마스크 크기 바꾸기 - 줄여도 칠한 획이 사라지지 않는다`() {
        // 4x4 에서 한 점(3,1)만 칠했고, 절반(2x2)으로 줄입니다.
        val mask = BooleanArray(16)
        mask[1 * 4 + 3] = true
        val small = PixelOps.resampleMask(mask, 4, 4, 2, 2)
        assertEquals(4, small.size)
        assertTrue("점이 있던 칸은 남아야 합니다", small[0 * 2 + 1])
        assertEquals(1, small.count { it })
    }

    @Test
    fun `마스크 크기 바꾸기 - 늘리면 칠한 칸이 넓어진다`() {
        val mask = booleanArrayOf(false, true, false, false)
        val grown = PixelOps.resampleMask(mask, 2, 2, 4, 4)
        assertEquals(16, grown.size)
        for (y in 0..1) {
            for (x in 2..3) {
                assertTrue("늘린 칸(${x},${y})", grown[y * 4 + x])
            }
        }
        assertFalse(grown[0])
    }

    @Test
    fun `마스크 크기 바꾸기 - 크기가 맞지 않으면 거절한다`() {
        try {
            PixelOps.resampleMask(BooleanArray(3), 4, 4, 2, 2)
            throw AssertionError("예외가 나야 합니다")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test
    fun `지우개는 마스크가 비어 있으면 원본을 그대로 돌려준다`() {
        val pixels = fill(4, 4, argb(10, 20, 30))
        val result = PixelOps.inpaint(pixels, 4, 4, BooleanArray(16))
        assertTrue(pixels.contentEquals(result))
    }

    @Test
    fun `캐리커처는 색을 단순화하고 윤곽선을 남긴다`() {
        val width = 48
        val height = 12
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val v = (x * 5).coerceAtMost(255)
            argb(v, v, v)
        }
        val distinctBefore = pixels.toSet().size

        val result = PixelOps.cartoonize(pixels, width, height, levels = 6, edgeThreshold = 60)
        assertEquals(pixels.size, result.size)
        val distinctAfter = result.toSet().size
        assertTrue("색이 단순해져야 합니다 ($distinctBefore -> $distinctAfter)", distinctAfter < distinctBefore)
        assertTrue("단계 수보다 많지 않아야 합니다", distinctAfter <= 8)
    }

    @Test
    fun `캐리커처는 뚜렷한 경계를 어두운 선으로 표시한다`() {
        val width = 16
        val height = 6
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            if (x < 8) argb(230, 230, 230) else argb(20, 20, 20)
        }
        val result = PixelOps.cartoonize(pixels, width, height, levels = 6, edgeThreshold = 26)
        val edgePixel = result[2 * width + 7]
        assertTrue("경계가 어두워야 합니다", PixelOps.luminance(
            PixelOps.red(edgePixel), PixelOps.green(edgePixel), PixelOps.blue(edgePixel)
        ) < 60)
    }
}
