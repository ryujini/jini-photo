package com.ryujini.jiniphoto.mask

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/**
 * 화면에서 칠한 획을 사진 픽셀 좌표의 "지울 곳" 표시(true)로 바꿉니다.
 * 온디바이스 지우개가 주변 색으로 메울 영역을 정하는 데 씁니다.
 */
object MaskBitmap {

    fun binaryMask(
        imageWidth: Int,
        imageHeight: Int,
        strokes: List<MaskStroke>,
        fit: FitCenter
    ): BooleanArray {
        val mask = BooleanArray(imageWidth * imageHeight)
        val drawn = strokes.filter { it.points.isNotEmpty() }
        if (drawn.isEmpty() || imageWidth <= 0 || imageHeight <= 0) return mask

        val bitmap = Bitmap.createBitmap(imageWidth, imageHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = 0xFFFFFFFF.toInt()
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFFFFFFFF.toInt()
        }
        val path = Path()

        drawn.forEach { stroke ->
            val radius = MaskGeometry.brushRadiusInImage(stroke.radius, fit)
            val points = stroke.points.map { fit.viewToImage(it) }
            if (points.size == 1) {
                canvas.drawCircle(points[0].x, points[0].y, radius, dotPaint)
            } else {
                path.reset()
                path.moveTo(points[0].x, points[0].y)
                for (i in 1 until points.size) path.lineTo(points[i].x, points[i].y)
                strokePaint.strokeWidth = (radius * 2f).coerceAtLeast(1f)
                canvas.drawPath(path, strokePaint)
            }
        }

        val pixels = IntArray(imageWidth * imageHeight)
        bitmap.getPixels(pixels, 0, imageWidth, 0, 0, imageWidth, imageHeight)
        bitmap.recycle()
        for (i in pixels.indices) {
            mask[i] = ((pixels[i] ushr 24) and 0xFF) > 0
        }
        return mask
    }

    /** 마스크를 조금 넓혀 지운 자리의 테두리가 남지 않게 합니다. */
    fun dilate(mask: BooleanArray, width: Int, height: Int, radius: Int = 1): BooleanArray {
        if (radius <= 0) return mask
        val out = mask.copyOf()
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                if (!mask[index]) continue
                for (dy in -radius..radius) {
                    val sy = y + dy
                    if (sy < 0 || sy >= height) continue
                    for (dx in -radius..radius) {
                        val sx = x + dx
                        if (sx < 0 || sx >= width) continue
                        out[sy * width + sx] = true
                    }
                }
            }
        }
        return out
    }
}
