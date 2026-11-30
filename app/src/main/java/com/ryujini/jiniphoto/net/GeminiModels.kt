package com.ryujini.jiniphoto.net

/**
 * Gemini 이미지 편집 모델 목록과 자동 재시도 규칙.
 *
 * 2026-12 기준 Gemini API 문서(ai.google.dev/gemini-api/docs/image-generation)의
 * Nano Banana 계열 모델을 사용합니다.
 *  - gemini-nano-banana-2.1   : 문서가 권장하는 기본 이미지 생성/편집 모델
 *  - gemini-3.1-flash-image   : Nano Banana 2 (이전 세대 주력)
 *  - gemini-2.5-flash-image   : Nano Banana (레거시, 계정에 따라 여전히 사용 가능)
 */
object GeminiModels {

    const val NANO_BANANA_2_1 = "gemini-nano-banana-2.1"
    const val NANO_BANANA_2 = "gemini-3.1-flash-image"
    const val NANO_BANANA_LEGACY = "gemini-2.5-flash-image"

    val known: List<String> = listOf(NANO_BANANA_2_1, NANO_BANANA_2, NANO_BANANA_LEGACY)

    val labels: Map<String, String> = mapOf(
        NANO_BANANA_2_1 to "Nano Banana 2.1 (권장)",
        NANO_BANANA_2 to "Nano Banana 2 · 3.1 Flash Image",
        NANO_BANANA_LEGACY to "Nano Banana · 2.5 Flash Image (레거시)"
    )

    fun labelOf(model: String): String = labels[model] ?: model

    /**
     * 선택한 모델을 먼저 쓰고, 없거나 거절되면 알려진 다른 모델을 차례로 시도합니다.
     * 빈 값이면 기본 모델부터 시작합니다.
     */
    fun candidates(preferred: String?): List<String> {
        val first = preferred?.trim()?.takeIf { it.isNotEmpty() } ?: NANO_BANANA_2_1
        val list = ArrayList<String>(known.size + 1)
        list.add(first)
        known.forEach { if (it != first) list.add(it) }
        return list
    }

    /**
     * 이 실패는 "다른 모델로 다시 해 볼 만한가"를 판단합니다.
     * 모델을 찾을 수 없거나(404) 모델이 해당 기능을 지원하지 않는다는 400 응답만 재시도합니다.
     * 키 오류(401/403), 할당량(429), 서버 오류(5xx)는 모델을 바꿔도 결과가 같습니다.
     */
    fun shouldTryNextModel(httpCode: Int, message: String?): Boolean {
        if (httpCode == 404) return true
        if (httpCode != 400) return false
        val text = message?.lowercase() ?: return false
        val aboutModel = text.contains("model")
        val unsupported = text.contains("not found") ||
            text.contains("not supported") ||
            text.contains("unsupported") ||
            text.contains("does not support") ||
            text.contains("invalid")
        return aboutModel && unsupported
    }
}
