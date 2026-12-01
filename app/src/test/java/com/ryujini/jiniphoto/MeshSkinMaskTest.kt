package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.MeshSkinMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 468점 메시로 만든 피부 마스크 — 눈·입술은 빠지고 테두리는 부드러워야 합니다. */
class MeshSkinMaskTest {

    private fun mask(width: Int = 120, height: Int = 160, feather: Float = 0.001f): FloatArray {
        val face = TestFaceMesh.face(centerX = 60f, centerY = 70f, width = 80f, height = 100f)
        return MeshSkinMask.build(width, height, listOf(face), feather)
    }

    private fun FloatArray.at(width: Int, x: Int, y: Int): Float = this[y * width + x]

    @Test
    fun `얼굴 안쪽은 피부로 채워진다`() {
        val values = mask()
        assertEquals(1f, values.at(120, 60, 45), 0.02f)
    }

    @Test
    fun `눈과 입술은 보정에서 빠진다`() {
        val values = mask()
        assertTrue("왼쪽 눈", values.at(120, 54, 70) < 0.5f)
        assertTrue("오른쪽 눈", values.at(120, 66, 70) < 0.5f)
        assertTrue("입술", values.at(120, 60, 91) < 0.5f)
    }

    @Test
    fun `얼굴 밖은 0`() {
        val values = mask()
        assertEquals(0f, values.at(120, 60, 5), 0.001f)
        assertEquals(0f, values.at(120, 5, 70), 0.001f)
        assertEquals(0f, values.at(120, 115, 70), 0.001f)
    }

    @Test
    fun `테두리는 흐려져 보정 경계가 보이지 않는다`() {
        val values = mask(feather = 0.02f)
        // 얼굴 위쪽 경계(y=20) 바로 안쪽은 0 과 1 사이 값이어야 합니다.
        val edge = values.at(120, 60, 21)
        assertTrue("경계값 $edge", edge > 0.02f && edge < 0.98f)
    }

    @Test
    fun `얼굴이 없으면 빈 마스크`() {
        val values = MeshSkinMask.build(40, 40, emptyList(), 0.02f)
        assertTrue(values.all { it == 0f })
    }

    @Test
    fun `작은 얼굴도 마스크가 만들어진다`() {
        val face = TestFaceMesh.face(centerX = 30f, centerY = 30f, width = 24f, height = 30f)
        val values = MeshSkinMask.build(60, 60, listOf(face), 0.01f)
        assertTrue(values.any { it > 0.5f })
    }
}
