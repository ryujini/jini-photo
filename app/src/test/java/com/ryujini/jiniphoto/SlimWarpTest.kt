package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.Pt
import com.ryujini.jiniphoto.retouch.SlimWarp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 포즈 기반 슬림 워핑.
 *
 * 몸이 하얗고 배경이 검은 합성 사진으로, 허리 폭이 5~8% 줄고 머리·발은 그대로인지 확인합니다.
 */
class SlimWarpTest {

    private val width = 200
    private val height = 400

    private fun argb(v: Int): Int = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    /** 세로로 선 몸통: x 80~120 사이가 흰색. */
    private fun bodyPixels(): IntArray {
        val pixels = IntArray(width * height) { argb(0) }
        for (y in 0 until height) {
            for (x in 80 until 120) pixels[y * width + x] = argb(255)
        }
        return pixels
    }

    private fun pose(): List<Pt?> {
        val pose = ArrayList<Pt?>(33)
        for (i in 0 until 33) pose.add(null)
        pose[SlimWarp.LEFT_SHOULDER] = Pt(85f, 100f)
        pose[SlimWarp.RIGHT_SHOULDER] = Pt(115f, 100f)
        pose[SlimWarp.LEFT_HIP] = Pt(88f, 230f)
        pose[SlimWarp.RIGHT_HIP] = Pt(112f, 230f)
        pose[SlimWarp.LEFT_KNEE] = Pt(90f, 340f)
        pose[SlimWarp.RIGHT_KNEE] = Pt(110f, 340f)
        return pose
    }

    /** 한 줄에서 '몸이 차지하는 넓이'를 0~1 사이 값의 합으로 잽니다(반 픽셀 이동도 보입니다). */
    private fun bodyMass(pixels: IntArray, y: Int): Double {
        var sum = 0.0
        for (x in 0 until width) sum += (pixels[y * width + x] and 0xFF) / 255.0
        return sum
    }

    @Test
    fun `어깨와 골반이 없으면 보정하지 않는다`() {
        val curves = SlimWarp.fromPose(width, height, emptyList())
        assertTrue("포즈를 못 찾으면 그대로 둡니다", curves.isEmpty())

        val pixels = bodyPixels()
        val result = SlimWarp.apply(pixels, width, height, curves)
        assertTrue("결과가 원본과 같아야 합니다", pixels.contentEquals(result))
    }

    @Test
    fun `관절에서 팔 허리 허벅지 곡선을 만든다`() {
        val pose = ArrayList<Pt?>(33)
        for (i in 0 until 33) pose.add(null)
        pose[SlimWarp.LEFT_SHOULDER] = Pt(85f, 100f)
        pose[SlimWarp.RIGHT_SHOULDER] = Pt(115f, 100f)
        pose[SlimWarp.LEFT_ELBOW] = Pt(70f, 170f)
        pose[SlimWarp.LEFT_WRIST] = Pt(60f, 230f)
        pose[SlimWarp.LEFT_HIP] = Pt(88f, 230f)
        pose[SlimWarp.RIGHT_HIP] = Pt(112f, 230f)
        pose[SlimWarp.LEFT_KNEE] = Pt(90f, 340f)

        val curves = SlimWarp.fromPose(width, height, pose)
        assertTrue("허리 곡선은 반드시 있어야 합니다", curves.size >= 4)
        assertTrue(curves.all { it.amount in SlimWarp.MIN_AMOUNT..SlimWarp.MAX_AMOUNT })
    }

    @Test
    fun `보정 폭은 5에서 8퍼센트로 제한된다`() {
        assertEquals(SlimWarp.MIN_AMOUNT, SlimWarp.clampAmount(0.01f), 0.0001f)
        assertEquals(SlimWarp.MAX_AMOUNT, SlimWarp.clampAmount(0.5f), 0.0001f)
        assertEquals(0.07f, SlimWarp.clampAmount(0.07f), 0.0001f)
    }

    @Test
    fun `허리 폭이 조금 줄고 발끝은 그대로다`() {
        val pixels = bodyPixels()
        val curves = SlimWarp.fromPose(width, height, pose())
        assertTrue(curves.isNotEmpty())

        val result = SlimWarp.apply(pixels, width, height, curves)

        // 허리 곡선(골반 230 ~ 어깨 100)의 가운데에서 가장 많이 줄어듭니다.
        val before = bodyMass(pixels, 160)
        val after = bodyMass(result, 160)
        val shrink = (before - after) / before
        assertTrue("허리가 좁아져야 합니다 ($before -> $after)", after < before)
        assertTrue("너무 많이 줄이면 안 됩니다 ($shrink)", shrink <= 0.10)
        assertTrue("조금은 줄어야 합니다 ($shrink)", shrink >= 0.02)

        assertEquals("맨 위(머리)는 그대로", bodyMass(pixels, 5), bodyMass(result, 5), 0.0001)
        assertEquals("맨 아래(발)는 그대로", bodyMass(pixels, 395), bodyMass(result, 395), 0.0001)
    }

    @Test
    fun `보정한 사진에 구멍이나 검은 줄이 생기지 않는다`() {
        val pixels = bodyPixels()
        val curves = SlimWarp.fromPose(width, height, pose())
        val result = SlimWarp.apply(pixels, width, height, curves)

        // 몸 안쪽(y=160)은 여전히 밝은 픽셀이어야 합니다(구멍이 생기면 검게 됩니다).
        var dark = 0
        for (x in 92 until 108) {
            if ((result[160 * width + x] and 0xFF) < 200) dark++
        }
        assertEquals("몸 안쪽에 검은 구멍이 없어야 합니다", 0, dark)
    }
}
