package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.net.GeminiModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 모델 목록과 자동 재시도 판단. */
class GeminiModelsTest {

    @Test
    fun `선택한 모델이 먼저, 나머지는 뒤에 온다`() {
        val list = GeminiModels.candidates(GeminiModels.NANO_BANANA_LEGACY)
        assertEquals(GeminiModels.NANO_BANANA_LEGACY, list.first())
        assertEquals(3, list.size)
        assertEquals(list.size, list.distinct().size)
        assertTrue(list.contains(GeminiModels.NANO_BANANA_2_1))
    }

    @Test
    fun `선택이 비어 있으면 기본 모델부터`() {
        assertEquals(GeminiModels.NANO_BANANA_2_1, GeminiModels.candidates(null).first())
        assertEquals(GeminiModels.NANO_BANANA_2_1, GeminiModels.candidates("   ").first())
    }

    @Test
    fun `모델을 찾지 못한 404 는 다음 모델로 재시도`() {
        assertTrue(GeminiModels.shouldTryNextModel(404, "models/foo is not found"))
    }

    @Test
    fun `모델이 기능을 지원하지 않는다는 400 도 재시도`() {
        assertTrue(
            GeminiModels.shouldTryNextModel(
                400, "This model does not support image generation."
            )
        )
        assertTrue(
            GeminiModels.shouldTryNextModel(
                400, "Model gemini-x is not supported for generateContent"
            )
        )
    }

    @Test
    fun `키 오류·할당량·서버 오류는 모델을 바꿔도 소용없다`() {
        assertFalse(GeminiModels.shouldTryNextModel(401, "API key not valid"))
        assertFalse(GeminiModels.shouldTryNextModel(403, "permission denied"))
        assertFalse(GeminiModels.shouldTryNextModel(429, "quota exceeded"))
        assertFalse(GeminiModels.shouldTryNextModel(500, "internal error"))
        assertFalse(GeminiModels.shouldTryNextModel(503, "server busy"))
    }

    @Test
    fun `입력 이미지 문제 같은 400 은 재시도하지 않는다`() {
        assertFalse(
            GeminiModels.shouldTryNextModel(400, "Invalid image data: unsupported format")
        )
    }

    @Test
    fun `모델 이름에 사람이 읽을 수 있는 설명이 있다`() {
        val label = GeminiModels.labelOf(GeminiModels.NANO_BANANA_2_1)
        assertTrue(label.contains("Nano Banana"))
    }
}
