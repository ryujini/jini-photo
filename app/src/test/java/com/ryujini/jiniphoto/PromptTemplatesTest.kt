package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.ai.PromptTemplates
import org.junit.Assert.assertTrue
import org.junit.Test

/** 기능별 프롬프트가 의도한 지시를 담고 있는지. */
class PromptTemplatesTest {

    @Test
    fun `캐리커처는 특징을 과장하되 얼굴을 알아보게 한다`() {
        val prompt = PromptTemplates.caricature().lowercase()
        assertTrue(prompt.contains("caricature"))
        assertTrue(prompt.contains("recognizable"))
        assertTrue(prompt.contains("exaggerate"))
        assertTrue(prompt.contains("text"))
    }

    @Test
    fun `인물 보정은 피부결을 살린 자연스러운 리터칭을 요구한다`() {
        val prompt = PromptTemplates.portraitRetouch().lowercase()
        assertTrue(prompt.contains("skin texture"))
        assertTrue(prompt.contains("photorealistic"))
        assertTrue(prompt.contains("no plastic") || prompt.contains("no over-smoothed"))
        assertTrue(prompt.contains("identity"))
    }

    @Test
    fun `지우개는 마젠타 표시와 주변 채우기를 함께 지시한다`() {
        val prompt = PromptTemplates.objectRemoval(null).lowercase()
        assertTrue(prompt.contains("magenta"))
        assertTrue(prompt.contains("remove"))
        assertTrue(prompt.contains("background"))
        assertTrue(prompt.contains("do not leave any magenta"))
    }

    @Test
    fun `지우개 프롬프트에 선택 영역 비율이 들어간다`() {
        val box = PromptTemplates.NormRect(0.1f, 0.25f, 0.6f, 0.75f)
        val prompt = PromptTemplates.objectRemoval(box)
        assertTrue(prompt.contains("x 10~60%"))
        assertTrue(prompt.contains("y 25~75%"))
    }

    @Test
    fun `비율 계산은 0~1 밖의 값을 잘라 낸다`() {
        val box = PromptTemplates.NormRect(-0.5f, 0.2f, 1.5f, 1.2f)
        assertTrue(box.percentText().contains("x 0~100%"))
        assertTrue(box.percentText().contains("y 20~100%"))
    }

    @Test
    fun `마스크 사본 설명을 덧붙인다`() {
        assertTrue(PromptTemplates.maskHint().lowercase().contains("magenta"))
    }
}
