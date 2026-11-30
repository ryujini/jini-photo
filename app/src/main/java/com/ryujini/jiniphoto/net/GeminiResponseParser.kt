package com.ryujini.jiniphoto.net

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * generateContent 응답에서 이미지 파트(인라인 데이터)와 글, 오류를 뽑아냅니다.
 *
 * 응답 예:
 * {
 *   "candidates": [{ "content": { "parts": [
 *       { "text": "..." },
 *       { "inlineData": { "mimeType": "image/png", "data": "iVBOR..." } }
 *   ]}}]
 * }
 *
 * REST 는 camelCase(inlineData)와 snake_case(inline_data)를 모두 받아 주므로 둘 다 읽습니다.
 */
object GeminiResponseParser {

    data class ParsedImage(val mimeType: String, val base64: String)

    data class Parsed(
        val images: List<ParsedImage> = emptyList(),
        val text: String? = null,
        val errorMessage: String? = null,
        val blockReason: String? = null,
        val finishReason: String? = null
    ) {
        val hasImage: Boolean get() = images.isNotEmpty()
        val failed: Boolean get() = errorMessage != null || blockReason != null
    }

    fun parse(json: String, httpCode: Int = 200): Parsed {
        val root: JsonObject = try {
            JsonParser.parseString(json).asJsonObject
        } catch (e: Exception) {
            return Parsed(errorMessage = "응답을 해석하지 못했습니다")
        }

        // API 오류 형식: { "error": { "code": 400, "message": "..." } }
        root.getAsJsonObject("error")?.let { err ->
            val message = err.stringOrNull("message") ?: err.stringOrNull("status")
            return Parsed(errorMessage = message ?: "API 오류 (HTTP $httpCode)")
        }

        root.getAsJsonObject("promptFeedback")?.let { feedback ->
            val reason = feedback.stringOrNull("blockReason")
            if (!reason.isNullOrBlank()) {
                return Parsed(blockReason = reason, errorMessage = "프롬프트가 안전 정책으로 차단되었습니다: $reason")
            }
        }

        val candidate = root.getAsJsonArray("candidates")?.firstOrNull()?.let {
            runCatching { it.asJsonObject }.getOrNull()
        } ?: return Parsed(errorMessage = "응답에 후보가 없습니다")

        val finishReason = candidate.stringOrNull("finishReason")
        if (finishReason != null && finishReason in BLOCKING_FINISH_REASONS) {
            return Parsed(
                finishReason = finishReason,
                errorMessage = "이미지가 안전 정책으로 차단되었습니다: $finishReason"
            )
        }

        val parts = candidate.getAsJsonObject("content")?.getAsJsonArray("parts")
            ?: return Parsed(
                finishReason = finishReason,
                errorMessage = "응답에 이미지가 없습니다"
            )

        val images = ArrayList<ParsedImage>()
        val texts = ArrayList<String>()
        for (element in parts) {
            val part = runCatching { element.asJsonObject }.getOrNull() ?: continue
            part.stringOrNull("text")?.takeIf { it.isNotBlank() }?.let { texts.add(it) }

            val inline = part.getAsJsonObject("inlineData") ?: part.getAsJsonObject("inline_data")
            if (inline != null) {
                val data = inline.stringOrNull("data")
                val mime = inline.stringOrNull("mimeType") ?: inline.stringOrNull("mime_type")
                if (!data.isNullOrBlank()) {
                    images.add(ParsedImage(mimeType = mime ?: "image/png", base64 = data))
                }
            }
        }

        return Parsed(
            images = images,
            text = texts.joinToString("\n").takeIf { it.isNotBlank() },
            finishReason = finishReason,
            errorMessage = if (images.isEmpty()) "응답에 이미지가 없습니다" else null
        )
    }

    private val BLOCKING_FINISH_REASONS = setOf(
        "SAFETY", "IMAGE_SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "RECITATION"
    )

    private fun JsonObject.stringOrNull(name: String): String? {
        val element: JsonElement = this.get(name) ?: return null
        return if (element.isJsonNull) null else runCatching { element.asString }.getOrNull()
    }
}
