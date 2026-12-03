package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.PreviewGate
import com.ryujini.jiniphoto.retouch.PreviewTiming
import com.ryujini.jiniphoto.retouch.RetouchPreset
import com.ryujini.jiniphoto.retouch.RetouchSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 실시간 미리보기 요청 합치기 — 슬라이더를 빠르게 움직여도
 * 마지막 값 하나만 남고, 늦게 끝난 옛 결과는 화면에 올라가지 않습니다.
 */
class PreviewGateTest {

    private val base: RetouchSettings = RetouchPreset.STUDIO_PORTRAIT.settings
    private fun settings(jaw: Float) = base.copy(jawSlimStrength = jaw)

    @Test
    fun `요청이 여러 번 오면 마지막 값만 계산한다`() {
        val gate = PreviewGate()
        gate.offer(settings(0.01f), full = false)
        gate.offer(settings(0.02f), full = false)
        val last = gate.offer(settings(0.03f), full = false)

        assertTrue(gate.begin())
        val job = gate.take()
        assertEquals("가장 마지막 값", last.id, job?.id)
        assertEquals(0.03f, job!!.settings.jawSlimStrength, 0.0001f)
        assertNull("하나 꺼내면 더 없습니다", gate.take())
        assertFalse("이미 계산 중이면 새 일꾼을 띄우지 않습니다", gate.begin())
        gate.finish()
        assertTrue(gate.begin())
    }

    @Test
    fun `그 사이 값이 또 바뀌면 옛 결과는 버린다`() {
        val gate = PreviewGate()
        val old = gate.offer(settings(0.01f), full = false)
        val fresh = gate.offer(settings(0.05f), full = false)

        assertFalse("옛 계산 결과는 올리지 않습니다", gate.isCurrent(old))
        assertTrue(gate.isCurrent(fresh))
    }

    @Test
    fun `끄는 동안 미리보기 뒤에 고해상도 요청이 오면 고해상도로 바뀐다`() {
        val gate = PreviewGate()
        gate.offer(settings(0.02f), full = false)
        val full = gate.offer(settings(0.02f), full = true)
        assertTrue(gate.begin())
        val job = gate.take()
        assertTrue("마지막 요청은 고해상도", job?.full == true)
        assertEquals(full.id, job?.id)
        gate.finish()
        assertFalse("기다리는 값이 없으면 일꾼도 없습니다", gate.isWorking())
    }

    @Test
    fun `미리보기는 120~180ms 뒤에 시작하고 손을 떼면 곷 고해상도`() {
        assertTrue(
            "끄는 동안 끊기지 않을 만큼 짧고, 너무 자주 계산하지 않을 만큼 길어야 합니다",
            PreviewTiming.DEBOUNCE_MS in 120..180
        )
        assertTrue(
            "손을 뗀 것으로 보고 고해상도로 다시 그리는 시간",
            PreviewTiming.SETTLE_MS > PreviewTiming.DEBOUNCE_MS * 2
        )
    }
}
