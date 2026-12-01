package com.ryujini.jiniphoto.retouch

/**
 * 포즈 분할 마스크(보통 256×256)를 사진 크기로 부드럽게 늘립니다.
 * (순수 계산 · 단위 테스트 대상)
 */
object MaskScale {

    fun bilinear(
        source: FloatArray,
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int
    ): FloatArray {
        if (sourceWidth <= 0 || sourceHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) {
            return FloatArray(0)
        }
        if (sourceWidth == targetWidth && sourceHeight == targetHeight) return source.copyOf()
        val out = FloatArray(targetWidth * targetHeight)
        val scaleX = sourceWidth.toFloat() / targetWidth
        val scaleY = sourceHeight.toFloat() / targetHeight
        for (ty in 0 until targetHeight) {
            val sy = ((ty + 0.5f) * scaleY - 0.5f).coerceIn(0f, sourceHeight - 1f)
            val y0 = sy.toInt()
            val y1 = (y0 + 1).coerceAtMost(sourceHeight - 1)
            val fy = sy - y0
            for (tx in 0 until targetWidth) {
                val sx = ((tx + 0.5f) * scaleX - 0.5f).coerceIn(0f, sourceWidth - 1f)
                val x0 = sx.toInt()
                val x1 = (x0 + 1).coerceAtMost(sourceWidth - 1)
                val fx = sx - x0
                val top = source[y0 * sourceWidth + x0] +
                    (source[y0 * sourceWidth + x1] - source[y0 * sourceWidth + x0]) * fx
                val bottom = source[y1 * sourceWidth + x0] +
                    (source[y1 * sourceWidth + x1] - source[y1 * sourceWidth + x0]) * fx
                out[ty * targetWidth + tx] = top + (bottom - top) * fy
            }
        }
        return out
    }
}
