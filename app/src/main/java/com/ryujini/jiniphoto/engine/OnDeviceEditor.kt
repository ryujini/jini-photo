package com.ryujini.jiniphoto.engine

import android.graphics.Bitmap

/**
 * Bitmap 위에서 처리용 사본을 만듭니다.
 *
 * 폰 메모리와 계산 시간을 아끼려고 긴 변을 [maxDim] 로 줄인 사본에서 처리하고,
 * 결과를 원본 크기 화면에 보여 줍니다.
 */
object OnDeviceEditor {

    const val WORK_MAX_DIM = 1600

    /** 처리용 사본. 이미 작으면 ARGB_8888 사본을 그대로 씁니다. */
    fun workCopy(source: Bitmap, maxDim: Int = WORK_MAX_DIM): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= maxDim) {
            return source.copy(Bitmap.Config.ARGB_8888, false) ?: source
        }
        val ratio = maxDim.toFloat() / longest
        val width = (source.width * ratio).toInt().coerceAtLeast(1)
        val height = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }
}
