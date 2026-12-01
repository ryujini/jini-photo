package com.ryujini.jiniphoto.engine.caricature

import kotlin.math.roundToInt

/**
 * AnimeGANv2 모델의 입출력 변환. 순수 계산이라 단위 테스트로 확인합니다.
 *
 * 입력  : [1, 256, 256, 3] float32, RGB 를 0~255 → −1~1 로 옮긴 값
 * 출력  : [1, 256, 256, 3] float32, tanh 라서 −1~1 → 0~255 로 되돌립니다
 */
object StyleNet {

    const val SIZE = 256

    fun toModelInput(pixels: IntArray, size: Int = SIZE): FloatArray {
        require(pixels.size >= size * size) { "픽셀 수가 모자랍니다" }
        val out = FloatArray(size * size * 3)
        var o = 0
        for (i in 0 until size * size) {
            val p = pixels[i]
            out[o++] = ((p shr 16) and 0xFF) / 127.5f - 1f
            out[o++] = ((p shr 8) and 0xFF) / 127.5f - 1f
            out[o++] = (p and 0xFF) / 127.5f - 1f
        }
        return out
    }

    fun fromModelOutput(values: FloatArray, size: Int = SIZE): IntArray {
        require(values.size >= size * size * 3) { "출력 값이 모자랍니다" }
        val out = IntArray(size * size)
        var o = 0
        for (i in 0 until size * size) {
            val r = toByte(values[o])
            val g = toByte(values[o + 1])
            val b = toByte(values[o + 2])
            o += 3
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    /**
     * 만화로 바꾼 그림에 원본 결을 조금 섞습니다.
     * [detail] 0 이면 만화만, 0.15 정도면 원본의 결이 살짝 남아 덜 뭉개져 보입니다.
     */
    fun blend(style: IntArray, source: IntArray, detail: Float): IntArray {
        val amount = detail.coerceIn(0f, 0.5f)
        if (amount <= 0f) return style.copyOf()
        val out = IntArray(style.size)
        for (i in style.indices) {
            val s = style[i]
            val o = source[i]
            val r = mix((s shr 16) and 0xFF, (o shr 16) and 0xFF, amount)
            val g = mix((s shr 8) and 0xFF, (o shr 8) and 0xFF, amount)
            val b = mix(s and 0xFF, o and 0xFF, amount)
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    private fun mix(a: Int, b: Int, amount: Float): Int {
        val value = a * (1f - amount) + b * amount
        return value.roundToInt().coerceIn(0, 255)
    }

    private fun toByte(value: Float): Int = ((value + 1f) * 127.5f).roundToInt().coerceIn(0, 255)
}
