package com.ryujini.jiniphoto.retouch

import com.ryujini.jiniphoto.engine.util.SoftMask
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 468점 얼굴 메시로 '피부 마스크'를 만듭니다. (순수 계산 · 단위 테스트 대상)
 *
 * - 얼굴 테두리(face oval) 안쪽을 피부로 봅니다. 머리카락에 걸치지 않게 2% 안으로 줄입니다.
 * - 눈 · 눈썹 · 입술 · 콧구멍은 0 으로 빼서 또렷하게 남깁니다.
 * - 테두리는 [RetouchSettings.maskFeatherRatio] 만큼 흐려 보정 경계가 보이지 않게 합니다.
 */
object MeshSkinMask {

    /** 얼굴 테두리를 중심 쪽으로 줄이는 비율. */
    private const val OVAL_INSET = 0.02f

    fun build(
        width: Int,
        height: Int,
        faces: List<FaceMesh>,
        featherRatio: Float
    ): FloatArray {
        val mask = FloatArray(width * height)
        if (width <= 0 || height <= 0 || faces.isEmpty()) return mask

        for (face in faces) {
            val oval = insetPolygon(face.oval, OVAL_INSET)
            if (oval.size < 3) continue
            fillPolygon(mask, width, height, oval, 1f)

            val holes = ArrayList<List<Pt>>(8)
            holes.add(face.polygon(FaceLandmarks.LEFT_EYE))
            holes.add(face.polygon(FaceLandmarks.RIGHT_EYE))
            holes.add(face.polygon(FaceLandmarks.LEFT_BROW))
            holes.add(face.polygon(FaceLandmarks.RIGHT_BROW))
            holes.add(face.polygon(FaceLandmarks.LIPS_OUTER))
            holes.add(face.polygon(FaceLandmarks.NOSTRILS))
            for (hole in holes) {
                if (hole.size >= 3) fillPolygon(mask, width, height, hole, 0f)
            }
        }

        val radius = (minOf(width, height) * featherRatio).roundToInt().coerceIn(1, 64)
        return SoftMask.blur(mask, width, height, radius)
    }

    /** 다각형 안쪽을 [value] 로 채웁니다. value 가 0 이면 구멍을 뚫습니다. */
    fun fillPolygon(
        target: FloatArray,
        width: Int,
        height: Int,
        points: List<Pt>,
        value: Float
    ) {
        if (points.size < 3 || width <= 0 || height <= 0) return
        val minY = points.minOf { it.y }.toInt().coerceIn(0, height - 1)
        val maxY = points.maxOf { it.y }.toInt().coerceIn(0, height - 1)
        val crossings = FloatArray(points.size)
        for (y in minY..maxY) {
            val scanY = y + 0.5f
            var count = 0
            var previous = points.size - 1
            for (i in points.indices) {
                val yi = points[i].y
                val yj = points[previous].y
                if ((yi > scanY) != (yj > scanY)) {
                    crossings[count++] = points[i].x +
                        (scanY - yi) * (points[previous].x - points[i].x) / (yj - yi)
                }
                previous = i
            }
            if (count < 2) continue
            java.util.Arrays.sort(crossings, 0, count)
            var index = 0
            val row = y * width
            while (index + 1 < count) {
                val from = ceil(crossings[index] - 0.5f).toInt().coerceIn(0, width - 1)
                val to = floor(crossings[index + 1] - 0.5f).toInt().coerceIn(0, width - 1)
                for (x in from..to) {
                    target[row + x] = if (value <= 0f) 0f else maxOf(target[row + x], value)
                }
                index += 2
            }
        }
    }

    /** 다각형을 중심 쪽으로 [ratio] 만큼 줄입니다. */
    fun insetPolygon(points: List<Pt>, ratio: Float): List<Pt> {
        if (points.size < 3 || ratio <= 0f) return points
        val cx = points.map { it.x.toDouble() }.average().toFloat()
        val cy = points.map { it.y.toDouble() }.average().toFloat()
        val k = (1f - ratio).coerceIn(0.5f, 1f)
        return points.map { Pt(cx + (it.x - cx) * k, cy + (it.y - cy) * k) }
    }
}
