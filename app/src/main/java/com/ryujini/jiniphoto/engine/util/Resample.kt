package com.ryujini.jiniphoto.engine.util

import kotlin.math.roundToInt

/**
 * 픽셀 배열 크기 바꾸기. (순수 계산 · 단위 테스트 대상)
 */
object Resample {

    /** 사진은 부드럽게(양선형) 줄이고 늘립니다. */
    fun bilinear(
        source: IntArray,
        width: Int,
        height: Int,
        targetWidth: Int,
        targetHeight: Int
    ): IntArray {
        if (width <= 0 || height <= 0 || targetWidth <= 0 || targetHeight <= 0) return IntArray(0)
        if (width == targetWidth && height == targetHeight) return source.copyOf()
        val out = IntArray(targetWidth * targetHeight)
        val scaleX = width.toFloat() / targetWidth
        val scaleY = height.toFloat() / targetHeight
        for (ty in 0 until targetHeight) {
            val sy = ((ty + 0.5f) * scaleY - 0.5f).coerceIn(0f, height - 1f)
            val y0 = sy.toInt()
            val y1 = (y0 + 1).coerceAtMost(height - 1)
            val fy = sy - y0
            for (tx in 0 until targetWidth) {
                val sx = ((tx + 0.5f) * scaleX - 0.5f).coerceIn(0f, width - 1f)
                val x0 = sx.toInt()
                val x1 = (x0 + 1).coerceAtMost(width - 1)
                val fx = sx - x0
                val p00 = source[y0 * width + x0]
                val p10 = source[y0 * width + x1]
                val p01 = source[y1 * width + x0]
                val p11 = source[y1 * width + x1]
                val r = lerp2(p00, p10, p01, p11, fx, fy, 16)
                val g = lerp2(p00, p10, p01, p11, fx, fy, 8)
                val b = lerp2(p00, p10, p01, p11, fx, fy, 0)
                out[ty * targetWidth + tx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    private fun lerp2(
        p00: Int, p10: Int, p01: Int, p11: Int,
        fx: Float, fy: Float, shift: Int
    ): Int {
        val c00 = (p00 shr shift) and 0xFF
        val c10 = (p10 shr shift) and 0xFF
        val c01 = (p01 shr shift) and 0xFF
        val c11 = (p11 shr shift) and 0xFF
        val top = c00 + (c10 - c00) * fx
        val bottom = c01 + (c11 - c01) * fx
        return (top + (bottom - top) * fy).roundToInt().coerceIn(0, 255)
    }

    /** 마스크는 가까운 값으로(최근접). 지울 곳이 흐려지면 안 됩니다. */
    fun nearestMask(
        mask: BooleanArray,
        width: Int,
        height: Int,
        targetWidth: Int,
        targetHeight: Int
    ): BooleanArray {
        if (width <= 0 || height <= 0 || targetWidth <= 0 || targetHeight <= 0) {
            return BooleanArray(0)
        }
        if (width == targetWidth && height == targetHeight) return mask.copyOf()
        val out = BooleanArray(targetWidth * targetHeight)
        for (ty in 0 until targetHeight) {
            val sy = ((ty + 0.5f) * height / targetHeight).toInt().coerceIn(0, height - 1)
            for (tx in 0 until targetWidth) {
                val sx = ((tx + 0.5f) * width / targetWidth).toInt().coerceIn(0, width - 1)
                out[ty * targetWidth + tx] = mask[sy * width + sx]
            }
        }
        return out
    }
}
