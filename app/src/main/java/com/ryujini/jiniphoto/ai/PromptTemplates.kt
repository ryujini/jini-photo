package com.ryujini.jiniphoto.ai

/**
 * 기능별 Gemini 편집 프롬프트.
 *
 * - 캐리커처: 특징을 과장하되 얼굴은 알아볼 수 있게
 * - 인물 보정: 피부결을 살린 자연스러운 리터칭(플라스틱 피부 금지)
 * - AI 지우개: 마젠타색으로 칠한 부분을 지우고 배경을 자연스럽게 채움
 *
 * 안드로이드 클래스에 기대지 않아 JVM 테스트에서 문구를 확인할 수 있습니다.
 */
object PromptTemplates {

    /** 정규화 좌표(0~1) 사각형. 지우개 힌트로 함께 넘깁니다. */
    data class NormRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        fun percentText(): String {
            fun p(v: Float) = (v.coerceIn(0f, 1f) * 100f).toInt()
            return "x ${p(left)}~${p(right)}%, y ${p(top)}~${p(bottom)}%"
        }
    }

    fun caricature(): String = """
        Turn this photo into a warm, hand-drawn caricature illustration.
        - Keep the person clearly recognizable: same face shape, hair, glasses, clothing and pose.
        - Gently exaggerate the most characteristic features (head slightly larger, eyes and smile a bit bigger) like a friendly street artist's caricature.
        - Use clean line work, soft cel shading and a lively warm color palette.
        - Keep the same framing and background composition as the original photo.
        - Do not add any text, watermark, frame or signature.
        - Return a single finished illustration.
    """.trimIndent()

    fun portraitRetouch(): String = """
        Professionally retouch this portrait photo like a high-end photo studio, keeping it fully photorealistic.
        - Smooth skin while preserving natural skin texture and pores; remove temporary blemishes, redness and shine.
        - Even out skin tone and gently soften dark circles, without changing the person's identity or face shape.
        - Brighten and clarify the eyes, keep catchlights natural.
        - Improve overall lighting and contrast softly, keep colors true to life.
        - Keep hair, clothing, accessories, pose, framing and background exactly as they are.
        - No plastic or over-smoothed skin, no heavy makeup, no beauty-filter artifacts.
        - Return a single photo at the same composition as the original.
    """.trimIndent()

    fun objectRemoval(box: NormRect?): String {
        val hint = if (box != null) {
            "The area to remove is around ${box.percentText()} of the image."
        } else {
            "The area to remove is marked with the highlight color."
        }
        return """
            Remove the object that is marked with the semi-transparent magenta highlight in this image.
            - Erase the highlighted object completely, including its shadow and edges.
            - Rebuild the background behind it so the texture, lighting, perspective and colors blend seamlessly with the surroundings.
            - $hint
            - Do not leave any magenta highlight color in the result.
            - Do not change anything outside the removed area; keep people, text and framing exactly the same.
            - Return a single edited photo with the same composition as the original.
        """.trimIndent()
    }

    /** 지우개 요청에 함께 보낼 짧은 안내(두 번째 이미지가 마스크 사본임을 알려 줍니다). */
    fun maskHint(): String =
        "If two images are provided, the first is the original photo and the second is the same photo with the removal area highlighted in magenta."
}
