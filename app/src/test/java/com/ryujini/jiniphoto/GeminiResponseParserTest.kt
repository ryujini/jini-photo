package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.net.GeminiResponseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** generateContent 응답 해석. */
class GeminiResponseParserTest {

    @Test
    fun `inlineData 의 이미지를 뽑아낸다`() {
        val json = """
            {"candidates":[{"content":{"parts":[
              {"text":"edited"},
              {"inlineData":{"mimeType":"image/png","data":"iVBORw0KGgo="}}
            ]}}]}
        """.trimIndent()

        val parsed = GeminiResponseParser.parse(json)

        assertTrue(parsed.hasImage)
        assertFalse(parsed.failed)
        assertEquals(1, parsed.images.size)
        assertEquals("image/png", parsed.images[0].mimeType)
        assertEquals("iVBORw0KGgo=", parsed.images[0].base64)
        assertEquals("edited", parsed.text)
    }

    @Test
    fun `snake_case inline_data 도 읽는다`() {
        val json = """
            {"candidates":[{"content":{"parts":[
              {"inline_data":{"mime_type":"image/jpeg","data":"QUJD"}}
            ]}}]}
        """.trimIndent()

        val parsed = GeminiResponseParser.parse(json)

        assertEquals(1, parsed.images.size)
        assertEquals("image/jpeg", parsed.images[0].mimeType)
        assertEquals("QUJD", parsed.images[0].base64)
    }

    @Test
    fun `mimeType 이 없으면 png 로 본다`() {
        val json = """{"candidates":[{"content":{"parts":[{"inlineData":{"data":"QUJD"}}]}}]}"""
        val parsed = GeminiResponseParser.parse(json)
        assertEquals("image/png", parsed.images[0].mimeType)
    }

    @Test
    fun `글만 돌아오면 실패로 표시된다`() {
        val json = """{"candidates":[{"content":{"parts":[{"text":"죄송하지만 이 사진은 편집할 수 없습니다"}]}}]}"""
        val parsed = GeminiResponseParser.parse(json)

        assertFalse(parsed.hasImage)
        assertTrue(parsed.failed)
        assertEquals("죄송하지만 이 사진은 편집할 수 없습니다", parsed.text)
    }

    @Test
    fun `API 오류 메시지를 꺼낸다`() {
        val json = """
            {"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}
        """.trimIndent()

        val parsed = GeminiResponseParser.parse(json, 400)

        assertTrue(parsed.failed)
        assertTrue(parsed.errorMessage!!.contains("API key not valid"))
        assertFalse(parsed.hasImage)
    }

    @Test
    fun `안전 정책으로 차단된 프롬프트를 구분한다`() {
        val json = """{"promptFeedback":{"blockReason":"IMAGE_SAFETY"}}"""
        val parsed = GeminiResponseParser.parse(json, 200)

        assertTrue(parsed.failed)
        assertEquals("IMAGE_SAFETY", parsed.blockReason)
    }

    @Test
    fun `후보가 비어 있으면 오류`() {
        val parsed = GeminiResponseParser.parse("""{"candidates":[]}""")
        assertTrue(parsed.failed)
        assertNull(parsed.text)
    }

    @Test
    fun `깨진 JSON 이면 예외 대신 오류를 돌려준다`() {
        val parsed = GeminiResponseParser.parse("not-json")
        assertTrue(parsed.failed)
    }
}
