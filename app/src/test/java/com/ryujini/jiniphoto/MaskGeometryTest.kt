package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.mask.MaskGeometry
import com.ryujini.jiniphoto.mask.MaskStroke
import com.ryujini.jiniphoto.mask.Vec2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 화면 좌표와 사진 좌표 사이의 변환, 브러시·영역 계산. */
class MaskGeometryTest {

    @Test
    fun `정사각형 사진이 넓은 화면 가운데 놓인다`() {
        val fit = MaskGeometry.fitCenter(1000, 500, 500, 500)

        assertEquals(1f, fit.scale, 0.001f)
        assertEquals(250f, fit.dx, 0.001f)
        assertEquals(0f, fit.dy, 0.001f)
    }

    @Test
    fun `화면 좌표를 사진 픽셀로 옮긴다`() {
        val fit = MaskGeometry.fitCenter(1000, 500, 500, 500)

        val topLeft = fit.viewToImage(Vec2(250f, 0f))
        assertEquals(0f, topLeft.x, 0.001f)
        assertEquals(0f, topLeft.y, 0.001f)

        val bottomRight = fit.viewToImage(Vec2(750f, 500f))
        assertEquals(500f, bottomRight.x, 0.001f)
        assertEquals(500f, bottomRight.y, 0.001f)
    }

    @Test
    fun `사진 바깥을 만지면 사진 안으로 잘라 준다`() {
        val fit = MaskGeometry.fitCenter(1000, 500, 500, 500)

        val outside = fit.viewToImage(Vec2(-100f, 900f))
        assertEquals(0f, outside.x, 0.001f)
        assertEquals(500f, outside.y, 0.001f)
        assertFalse(fit.containsViewPoint(Vec2(10f, 10f)))
        assertTrue(fit.containsViewPoint(Vec2(500f, 250f)))
    }

    @Test
    fun `브러시 굵기를 사진 픽셀 기준으로 바꾼다`() {
        // 사진이 화면에서 절반 크기로 보이면 화면 20px 브러시는 사진에서 40px
        val fit = MaskGeometry.fitCenter(400, 800, 800, 400)
        assertEquals(0.5f, fit.scale, 0.001f)
        assertEquals(40f, MaskGeometry.brushRadiusInImage(20f, fit), 0.001f)
    }

    @Test
    fun `칠한 자국의 경계를 0~1 비율로 계산한다`() {
        val fit = MaskGeometry.fitCenter(1000, 500, 500, 500)
        val stroke = MaskStroke(radius = 20f)
        stroke.add(Vec2(250f, 250f))

        val bounds = MaskGeometry.strokesBounds(listOf(stroke), fit)

        assertNotNull(bounds)
        assertEquals(0f, bounds!!.left, 0.01f)
        assertEquals(0.46f, bounds.top, 0.01f)
        assertEquals(0.04f, bounds.right, 0.01f)
        assertEquals(0.54f, bounds.bottom, 0.01f)
    }

    @Test
    fun `획이 없으면 경계도 없다`() {
        val fit = MaskGeometry.fitCenter(1000, 500, 500, 500)
        assertNull(MaskGeometry.strokesBounds(emptyList(), fit))
        assertNull(MaskGeometry.strokesBounds(listOf(MaskStroke(10f)), fit))
    }

    @Test
    fun `영역 선택이 너무 작으면 무시한다`() {
        assertFalse(MaskGeometry.isMeaningfulRegion(floatArrayOf(10f, 10f, 15f, 15f)))
        assertFalse(MaskGeometry.isMeaningfulRegion(null))
        assertTrue(MaskGeometry.isMeaningfulRegion(floatArrayOf(10f, 10f, 200f, 120f)))
    }

    @Test
    fun `선택한 영역을 사진 좌표 사각형으로 바꾼다`() {
        val fit = MaskGeometry.fitCenter(1000, 500, 500, 500)
        val rect = MaskGeometry.viewRectToImageRect(
            floatArrayOf(250f, 0f, 500f, 250f), fit, 500, 500
        )

        assertEquals(0, rect[0])
        assertEquals(0, rect[1])
        assertEquals(250, rect[2])
        assertEquals(250, rect[3])
    }

    @Test
    fun `세로로 긴 화면에서도 사진이 중앙에 놓인다`() {
        val fit = MaskGeometry.fitCenter(400, 800, 800, 400)
        assertEquals(0.5f, fit.scale, 0.001f)
        assertEquals(0f, fit.dx, 0.001f)
        assertEquals(300f, fit.dy, 0.001f)
    }
}
