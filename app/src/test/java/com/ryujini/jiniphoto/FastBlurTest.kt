package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.FastBlur
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** 빠른 박스 흐림이 느린(정석) 박스 흐림과 같은 결과를 내는지. */
class FastBlurTest {

    private fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    /** 픽셀마다 창을 다시 더하는 느린 구현(가장자리는 안쪽 픽셀 반복). */
    private fun naiveBlur(pixels: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val window = radius * 2 + 1
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                for (dy in -radius..radius) {
                    val sy = (y + dy).coerceIn(0, height - 1)
                    for (dx in -radius..radius) {
                        val sx = (x + dx).coerceIn(0, width - 1)
                        val px = pixels[sy * width + sx]
                        a += (px ushr 24) and 0xFF
                        r += (px shr 16) and 0xFF
                        g += (px shr 8) and 0xFF
                        b += px and 0xFF
                    }
                }
                out[y * width + x] = argb(r / (window * window), g / (window * window), b / (window * window), a / (window * window))
            }
        }
        return out
    }

    @Test
    fun `한 색 사진은 흐려도 그대로`() {
        val color = argb(51, 102, 204)
        val pixels = IntArray(9 * 7) { color }
        val blurred = FastBlur.boxBlur(pixels, 9, 7, 2)
        assertTrue(blurred.all { it == color })
    }

    @Test
    fun `임의의 사진에서 느린 구현과 같은 값`() {
        val width = 13
        val height = 11
        val random = Random(7)
        val pixels = IntArray(width * height) {
            argb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
        }
        for (radius in listOf(1, 2, 3)) {
            val fast = FastBlur.boxBlur(pixels, width, height, radius)
            val slow = naiveBlur(pixels, width, height, radius)
            for (i in pixels.indices) {
                // 두 번(가로·세로) 나눠 평균 내므로 정수 반올림에서 채널당 1까지 차이가 납니다.
                for (shift in intArrayOf(0, 8, 16, 24)) {
                    val expected = (slow[i] shr shift) and 0xFF
                    val actual = (fast[i] shr shift) and 0xFF
                    assertTrue(
                        "radius=$radius index=$i shift=$shift ($expected vs $actual)",
                        kotlin.math.abs(expected - actual) <= 1
                    )
                }
            }
        }
    }

    @Test
    fun `반지름 0 이면 그대로 돌려준다`() {
        val pixels = IntArray(16) { argb(it, it, it) }
        assertTrue(pixels.contentEquals(FastBlur.boxBlur(pixels, 4, 4, 0)))
    }

    @Test
    fun `잡음이 섞인 사진은 흐리면 값 폭이 줄어든다`() {
        val width = 40
        val height = 40
        val random = Random(3)
        val pixels = IntArray(width * height) {
            val value = 120 + random.nextInt(-30, 31)
            argb(value, value, value)
        }
        val blurred = FastBlur.boxBlur(pixels, width, height, 4)
        fun spread(values: IntArray): Int {
            var low = 255
            var high = 0
            val from = 8 * width + 8
            for (i in from..(from + 20)) {
                val v = values[i] and 0xFF
                low = min(low, v)
                high = max(high, v)
            }
            return high - low
        }
        assertTrue("흐리면 폭이 줄어야 합니다", spread(blurred) < spread(pixels))
    }
}
