package com.ryujini.jiniphoto.retouch

import com.ryujini.jiniphoto.engine.util.SoftMask

/** 사진 픽셀 좌표의 한 점. */
data class Pt(val x: Float, val y: Float)

/**
 * 얼굴 하나의 윤곽(ML Kit FaceContour 에서 옮겨 담는 값).
 * 눈·입·눈썹은 '또렷하게 남길 곳' 이라 피부 보정에서 빼야 합니다.
 */
data class FaceShape(
    val oval: List<Pt>,
    val eyes: List<List<Pt>> = emptyList(),
    val brows: List<List<Pt>> = emptyList(),
    val lips: List<List<Pt>> = emptyList()
)

/**
 * 얼굴 영역만 골라 '피부 마스크' 를 만듭니다. (순수 계산 · 단위 테스트 대상)
 *
 * - 얼굴 윤곽(oval) 안쪽을 피부로 봅니다.
 * - 눈·눈썹·입은 빼서 또렷하게 남깁니다.
 * - 둘레는 흐리게(페더링) 해서 보정 경계가 보이지 않게 합니다.
 */
object SkinMask {

    fun build(
        width: Int,
        height: Int,
        faces: List<FaceShape>,
        feather: Int = 3,
        featureDilate: Int = 2,
        ovalInsetRatio: Float = 0.03f
    ): FloatArray {
        val mask = FloatArray(width * height)
        if (width <= 0 || height <= 0) return mask

        for (face in faces) {
            if (face.oval.size < 3) continue
            val oval = inset(face.oval, ovalInsetRatio * minOf(width, height))
            fill(mask, width, height, oval, 1f)

            val features = ArrayList<BooleanArray>(8)
            (face.eyes + face.brows + face.lips).forEach { points ->
                if (points.size < 3) return@forEach
                val feature = BooleanArray(width * height)
                fillFeature(feature, width, height, points)
                features.add(SoftMask.dilate(feature, width, height, featureDilate))
            }
            // featureDilate 로 조금 넓힌 뒤, 겹치는 곳은 0 으로.
            for (feature in features) {
                for (i in mask.indices) {
                    if (feature[i]) mask[i] = 0f
                }
            }
        }
        return SoftMask.blur(mask, width, height, feather)
    }

    /** 다각형 안쪽을 0~1 값으로 채웁니다(짝수-홀수 규칙). */
    fun fill(target: FloatArray, width: Int, height: Int, points: List<Pt>, value: Float) {
        val (left, top, right, bottom) = bounds(points)
        val x0 = left.coerceIn(0, width - 1)
        val y0 = top.coerceIn(0, height - 1)
        val x1 = right.coerceIn(0, width - 1)
        val y1 = bottom.coerceIn(0, height - 1)
        for (y in y0..y1) {
            for (x in x0..x1) {
                if (contains(points, x + 0.5f, y + 0.5f)) {
                    target[y * width + x] = maxOf(target[y * width + x], value)
                }
            }
        }
    }

    fun contains(points: List<Pt>, x: Float, y: Float): Boolean {
        if (points.size < 3) return false
        var inside = false
        var j = points.size - 1
        for (i in points.indices) {
            val xi = points[i].x
            val yi = points[i].y
            val xj = points[j].x
            val yj = points[j].y
            val crosses = ((yi > y) != (yj > y)) &&
                (x < (xj - xi) * (y - yi) / ((yj - yi).takeIf { it != 0f } ?: 1e-6f) + xi)
            if (crosses) inside = !inside
            j = i
        }
        return inside
    }

    private fun fillFeature(target: BooleanArray, width: Int, height: Int, points: List<Pt>) {
        val buffer = FloatArray(width * height)
        fill(buffer, width, height, points, 1f)
        for (i in buffer.indices) if (buffer[i] > 0.5f) target[i] = true
    }

    private fun bounds(points: List<Pt>): IntArray {
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = Int.MIN_VALUE
        var bottom = Int.MIN_VALUE
        for (p in points) {
            left = minOf(left, p.x.toInt())
            top = minOf(top, p.y.toInt())
            right = maxOf(right, p.x.toInt() + 1)
            bottom = maxOf(bottom, p.y.toInt() + 1)
        }
        return intArrayOf(left, top, right, bottom)
    }

    /** 얼굴 윤곽을 중심 쪽으로 조금 줄여, 머리카락 경계를 건드리지 않게 합니다. */
    private fun inset(points: List<Pt>, amount: Float): List<Pt> {
        if (amount <= 0f) return points
        val cx = (points.map { it.x.toDouble() }.average()).toFloat()
        val cy = (points.map { it.y.toDouble() }.average()).toFloat()
        return points.map { p ->
            val dx = p.x - cx
            val dy = p.y - cy
            val length = kotlin.math.sqrt(dx * dx + dy * dy).takeIf { it > 0.001f } ?: return@map p
            val k = ((length - amount) / length).coerceIn(0.6f, 1f)
            Pt(cx + dx * k, cy + dy * k)
        }
    }
}
