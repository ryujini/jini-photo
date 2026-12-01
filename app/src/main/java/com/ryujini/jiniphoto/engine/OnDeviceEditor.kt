package com.ryujini.jiniphoto.engine

import android.graphics.Bitmap

/**
 * [PixelOps] 를 Bitmap 위에서 실행합니다.
 * 늘 같은 스레드(작업 스레드)에서 부르고, 결과는 새 Bitmap 으로 돌려줍니다.
 *
 * 폰 메모리와 계산 시간을 아끼려고 긴 변을 [WORK_MAX_DIM] 로 줄인 사본에서 처리합니다.
 * (Gemini 경로가 1536 으로 줄여 보내는 것과 같은 화질 기준입니다.)
 */
object OnDeviceEditor {

    const val WORK_MAX_DIM = 1600

    /** 처리용 사본. 이미 작으면 ARGB_8888 사본을 그대로 씁니다. */
    fun workCopy(source: Bitmap): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= WORK_MAX_DIM) {
            return source.copy(Bitmap.Config.ARGB_8888, false) ?: source
        }
        val ratio = WORK_MAX_DIM.toFloat() / longest
        val w = (source.width * ratio).toInt().coerceAtLeast(1)
        val h = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }

    fun retouch(source: Bitmap, strength: Float = 0.85f): Bitmap =
        mapPixels(workCopy(source)) { pixels, w, h -> PixelOps.retouch(pixels, w, h, strength) }

    fun caricature(source: Bitmap): Bitmap =
        mapPixels(workCopy(source)) { pixels, w, h -> PixelOps.cartoonize(pixels, w, h) }

    /**
     * [mask] 는 원본 사진 픽셀 좌표계의 true=지울 곳 입니다.
     * 처리 사본 크기에 맞춰 마스크를 다시 표본화합니다.
     */
    fun erase(source: Bitmap, mask: BooleanArray): Bitmap {
        if (mask.none { it }) return source.copy(Bitmap.Config.ARGB_8888, false) ?: source
        val work = workCopy(source)
        val workMask = if (work.width == source.width && work.height == source.height) {
            mask
        } else {
            PixelOps.resampleMask(mask, source.width, source.height, work.width, work.height)
        }
        if (workMask.none { it }) return source.copy(Bitmap.Config.ARGB_8888, false) ?: source
        return mapPixels(work) { pixels, w, h -> PixelOps.inpaint(pixels, w, h, workMask) }
    }

    private inline fun mapPixels(
        source: Bitmap,
        crossinline transform: (IntArray, Int, Int) -> IntArray
    ): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val result = transform(pixels, width, height)
        return Bitmap.createBitmap(result, width, height, Bitmap.Config.ARGB_8888)
    }
}
