package com.ryujini.jiniphoto.mask

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.ryujini.jiniphoto.ai.PromptTemplates

/**
 * 사용자가 칠한 자국을 사진 위에 반투명 마젠타색으로 구워(합성해) Gemini 에 보낼 사본을 만듭니다.
 * 모델은 "마젠타로 표시된 부분을 지워 달라"는 프롬프트와 함께 이 사본을 받습니다.
 */
object MaskCompositor {

    const val HIGHLIGHT_COLOR = 0x99FF2D95.toInt() // 알파 0x99, 마젠타

    fun annotate(
        source: Bitmap,
        strokes: List<MaskStroke>,
        fit: FitCenter,
        color: Int = HIGHLIGHT_COLOR
    ): Bitmap {
        val result = source.copy(Bitmap.Config.ARGB_8888, true) ?: return source
        val canvas = Canvas(result)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
        }

        val path = Path()
        strokes.forEach { stroke ->
            if (stroke.points.isEmpty()) return@forEach
            val radius = MaskGeometry.brushRadiusInImage(stroke.radius, fit)
            val points = stroke.points.map { fit.viewToImage(it) }

            if (points.size == 1) {
                canvas.drawCircle(points[0].x, points[0].y, radius, dotPaint)
            } else {
                path.reset()
                path.moveTo(points[0].x, points[0].y)
                for (i in 1 until points.size) {
                    path.lineTo(points[i].x, points[i].y)
                }
                strokePaint.strokeWidth = (radius * 2f).coerceAtLeast(1f)
                canvas.drawPath(path, strokePaint)
            }
        }

        // 획 좌표는 사진 안으로 잘려 있으므로 사진 밖은 건드리지 않습니다.
        return result
    }

    fun bounds(strokes: List<MaskStroke>, fit: FitCenter): PromptTemplates.NormRect? =
        MaskGeometry.strokesBounds(strokes, fit)
}
