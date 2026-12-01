package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.QuinticFalloff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 5차 스무스스텝 곡선의 성질 — 경계에서 값과 기울기가 모두 0 이어야 합니다. */
class QuinticFalloffTest {

    @Test
    fun `양 끝 값과 가운데 값`() {
        assertEquals(0f, QuinticFalloff.smoothStep(0f), 1e-6f)
        assertEquals(1f, QuinticFalloff.smoothStep(1f), 1e-6f)
        assertEquals(0.5f, QuinticFalloff.smoothStep(0.5f), 1e-6f)
        assertEquals(1f, QuinticFalloff.falloff(0f), 1e-6f)
        assertEquals(0f, QuinticFalloff.falloff(1f), 1e-6f)
        assertEquals(0.5f, QuinticFalloff.falloff(0.5f), 1e-6f)
    }

    @Test
    fun `범위를 벗어난 값은 잘라 쓴다`() {
        assertEquals(0f, QuinticFalloff.smoothStep(-3f), 1e-6f)
        assertEquals(1f, QuinticFalloff.smoothStep(7f), 1e-6f)
        assertEquals(1f, QuinticFalloff.falloff(-1f), 1e-6f)
        assertEquals(0f, QuinticFalloff.falloff(2f), 1e-6f)
    }

    @Test
    fun `단조 증가하고 대칭이다`() {
        var previous = -1f
        for (i in 0..100) {
            val t = i / 100f
            val value = QuinticFalloff.smoothStep(t)
            assertTrue("t=$t 에서 줄어들면 안 됩니다", value >= previous - 1e-6f)
            previous = value
            assertEquals(
                "가운데 대칭이어야 합니다 (t=$t)",
                1f,
                value + QuinticFalloff.smoothStep(1f - t),
                1e-5f
            )
        }
    }

    @Test
    fun `경계에서 기울기가 0 이라 계단이 생기지 않는다`() {
        val epsilon = 1e-3f
        val atStart = (QuinticFalloff.smoothStep(epsilon) - QuinticFalloff.smoothStep(0f)) / epsilon
        val atEnd = (QuinticFalloff.smoothStep(1f) - QuinticFalloff.smoothStep(1f - epsilon)) / epsilon
        val atMiddle = (QuinticFalloff.smoothStep(0.5f + epsilon) - QuinticFalloff.smoothStep(0.5f)) / epsilon
        assertTrue("시작 기울기 $atStart", abs(atStart) < 0.01f)
        assertTrue("끝 기울기 $atEnd", abs(atEnd) < 0.01f)
        assertTrue("가운데 기울기 $atMiddle", atMiddle > 1f)
    }

    @Test
    fun `falloff 는 smoothStep 의 여집합`() {
        for (i in 0..20) {
            val t = i / 20f
            assertEquals(1f, QuinticFalloff.smoothStep(t) + QuinticFalloff.falloff(t), 1e-6f)
        }
    }
}
