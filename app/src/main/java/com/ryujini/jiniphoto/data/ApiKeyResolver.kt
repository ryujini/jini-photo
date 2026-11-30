package com.ryujini.jiniphoto.data

/**
 * API 키 선택 규칙.
 *
 * 1) 앱 설정 창에서 저장한 키
 * 2) 빌드 시 환경 변수(GEMINI_API_KEY)로 심은 BuildConfig 기본 키
 *
 * 둘 다 없으면 null 을 돌려줍니다. 공백만 있는 값은 없는 것으로 봅니다.
 * (안드로이드 클래스에 기대지 않는 순수 함수라 JVM 단위 테스트로 확인합니다.)
 */
object ApiKeyResolver {

    enum class Source { SAVED, BUILD, NONE }

    fun resolve(savedKey: String?, buildKey: String?): String? {
        val saved = savedKey?.trim()
        if (!saved.isNullOrEmpty()) return saved
        val build = buildKey?.trim()
        if (!build.isNullOrEmpty()) return build
        return null
    }

    fun source(savedKey: String?, buildKey: String?): Source {
        val saved = savedKey?.trim()
        if (!saved.isNullOrEmpty()) return Source.SAVED
        val build = buildKey?.trim()
        if (!build.isNullOrEmpty()) return Source.BUILD
        return Source.NONE
    }

    /** 화면에 보여 줄 때 키 전체를 노출하지 않습니다. 끝 4자리만 남깁니다. */
    fun mask(key: String?): String {
        val k = key?.trim().orEmpty()
        if (k.isEmpty()) return ""
        if (k.length <= 4) return "••••"
        return "••••" + k.takeLast(4)
    }
}
