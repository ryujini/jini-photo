package com.ryujini.jiniphoto.mask

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 화면 좌표 한 점. */
data class Vec2(val x: Float, val y: Float)

/**
 * ImageView(scaleType=fitCenter) 안에서 사진이 실제로 그려지는 위치를 계산합니다.
 *
 * view 좌표 --(viewToImage)--> 사진 픽셀 좌표
 * 사진 픽셀 좌표 --(imageToView)--> view 좌표
 */
data class FitCenter(
    val viewWidth: Int,
    val viewHeight: Int,
    val imageWidth: Int,
    val imageHeight: Int,
    val scale: Float,
    val dx: Float,
    val dy: Float
) {
    fun viewToImage(point: Vec2): Vec2 {
        val x = (point.x - dx) / scale
        val y = (point.y - dy) / scale
        return Vec2(
            x.coerceIn(0f, imageWidth.toFloat()),
            y.coerceIn(0f, imageHeight.toFloat())
        )
    }

    fun imageToView(point: Vec2): Vec2 = Vec2(point.x * scale + dx, point.y * scale + dy)

    /** view 안에서 사진이 차지하는 사각형: left, top, right, bottom */
    fun displayRect(): FloatArray = floatArrayOf(
        dx,
        dy,
        dx + imageWidth * scale,
        dy + imageHeight * scale
    )

    /** view 좌표가 실제 사진 위인지 */
    fun containsViewPoint(point: Vec2): Boolean {
        val r = displayRect()
        return point.x >= r[0] && point.x <= r[2] && point.y >= r[1] && point.y <= r[3]
    }
}

object MaskGeometry {

    fun fitCenter(viewWidth: Int, viewHeight: Int, imageWidth: Int, imageHeight: Int): FitCenter {
        require(viewWidth > 0 && viewHeight > 0 && imageWidth > 0 && imageHeight > 0) {
            "크기는 0보다 커야 합니다"
        }
        val scale = min(viewWidth.toFloat() / imageWidth, viewHeight.toFloat() / imageHeight)
        val dx = (viewWidth - imageWidth * scale) / 2f
        val dy = (viewHeight - imageHeight * scale) / 2f
        return FitCenter(viewWidth, viewHeight, imageWidth, imageHeight, scale, dx, dy)
    }

    /** 영역 선택이 너무 작으면(손가락 떨림) 무시합니다. */
    fun isMeaningfulRegion(rect: FloatArray?, minSidePx: Float = 24f): Boolean {
        if (rect == null || rect.size < 4) return false
        val w = abs(rect[2] - rect[0])
        val h = abs(rect[3] - rect[1])
        return w >= minSidePx && h >= minSidePx
    }

    /** view 좌표 사각형 -> 사진 픽셀 좌표(정규화 아님, 자르기용) */
    fun viewRectToImageRect(rect: FloatArray, fit: FitCenter, imageWidth: Int, imageHeight: Int): IntArray {
        val a = fit.viewToImage(Vec2(rect[0], rect[1]))
        val b = fit.viewToImage(Vec2(rect[2], rect[3]))
        val left = min(a.x, b.x).toInt().coerceIn(0, imageWidth - 1)
        val top = min(a.y, b.y).toInt().coerceIn(0, imageHeight - 1)
        val right = max(a.x, b.x).toInt().coerceIn(left + 1, imageWidth)
        val bottom = max(a.y, b.y).toInt().coerceIn(top + 1, imageHeight)
        return intArrayOf(left, top, right, bottom)
    }
}
