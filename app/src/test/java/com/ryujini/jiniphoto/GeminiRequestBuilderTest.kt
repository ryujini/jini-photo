package com.ryujini.jiniphoto

import com.google.gson.JsonParser
import com.ryujini.jiniphoto.net.GeminiRequestBuilder
import com.ryujini.jiniphoto.net.GeminiRequestBuilder.InlineImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** generateContent 요청 JSON 모양. */
class GeminiRequestBuilderTest {

    private val image = InlineImage("image/jpeg", "QUJD")

    @Test
    fun `모델별 generateContent 주소를 만든다`() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-nano-banana-2.1:generateContent",
            GeminiRequestBuilder.endpoint("gemini-nano-banana-2.1")
        )
    }

    @Test
    fun `글 파트가 이미지 파트보다 먼저 온다`() {
        val json = GeminiRequestBuilder.build("caricature please", listOf(image))
        val parts = JsonParser.parseString(json).asJsonObject
            .getAsJsonArray("contents")[0].asJsonObject
            .getAsJsonArray("parts")

        assertEquals(2, parts.size())
        assertEquals("caricature please", parts[0].asJsonObject.get("text").asString)
        assertNotNull(parts[1].asJsonObject.getAsJsonObject("inline_data"))
    }

    @Test
    fun `이미지는 inline_data 의 mime_type 과 base64 data 로 들어간다`() {
        val json = GeminiRequestBuilder.build("edit", listOf(image))
        val inline = JsonParser.parseString(json).asJsonObject
            .getAsJsonArray("contents")[0].asJsonObject
            .getAsJsonArray("parts")[1].asJsonObject
            .getAsJsonObject("inline_data")

        assertEquals("image/jpeg", inline.get("mime_type").asString)
        assertEquals("QUJD", inline.get("data").asString)
    }

    @Test
    fun `이미지 두 장(원본과 마스크 사본)을 순서대로 넣을 수 있다`() {
        val json = GeminiRequestBuilder.build(
            "remove magenta",
            listOf(image, InlineImage("image/png", "WFla"))
        )
        val parts = JsonParser.parseString(json).asJsonObject
            .getAsJsonArray("contents")[0].asJsonObject
            .getAsJsonArray("parts")

        assertEquals(3, parts.size())
        assertEquals(
            "QUJD",
            parts[1].asJsonObject.getAsJsonObject("inline_data").get("data").asString
        )
        assertEquals(
            "WFla",
            parts[2].asJsonObject.getAsJsonObject("inline_data").get("data").asString
        )
    }

    @Test
    fun `응답 모달리티는 TEXT 와 IMAGE`() {
        val json = GeminiRequestBuilder.build("edit", listOf(image))
        val config = JsonParser.parseString(json).asJsonObject
            .getAsJsonObject("generationConfig")
        val modalities = config.getAsJsonArray("responseModalities").map { it.asString }

        assertEquals(listOf("TEXT", "IMAGE"), modalities)
        assertEquals(1, config.get("candidateCount").asInt)
    }

    @Test
    fun `인물 사진 보정을 위해 안전 임계값을 낮춘다`() {
        val json = GeminiRequestBuilder.build("retouch", listOf(image))
        val settings = JsonParser.parseString(json).asJsonObject
            .getAsJsonArray("safetySettings")
        assertEquals(4, settings.size())
        settings.forEach {
            assertEquals("BLOCK_ONLY_HIGH", it.asJsonObject.get("threshold").asString)
        }
    }

    @Test
    fun `안전 설정을 끄면 항목이 빠진다`() {
        val json = GeminiRequestBuilder.build(
            "edit", listOf(image), includeSafetySettings = false
        )
        assertTrue(!JsonParser.parseString(json).asJsonObject.has("safetySettings"))
    }

    @Test
    fun `프롬프트의 특수 문자도 JSON 이 깨지지 않게 이스케이프된다`() {
        val tricky = "따옴표 \" 와 줄바꿈\n그리고 역슬래시 \\ 와 😀"
        val json = GeminiRequestBuilder.build(tricky, listOf(image))
        val parsed = JsonParser.parseString(json).asJsonObject
            .getAsJsonArray("contents")[0].asJsonObject
            .getAsJsonArray("parts")[0].asJsonObject
            .get("text").asString

        assertEquals(tricky, parsed)
    }
}
