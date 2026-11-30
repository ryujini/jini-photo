package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.net.GeminiErrors
import org.junit.Assert.assertEquals
import org.junit.Test

/** HTTP 오류를 사용자 안내 종류로 나누기. */
class GeminiErrorsTest {

    @Test
    fun `401 과 403 은 키 문제`() {
        assertEquals(GeminiErrors.Kind.INVALID_KEY, GeminiErrors.classify(401, null))
        assertEquals(GeminiErrors.Kind.INVALID_KEY, GeminiErrors.classify(403, "forbidden"))
        assertEquals(
            GeminiErrors.Kind.INVALID_KEY,
            GeminiErrors.classify(400, "API key not valid. Please pass a valid API key.")
        )
    }

    @Test
    fun `429 는 할당량 초과`() {
        assertEquals(GeminiErrors.Kind.QUOTA, GeminiErrors.classify(429, "RESOURCE_EXHAUSTED"))
        assertEquals(GeminiErrors.Kind.QUOTA, GeminiErrors.classify(400, "Quota exceeded"))
    }

    @Test
    fun `404 는 모델 없음`() {
        assertEquals(GeminiErrors.Kind.MODEL_UNAVAILABLE, GeminiErrors.classify(404, "not found"))
    }

    @Test
    fun `안전 정책 메시지는 차단으로 분류한다`() {
        assertEquals(
            GeminiErrors.Kind.BLOCKED,
            GeminiErrors.classify(400, "blocked by safety filter")
        )
    }

    @Test
    fun `연결 실패는 네트워크 오류`() {
        assertEquals(GeminiErrors.Kind.NETWORK, GeminiErrors.classify(null, "connect timed out"))
    }

    @Test
    fun `알 수 없는 오류는 UNKNOWN`() {
        assertEquals(GeminiErrors.Kind.UNKNOWN, GeminiErrors.classify(500, "internal"))
        assertEquals(GeminiErrors.Kind.UNKNOWN, GeminiErrors.classify(null, null))
    }
}
