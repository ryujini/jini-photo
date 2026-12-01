package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.engine.inpaint.CropBox
import com.ryujini.jiniphoto.engine.inpaint.InpaintBlend
import com.ryujini.jiniphoto.engine.inpaint.InpaintCrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 지우개가 모델에 넣을 창을 잡는 규칙과, 채운 그림을 원본에 붙이는 규칙. */
class InpaintCropTest {

    private fun maskOf(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int): BooleanArray {
        val mask = BooleanArray(width * height)
        for (y in top..bottom) for (x in left..right) mask[y * width + x] = true
        return mask
    }

    @Test
    fun `칠한 곳이 없으면 창을 잡지 않는다`() {
        assertNull(InpaintCrop.plan(100, 100, BooleanArray(100 * 100)))
    }

    @Test
    fun `창은 정사각형이고 사진 안에 들어온다`() {
        val width = 400
        val height = 300
        val box = InpaintCrop.plan(width, height, maskOf(width, height, 180, 120, 220, 160))
        assertNotNull(box)
        box!!
        assertTrue("왼쪽", box.left >= 0)
        assertTrue("위", box.top >= 0)
        assertTrue("오른쪽", box.right <= width)
        assertTrue("아래", box.bottom <= height)
        assertEquals("정사각형", box.size, box.right - box.left)
        assertEquals(box.size, box.bottom - box.top)
    }

    @Test
    fun `창은 칠한 곳을 모두 담고 둘레를 넉넉히 더 본다`() {
        val width = 800
        val height = 800
        val box = InpaintCrop.plan(width, height, maskOf(width, height, 350, 350, 420, 420))!!
        assertTrue(box.left <= 350)
        assertTrue(box.top <= 350)
        assertTrue(box.right >= 421)
        assertTrue(box.bottom >= 421)
        // 문맥을 85%씩 보므로 지름(71)보다 훨씬 큰 창이어야 합니다.
        assertTrue("창이 너무 작습니다: ${box.size}", box.size >= 71 * 2)
    }

    @Test
    fun `창은 사진보다 커지지 않는다`() {
        val width = 120
        val height = 60
        val box = InpaintCrop.plan(width, height, maskOf(width, height, 0, 0, 119, 59))!!
        assertEquals(60, box.size)
        assertEquals(0, box.top)
    }

    @Test
    fun `창 안쪽 마스크로 옮겨도 칠한 자리가 유지된다`() {
        val width = 200
        val height = 200
        val mask = maskOf(width, height, 80, 90, 100, 110)
        val box = InpaintCrop.plan(width, height, mask)!!
        val inside = InpaintCrop.resample(mask, width, height, box)
        var count = 0
        for (y in 0 until box.size) {
            for (x in 0 until box.size) {
                if (inside[y * box.size + x]) {
                    count++
                    val imageX = box.left + x
                    val imageY = box.top + y
                    assertTrue("창 밖의 픽셀을 칠한 것으로 보면 안 됩니다", mask[imageY * width + imageX])
                }
            }
        }
        assertTrue("옮긴 마스크가 비면 안 됩니다", count > 0)
    }

    @Test
    fun `채운 그림은 지운 자리에만 붙고 바깥은 그대로 둔다`() {
        val width = 40
        val height = 40
        val background = 0xFF203040.toInt()
        val filledColor = 0xFFAABBCC.toInt()
        val source = IntArray(width * height) { background }
        val mask = maskOf(width, height, 18, 18, 21, 21)
        val box = InpaintCrop.plan(width, height, mask)!!
        val filled = IntArray(box.size * box.size) { filledColor }

        val result = InpaintBlend.compose(source, width, height, mask, box, filled, feather = 1)

        assertEquals("지운 자리는 새로 채운 색", filledColor, result[20 * width + 20])
        assertEquals("사진 모서리는 그대로", background, result[0])
        assertEquals("창 밖은 손대지 않음", background, result[0 * width + box.right])
    }

    @Test
    fun `페더링 때문에 지운 자리 둘레에서는 원본이 조금 섞인다`() {
        val width = 60
        val height = 60
        val source = IntArray(width * height) { 0xFF000000.toInt() }
        val mask = maskOf(width, height, 20, 20, 39, 39)
        val box = CropBox(0, 0, 60)
        val filled = IntArray(60 * 60) { 0xFFFFFFFF.toInt() }

        val result = InpaintBlend.compose(source, width, height, mask, box, filled, feather = 4)

        assertEquals("가운데는 완전히 새 그림", 0xFFFFFFFF.toInt(), result[30 * 60 + 30])
        val edge = result[30 * 60 + 41]
        val edgeRed = (edge shr 16) and 0xFF
        assertTrue("지운 자리 바로 밖은 부드럽게 섞여야 합니다: $edgeRed", edgeRed in 1..254)
        assertEquals("멀리 떨어진 곳은 원본 그대로", 0xFF000000.toInt(), result[30 * 60 + 55])
    }
}
