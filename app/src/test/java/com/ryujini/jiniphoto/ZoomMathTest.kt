package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.image.ZoomMath
import com.ryujini.jiniphoto.image.ZoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 사진 보기 화면의 확대·이동 계산.
 *
 * 확대해도 화면 좌표 ↔ 사진 좌표가 어긋나지 않는지(글자 추출 영역 지정의 기초)를 확인합니다.
 */
class ZoomMathTest {

    private val viewWidth = 280
    private val viewHeight = 154
    private val imageWidth = 400
    private val imageHeight = 300

    @Test
    fun `처음에는 사진이 화면 가운데에 꼭 맞는다`() {
        val state = ZoomMath.fit(viewWidth, viewHeight, imageWidth, imageHeight)
        assertEquals(1f, state.scale, 0.0001f)

        val base = ZoomMath.fitScale(viewWidth, viewHeight, imageWidth, imageHeight)
        assertEquals(154f / 300f, base, 0.0001f)
        assertEquals((viewWidth - imageWidth * base) / 2f, state.tx, 0.01f)
        assertEquals(0f, state.ty, 0.01f)
    }

    @Test
    fun `화면 가운데는 사진 가운데로 간다`() {
        val state = ZoomMath.fit(viewWidth, viewHeight, imageWidth, imageHeight)
        val point = ZoomMath.viewToImage(
            state, viewWidth, viewHeight, imageWidth, imageHeight,
            viewWidth / 2f, viewHeight / 2f
        )
        assertEquals(200f, point.x, 0.5f)
        assertEquals(150f, point.y, 0.5f)
    }

    @Test
    fun `확대해도 손가락 아래 점은 같은 사진 지점을 가리킨다`() {
        var state = ZoomMath.fit(viewWidth, viewHeight, imageWidth, imageHeight)
        val focusX = 180f
        val focusY = 60f
        val before = ZoomMath.viewToImage(
            state, viewWidth, viewHeight, imageWidth, imageHeight, focusX, focusY
        )
        state = ZoomMath.scaleAround(
            state, 2.4f, focusX, focusY, viewWidth, viewHeight, imageWidth, imageHeight
        )
        assertEquals(2.4f, state.scale, 0.0001f)
        val after = ZoomMath.viewToImage(
            state, viewWidth, viewHeight, imageWidth, imageHeight, focusX, focusY
        )
        assertEquals(before.x, after.x, 0.5f)
        assertEquals(before.y, after.y, 0.5f)
    }

    @Test
    fun `확대는 최대 배율을 넘지 않고 축소는 원래 크기까지`() {
        var state = ZoomMath.fit(viewWidth, viewHeight, imageWidth, imageHeight)
        repeat(12) {
            state = ZoomMath.scaleAround(
                state, 2f, 140f, 80f, viewWidth, viewHeight, imageWidth, imageHeight
            )
        }
        assertEquals(ZoomMath.MAX_SCALE, state.scale, 0.0001f)

        repeat(20) {
            state = ZoomMath.scaleAround(
                state, 0.5f, 140f, 80f, viewWidth, viewHeight, imageWidth, imageHeight
            )
        }
        assertEquals(ZoomMath.MIN_SCALE, state.scale, 0.0001f)
    }

    @Test
    fun `확대한 뒤에는 사진 밖으로 밀리지 않는다`() {
        var state = ZoomMath.scaleAround(
            ZoomMath.fit(viewWidth, viewHeight, imageWidth, imageHeight),
            3f, 140f, 77f, viewWidth, viewHeight, imageWidth, imageHeight
        )
        state = ZoomMath.pan(state, 5000f, 5000f, viewWidth, viewHeight, imageWidth, imageHeight)
        assertEquals("왼쪽 위 모서리가 화면 왼쪽 위보다 오른쪽에 있을 수 없습니다", 0f, state.tx, 0.01f)
        assertEquals(0f, state.ty, 0.01f)

        state = ZoomMath.pan(state, -9000f, -9000f, viewWidth, viewHeight, imageWidth, imageHeight)
        val base = ZoomMath.fitScale(viewWidth, viewHeight, imageWidth, imageHeight)
        assertEquals(viewWidth - imageWidth * base * 3f, state.tx, 0.5f)
        assertEquals(viewHeight - imageHeight * base * 3f, state.ty, 0.5f)
    }

    @Test
    fun `사진 밖 좌표는 가장자리로 붙는다`() {
        val state = ZoomState(1f, 0f, 0f)
        val point = ZoomMath.viewToImage(state, viewWidth, viewHeight, imageWidth, imageHeight, -50f, -50f)
        assertEquals(0f, point.x, 0.001f)
        assertEquals(0f, point.y, 0.001f)
    }

    @Test
    fun `화면 좌표와 사진 좌표는 서로 되돌아온다`() {
        val state = ZoomMath.scaleAround(
            ZoomMath.fit(viewWidth, viewHeight, imageWidth, imageHeight),
            1.8f, 90f, 40f, viewWidth, viewHeight, imageWidth, imageHeight
        )
        val view = ZoomMath.viewToImage(state, viewWidth, viewHeight, imageWidth, imageHeight, 130f, 70f)
        val back = ZoomMath.imageToView(state, viewWidth, viewHeight, imageWidth, imageHeight, view)
        assertEquals(130f, back.x, 0.3f)
        assertEquals(70f, back.y, 0.3f)
        assertTrue(state.scale > 1f)
    }
}
