package com.ryujini.jiniphoto.retouch

import kotlin.math.abs
import kotlin.math.max

/**
 * 포즈(Pose Landmarker) + 인물 분할 마스크로 '몸매 슬림' 이동량을 만듭니다.
 *
 * 어깨부터 무릎까지 줄마다 인물 실루엣의 왼쪽·오른쪽 끝을 찾아, 그 가장자리만
 * 안쪽으로 당깁니다. 실루엣 안쪽 깊은 곳과 배경은 건드리지 않아 주변이 휘지 않습니다.
 */
object BodySlim {

    const val LEFT_SHOULDER = 11
    const val RIGHT_SHOULDER = 12
    const val LEFT_HIP = 23
    const val RIGHT_HIP = 24
    const val LEFT_KNEE = 25
    const val RIGHT_KNEE = 26

    /** 실루엣으로 인정하는 인물 확률. */
    private const val PERSON_THRESHOLD = 0.5f

    fun controls(
        personMask: FloatArray,
        width: Int,
        height: Int,
        pose: List<Pt?>,
        strength: Float
    ): List<WarpControl> {
        if (strength <= 0f || width <= 0 || height <= 0) return emptyList()
        if (personMask.size < width * height) return emptyList()

        fun poseAt(index: Int): Pt? = pose.getOrNull(index)

        val shoulderTop = listOfNotNull(poseAt(LEFT_SHOULDER), poseAt(RIGHT_SHOULDER))
            .minOfOrNull { it.y } ?: return emptyList()
        val hipBottom = listOfNotNull(poseAt(LEFT_HIP), poseAt(RIGHT_HIP)).maxOfOrNull { it.y }
            ?: (shoulderTop + height * 0.2f)
        val kneeBottom = listOfNotNull(poseAt(LEFT_KNEE), poseAt(RIGHT_KNEE)).maxOfOrNull { it.y }
            ?: (hipBottom + (hipBottom - shoulderTop) * 1.1f)

        val top = shoulderTop.coerceIn(2f, height - 3f)
        val bottom = kneeBottom.coerceIn(top + 8f, height - 1f)
        if (bottom - top < 16f) return emptyList()

        val controls = ArrayList<WarpControl>(320)
        val step = max(2f, height / 180f)
        var y = top
        while (y <= bottom) {
            val row = y.toInt().coerceIn(0, height - 1)
            val base = row * width
            var left = -1
            for (x in 0 until width) {
                if (personMask[base + x] >= PERSON_THRESHOLD) {
                    left = x
                    break
                }
            }
            if (left >= 0) {
                var right = -1
                for (x in width - 1 downTo left) {
                    if (personMask[base + x] >= PERSON_THRESHOLD) {
                        right = x
                        break
                    }
                }
                if (right > left + 8) {
                    val halfWidth = (right - left) / 2f
                    val taper = verticalTaper(y, top, bottom)
                    if (taper > 0.01f) {
                        val move = strength * halfWidth * taper
                        val radius = (halfWidth * 0.55f).coerceIn(6f, width * 0.35f)
                        controls.add(WarpControl(left + 1f, y, move, 0f, radius))
                        controls.add(WarpControl(right - 1f, y, -move, 0f, radius))
                    }
                }
            }
            y += step
        }
        return controls
    }

    /** 어깨·무릎 끝에서는 힘을 0 으로 줄여 몸이 잘린 듯 휘지 않게 합니다. */
    private fun verticalTaper(y: Float, top: Float, bottom: Float): Float {
        val t = ((y - top) / (bottom - top)).coerceIn(0f, 1f)
        val enter = QuinticFalloff.smoothStep(t / 0.18f)
        val exit = QuinticFalloff.smoothStep((1f - t) / 0.15f)
        return minOf(enter, exit, 1f).coerceIn(0f, 1f)
    }

    /** 인물 마스크가 한 줄에서 차지하는 폭(테스트·안내용). */
    fun silhouetteWidth(personMask: FloatArray, width: Int, row: Int): Int {
        val base = row * width
        var left = -1
        var right = -1
        for (x in 0 until width) {
            if (personMask[base + x] >= PERSON_THRESHOLD) {
                left = x
                break
            }
        }
        if (left >= 0) {
            for (x in width - 1 downTo left) {
                if (personMask[base + x] >= PERSON_THRESHOLD) {
                    right = x
                    break
                }
            }
        }
        return if (right > left) right - left else 0
    }

    /** 마스크가 비어 있는지. */
    fun isEmpty(personMask: FloatArray): Boolean = personMask.none { abs(it) > 0.01f }
}
