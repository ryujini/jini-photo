package com.ryujini.jiniphoto.net

/**
 * HTTP 코드와 API 메시지를 화면에 보여 줄 오류 종류로 나눕니다.
 * (순수 함수라 JVM 테스트로 확인합니다.)
 */
object GeminiErrors {

    enum class Kind {
        INVALID_KEY,
        QUOTA,
        BLOCKED,
        NETWORK,
        NO_IMAGE,
        MODEL_UNAVAILABLE,
        UNKNOWN
    }

    fun classify(httpCode: Int?, message: String?): Kind {
        val text = message?.lowercase().orEmpty()
        if (httpCode == null) {
            return if (text.contains("timeout") || text.contains("timed out") || text.contains("connect")) {
                Kind.NETWORK
            } else {
                Kind.UNKNOWN
            }
        }
        return when {
            httpCode == 401 || httpCode == 403 -> Kind.INVALID_KEY
            httpCode == 429 -> Kind.QUOTA
            httpCode == 404 -> Kind.MODEL_UNAVAILABLE
            text.contains("api key not valid") || text.contains("api_key_invalid") -> Kind.INVALID_KEY
            text.contains("quota") || text.contains("rate limit") || text.contains("resource_exhausted") -> Kind.QUOTA
            text.contains("safety") || text.contains("blocked") || text.contains("prohibited") -> Kind.BLOCKED
            text.contains("does not support") || text.contains("not supported") -> Kind.MODEL_UNAVAILABLE
            else -> Kind.UNKNOWN
        }
    }
}
