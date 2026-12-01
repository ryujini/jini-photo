package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.FaceShape
import com.ryujini.jiniphoto.retouch.Pt
import com.ryujini.jiniphoto.retouch.SkinMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 얼굴 피부 마스크 — 눈·입·눈썹은 남기고 피부만 고릅니다. */
class SkinMaskTest {

    private fun rect(left: Float, top: Float, right: Float, bottom: Float) = listOf(
        Pt(left, top), Pt(right, top), Pt(right, bottom), Pt(left, bottom)
    )

    private fun faceAt(width: Int, height: Int): FaceShape {
        // 얼굴 전체를 덮는 큰 타원(사각형)과 그 안의 눈·입.
        val oval = rect(width * 0.2f, height * 0.2f, width * 0.8f, height * 0.8f)
        val leftEye = rect(width * 0.30f, height * 0.40f, width * 0.42f, height * 0.46f)
        val rightEye = rect(width * 0.58f, height * 0.40f, width * 0.70f, height * 0.46f)
        val lips = rect(width * 0.42f, height * 0.62f, width * 0.58f, height * 0.68f)
        return FaceShape(oval = oval, eyes = listOf(leftEye, rightEye), lips = listOf(lips))
    }

    @Test
    fun `얼굴 가운데 피부는 보정 대상이다`() {
        val width = 100
        val height = 100
        val mask = SkinMask.build(width, height, listOf(faceAt(width, height)))
        val cheek = mask[50 * width + 30]
        assertTrue("볼은 피부로 잡혀야 합니다: $cheek", cheek > 0.5f)
    }

    @Test
    fun `눈과 입은 보정하지 않는다`() {
        val width = 100
        val height = 100
        val mask = SkinMask.build(width, height, listOf(faceAt(width, height)))
        val leftEye = mask[43 * width + 36]
        val rightEye = mask[43 * width + 64]
        val lips = mask[65 * width + 50]
        assertEquals("왼눈은 그대로", 0f, leftEye, 0.02f)
        assertEquals("오른눈은 그대로", 0f, rightEye, 0.02f)
        assertEquals("입술은 그대로", 0f, lips, 0.02f)
    }

    @Test
    fun `얼굴이 없으면 아무 곳도 보정하지 않는다`() {
        val width = 40
        val height = 40
        val mask = SkinMask.build(width, height, emptyList())
        assertTrue(mask.all { it == 0f })
    }

    @Test
    fun `얼굴 바깥 배경은 보정하지 않는다`() {
        val width = 120
        val height = 120
        val mask = SkinMask.build(width, height, listOf(faceAt(width, height)))
        assertEquals("모서리는 배경", 0f, mask[2 * width + 2], 0.02f)
    }

    @Test
    fun `여러 얼굴을 모두 잡는다`() {
        val width = 200
        val height = 120
        val left = FaceShape(oval = rect(20f, 30f, 80f, 90f))
        val right = FaceShape(oval = rect(120f, 30f, 180f, 90f))
        val mask = SkinMask.build(width, height, listOf(left, right))
        assertTrue("왼쪽 얼굴", mask[60 * width + 50] > 0.5f)
        assertTrue("오른쪽 얼굴", mask[60 * width + 150] > 0.5f)
        assertEquals("가운데 빈 곳", 0f, mask[60 * width + 100], 0.02f)
    }

    @Test
    fun `다각형 안팎 판정`() {
        val square = rect(10f, 10f, 20f, 20f)
        assertTrue(SkinMask.contains(square, 15f, 15f))
        assertTrue(!SkinMask.contains(square, 9f, 15f))
        assertTrue(!SkinMask.contains(square, 25f, 15f))
    }
}
