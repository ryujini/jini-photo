package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.FaceDetectPlan
import com.ryujini.jiniphoto.retouch.FaceDevice
import com.ryujini.jiniphoto.retouch.Pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "가끔 같은 사진에서도 얼굴을 찾을 수 없다"를 막는 다단계 재시도 순서.
 * (MediaPipe 없이 순수 계산만 확인)
 */
class FaceDetectPlanTest {

    @Test
    fun `GPU 로 시작하면 CPU·낮은 신뢰도·축소본까지 차례로 시도한다`() {
        val steps = FaceDetectPlan.steps(FaceDevice.GPU, 0.75f)
        assertEquals(4, steps.size)
        assertEquals(FaceDevice.GPU to 0.75f, steps[0].device to steps[0].minConfidence)
        assertEquals(FaceDevice.CPU to 0.75f, steps[1].device to steps[1].minConfidence)
        assertEquals(FaceDevice.CPU to FaceDetectPlan.RETRY_CONFIDENCE, steps[2].device to steps[2].minConfidence)
        assertEquals(FaceDevice.CPU to FaceDetectPlan.RETRY_CONFIDENCE, steps[3].device to steps[3].minConfidence)
        assertEquals(FaceDetectPlan.RETRY_MAX_SIDE, steps[3].maxSide)
    }

    @Test
    fun `CPU 로 시작하면 GPU 단계를 넣지 않는다`() {
        val steps = FaceDetectPlan.steps(FaceDevice.CPU, 0.5f)
        assertEquals(3, steps.size)
        assertTrue(steps.none { it.device == FaceDevice.GPU })
        assertEquals(FaceDetectPlan.RETRY_MAX_SIDE, steps.last().maxSide)
    }

    @Test
    fun `축소본으로 성공했던 사진은 다음부터 축소본을 먼저 쓴다`() {
        val steps = FaceDetectPlan.steps(FaceDevice.CPU, 0.75f, preferredMaxSide = 640)
        assertEquals(640, steps.first().maxSide)
        assertEquals("같은 축소본 단계를 세 번 넣지 않습니다", 2, steps.count { it.maxSide == 640 })
        assertEquals(2, steps.size)
    }

    @Test
    fun `긴 변만 기준으로 줄인다`() {
        assertEquals(640 to 480, FaceDetectPlan.scaledSize(2048, 1536, 640))
        assertEquals(640 to 360, FaceDetectPlan.scaledSize(3840, 2160, 640))
        assertNull("이미 작으면 줄이지 않습니다", FaceDetectPlan.scaledSize(400, 300, 640))
        assertNull("크기가 0 이면 줄이지 않습니다", FaceDetectPlan.scaledSize(0, 0, 640))
    }

    @Test
    fun `축소본에서 찾은 얼굴도 원본 좌표로 옮긴다`() {
        val face = FaceDetectPlan.faceFromNormalized(
            listOf(Pt(0.25f, 0.5f), Pt(0.75f, 0.5f), Pt(0.5f, 0.8f)),
            2048,
            1536
        )
        assertEquals(512f, face.points[0].x, 0.01f)
        assertEquals(768f, face.points[0].y, 0.01f)
        assertEquals(1536f, face.points[1].x, 0.01f)
        assertEquals(1228.8f, face.points[2].y, 0.5f)
    }
}
