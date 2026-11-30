package com.ryujini.jiniphoto.image

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 사진 크기 계산(순수 함수).
 * 큰 사진을 메모리에 맞게 줄이고, API 로 보낼 때 긴 변을 제한합니다.
 */
object Scaling {

    /** BitmapFactory inSampleSize: 2의 거듭제곱. */
    fun sampleSizeFor(width: Int, height: Int, maxDim: Int): Int {
        if (width <= 0 || height <= 0 || maxDim <= 0) return 1
        var sample = 1
        val longest = max(width, height)
        while (longest / sample > maxDim) {
            sample *= 2
        }
        return sample
    }

    /** 긴 변이 maxDim 이하가 되도록 한 목표 크기. */
    fun targetSize(width: Int, height: Int, maxDim: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1 to 1
        val longest = max(width, height)
        if (longest <= maxDim) return width to height
        val ratio = maxDim.toFloat() / longest
        val w = (width * ratio).roundToInt().coerceAtLeast(1)
        val h = (height * ratio).roundToInt().coerceAtLeast(1)
        return w to h
    }

    /** 지우개 마스크를 칠할 때 너무 큰 사진은 계산 비용이 커서 한 번 줄입니다. */
    fun clampEditingSize(width: Int, height: Int, maxDim: Int = 2048): Pair<Int, Int> =
        targetSize(width, height, maxDim)

    fun minDimension(a: Int, b: Int): Int = min(a, b)
}
