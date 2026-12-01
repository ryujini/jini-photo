package com.ryujini.jiniphoto.engine.util

/**
 * 마스크를 부드럽게 다루는 순수 계산 모음. (안드로이드에 기대지 않아 단위 테스트로 검증합니다)
 */
object SoftMask {

    fun fromBoolean(mask: BooleanArray): FloatArray = FloatArray(mask.size) { if (mask[it]) 1f else 0f }

    /** 마스크를 조금 넓힙니다(테두리 남음 방지). */
    fun dilate(mask: BooleanArray, width: Int, height: Int, radius: Int): BooleanArray {
        if (radius <= 0) return mask.copyOf()
        val out = mask.copyOf()
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (!mask[y * width + x]) continue
                val y0 = (y - radius).coerceAtLeast(0)
                val y1 = (y + radius).coerceAtMost(height - 1)
                val x0 = (x - radius).coerceAtLeast(0)
                val x1 = (x + radius).coerceAtMost(width - 1)
                for (sy in y0..y1) {
                    for (sx in x0..x1) out[sy * width + sx] = true
                }
            }
        }
        return out
    }

    /**
     * 0~1 값 배열을 박스 흐림으로 부드럽게 만듭니다(가장자리 페더링).
     * 두 번 나눠 적용해(가로 → 세로) 큰 반경도 빠르게 처리합니다.
     */
    fun blur(values: FloatArray, width: Int, height: Int, radius: Int): FloatArray {
        if (radius <= 0 || width <= 0 || height <= 0) return values.copyOf()
        val horizontal = FloatArray(values.size)
        for (y in 0 until height) {
            var sum = 0f
            val row = y * width
            for (x in -radius..radius) sum += values[row + x.coerceIn(0, width - 1)]
            val window = (radius * 2 + 1)
            for (x in 0 until width) {
                horizontal[row + x] = sum / window
                val outIndex = (x - radius).coerceIn(0, width - 1)
                val inIndex = (x + radius + 1).coerceIn(0, width - 1)
                sum += values[row + inIndex] - values[row + outIndex]
            }
        }
        val vertical = FloatArray(values.size)
        for (x in 0 until width) {
            var sum = 0f
            for (y in -radius..radius) sum += horizontal[y.coerceIn(0, height - 1) * width + x]
            val window = (radius * 2 + 1)
            for (y in 0 until height) {
                vertical[y * width + x] = sum / window
                val outIndex = (y - radius).coerceIn(0, height - 1)
                val inIndex = (y + radius + 1).coerceIn(0, height - 1)
                sum += horizontal[inIndex * width + x] - horizontal[outIndex * width + x]
            }
        }
        return vertical
    }

    /** 0~1 값을 0~255 바이트로. */
    fun toBytes(values: FloatArray): ByteArray = ByteArray(values.size) {
        (values[it] * 255f).toInt().coerceIn(0, 255).toByte()
    }

    fun fromBytes(values: ByteArray): FloatArray = FloatArray(values.size) {
        ((values[it].toInt() and 0xFF) / 255f)
    }
}
