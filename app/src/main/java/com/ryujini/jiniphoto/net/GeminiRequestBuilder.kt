package com.ryujini.jiniphoto.net

/**
 * Gemini generateContent 요청 JSON 을 만듭니다.
 *
 * REST 규격: POST /v1beta/models/{model}:generateContent
 *  - contents[0].parts : 글 프롬프트 + inline_data(이미지)
 *  - generationConfig.responseModalities : ["TEXT", "IMAGE"] (이미지 결과를 함께 받음)
 *
 * Gson 으로 만들어 문자열 이스케이프를 안전하게 처리하고, 안드로이드 클래스에
 * 기대지 않으므로 JVM 단위 테스트에서 그대로 검증합니다.
 */
object GeminiRequestBuilder {

    const val ENDPOINT_BASE = "https://generativelanguage.googleapis.com/v1beta"

    data class InlineImage(val mimeType: String, val base64: String)

    private val SAFETY_CATEGORIES = listOf(
        "HARM_CATEGORY_HARASSMENT",
        "HARM_CATEGORY_HATE_SPEECH",
        "HARM_CATEGORY_SEXUALLY_EXPLICIT",
        "HARM_CATEGORY_DANGEROUS_CONTENT"
    )

    fun endpoint(model: String): String = "$ENDPOINT_BASE/models/$model:generateContent"

    /**
     * @param prompt  사용자 의도가 담긴 글
     * @param images  참고 이미지(원본, 마스크가 칠해진 사본 등). 최대 2장을 권장.
     * @param includeSafetySettings 인물 사진 보정에서 과도한 차단을 줄이기 위해 BLOCK_ONLY_HIGH 사용
     */
    fun build(
        prompt: String,
        images: List<InlineImage>,
        includeSafetySettings: Boolean = true
    ): String {
        val root = com.google.gson.JsonObject()

        val parts = com.google.gson.JsonArray()
        parts.add(com.google.gson.JsonObject().apply {
            addProperty("text", prompt)
        })
        images.forEach { image ->
            val inline = com.google.gson.JsonObject()
            inline.addProperty("mime_type", image.mimeType)
            inline.addProperty("data", image.base64)
            parts.add(com.google.gson.JsonObject().apply { add("inline_data", inline) })
        }

        val content = com.google.gson.JsonObject()
        content.addProperty("role", "user")
        content.add("parts", parts)

        val contents = com.google.gson.JsonArray()
        contents.add(content)
        root.add("contents", contents)

        val modalities = com.google.gson.JsonArray()
        modalities.add("TEXT")
        modalities.add("IMAGE")

        val generationConfig = com.google.gson.JsonObject()
        generationConfig.add("responseModalities", modalities)
        generationConfig.addProperty("candidateCount", 1)
        root.add("generationConfig", generationConfig)

        if (includeSafetySettings) {
            val settings = com.google.gson.JsonArray()
            SAFETY_CATEGORIES.forEach { category ->
                settings.add(com.google.gson.JsonObject().apply {
                    addProperty("category", category)
                    addProperty("threshold", "BLOCK_ONLY_HIGH")
                })
            }
            root.add("safetySettings", settings)
        }

        return root.toString()
    }
}
