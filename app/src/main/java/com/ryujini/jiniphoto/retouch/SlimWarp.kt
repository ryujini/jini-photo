package com.ryujini.jiniphoto.retouch

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 포즈 관절로 찾은 '팔 · 허리 · 허벅지' 선을 따라 몸을 살짝 슬림하게 휘게 만듭니다.
 * (순수 계산 · 단위 테스트 대상)
 *
 * 원본을 늘이고 줄이는 대신, **결과 화면의 각 점이 원본 어디를 볼지**를 계산해(역방향 매핑)
 * 구멍이나 겹침 없이 자연스럽게 만듭니다.
 *
 * @param from 곡선 시작(아래쪽 관절)
 * @param to 곡선 끝(위쪽 관절)
 * @param radius 이 거리 안쪽 픽셀을 옮깁니다
 * @param amount 몸 폭의 몇 %를 줄일지 (요구사항: 5~8%)
 * @param bodyHalfWidth 그 부위 몸의 반폭(px) — 이동 거리 = amount × bodyHalfWidth
 */
data class SlimCurve(
    val from: Pt,
    val to: Pt,
    val radius: Float,
    val amount: Float,
    val bodyHalfWidth: Float
)

object SlimWarp {

    /** ML Kit PoseLandmark 번호. */
    const val LEFT_SHOULDER = 11
    const val RIGHT_SHOULDER = 12
    const val LEFT_ELBOW = 13
    const val RIGHT_ELBOW = 14
    const val LEFT_WRIST = 15
    const val RIGHT_WRIST = 16
    const val LEFT_HIP = 23
    const val RIGHT_HIP = 24
    const val LEFT_KNEE = 25
    const val RIGHT_KNEE = 26

    /** 요구사항: 어색하지 않은 5~8% 범위. */
    const val MIN_AMOUNT = 0.05f
    const val MAX_AMOUNT = 0.08f

    /** 이동 영역은 몸 반폭의 이 배수까지 봅니다(둘레 배경을 조금 끌어당겨 구멍을 막습니다). */
    private const val RADIUS_FACTOR = 1.8f

    /** 이 비율까지는 같은 크기로 옮기고, 그 밖은 부드럽게 0 으로 줄입니다. */
    private const val PLATEAU = 0.8f

    fun clampAmount(amount: Float): Float = amount.coerceIn(MIN_AMOUNT, MAX_AMOUNT)

    /**
     * 관절 좌표에서 슬림 곡선을 만듭니다.
     * 어깨·골반이 없으면(포즈를 못 찾으면) 빈 목록 — 보정하지 않습니다.
     */
    fun fromPose(width: Int, height: Int, pose: List<Pt?>, amount: Float = 0.07f): List<SlimCurve> {
        fun at(index: Int): Pt? = pose.getOrNull(index)
        val leftShoulder = at(LEFT_SHOULDER) ?: return emptyList()
        val rightShoulder = at(RIGHT_SHOULDER) ?: return emptyList()
        val leftHip = at(LEFT_HIP) ?: return emptyList()
        val rightHip = at(RIGHT_HIP) ?: return emptyList()

        val shoulderWidth = distance(leftShoulder, rightShoulder)
        val hipWidth = distance(leftHip, rightHip)
        if (shoulderWidth < 4f || hipWidth < 4f) return emptyList()

        val asked = clampAmount(amount)
        val curves = ArrayList<SlimCurve>(7)

        fun limb(from: Pt, to: Pt, halfWidth: Float, ratio: Float) {
            if (distance(from, to) < 2f || halfWidth < 1.5f) return
            curves.add(
                SlimCurve(
                    from = from,
                    to = to,
                    radius = halfWidth * RADIUS_FACTOR,
                    amount = clampAmount(asked * ratio),
                    bodyHalfWidth = halfWidth
                )
            )
        }

        // 팔: 어깨 → 팔꿈치 → 손목
        val armHalf = shoulderWidth * 0.16f
        val leftElbow = at(LEFT_ELBOW)
        val rightElbow = at(RIGHT_ELBOW)
        leftElbow?.let { limb(leftShoulder, it, armHalf, 0.9f) }
        leftElbow?.let { elbow -> at(LEFT_WRIST)?.let { limb(elbow, it, armHalf, 0.85f) } }
        rightElbow?.let { limb(rightShoulder, it, armHalf, 0.9f) }
        rightElbow?.let { elbow -> at(RIGHT_WRIST)?.let { limb(elbow, it, armHalf, 0.85f) } }

        // 허리: 골반 가운데 → 어깨 가운데
        val hipMid = Pt((leftHip.x + rightHip.x) / 2f, (leftHip.y + rightHip.y) / 2f)
        val shoulderMid = Pt(
            (leftShoulder.x + rightShoulder.x) / 2f,
            (leftShoulder.y + rightShoulder.y) / 2f
        )
        limb(hipMid, shoulderMid, hipWidth * 0.55f, 1f)

        // 허벅지: 골반 → 무릎
        val thighHalf = hipWidth * 0.32f
        at(LEFT_KNEE)?.let { limb(leftHip, it, thighHalf, 0.9f) }
        at(RIGHT_KNEE)?.let { limb(rightHip, it, thighHalf, 0.9f) }

        return curves
    }

    /**
     * 슬림 워핑 적용. 결과 픽셀 배열을 새로 돌려줍니다.
     * @param curves 보통 [fromPose] 결과. 비어 있으면 원본 그대로입니다.
     */
    fun apply(pixels: IntArray, width: Int, height: Int, curves: List<SlimCurve>): IntArray {
        if (curves.isEmpty() || width <= 0 || height <= 0) return pixels.copyOf()

        val axis = bodyAxis(height, curves)
        val shift = FloatArray(width * height)

        for (curve in curves) {
            val dx = curve.to.x - curve.from.x
            val dy = curve.to.y - curve.from.y
            val lengthSquared = dx * dx + dy * dy
            if (lengthSquared < 1f) continue
            val radius = curve.radius
            if (radius < 1f) continue
            val amount = clampAmount(curve.amount)
            val movePx = amount * curve.bodyHalfWidth
            if (movePx < 0.05f) continue
            val plateau = radius * PLATEAU

            val left = (minOf(curve.from.x, curve.to.x) - radius).toInt().coerceAtLeast(0)
            val right = (maxOf(curve.from.x, curve.to.x) + radius).toInt().coerceAtMost(width - 1)
            val top = (minOf(curve.from.y, curve.to.y) - radius).toInt().coerceAtLeast(0)
            val bottom = (maxOf(curve.from.y, curve.to.y) + radius).toInt().coerceAtMost(height - 1)

            for (y in top..bottom) {
                val axisX = axis[y]
                for (x in left..right) {
                    val px = x + 0.5f
                    val py = y + 0.5f
                    val t = ((px - curve.from.x) * dx + (py - curve.from.y) * dy) / lengthSquared
                    if (t < 0f || t > 1f) continue
                    val projX = curve.from.x + dx * t
                    val projY = curve.from.y + dy * t
                    val distance = distance(Pt(px, py), Pt(projX, projY))
                    if (distance > radius) continue

                    // 길이 방향으로는 양 끝에서 부드럽게 사라집니다.
                    val along = sin(Math.PI * t).toFloat()
                    // 옆 방향으로는 PLATEAU 까지 같은 크기로 옮기고 그 밖은 부드럽게 0 으로.
                    val across = if (distance <= plateau) {
                        1f
                    } else {
                        cos((Math.PI / 2) * ((distance - plateau) / (radius - plateau))).toFloat()
                    }
                    val direction = if (px < axisX) 1f else -1f
                    shift[y * width + x] += direction * movePx * along * across
                }
            }
        }

        val limit = minOf(width, height) * 0.08f
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                val dx = shift[index].coerceIn(-limit, limit)
                if (abs(dx) < 0.01f) {
                    out[index] = pixels[index]
                } else {
                    out[index] = sample(pixels, width, height, x - dx, y.toFloat())
                }
            }
        }
        return out
    }

    /** 몸의 중심 세로선(골반 가운데 ~ 어깨 가운데를 잇는 선). */
    private fun bodyAxis(height: Int, curves: List<SlimCurve>): FloatArray {
        val axis = FloatArray(height)
        val main = curves.maxByOrNull { distance(it.from, it.to) } ?: return axis
        val top = main.to
        val bottom = main.from
        val span = (bottom.y - top.y)
        for (y in 0 until height) {
            axis[y] = if (abs(span) < 1f) {
                (top.x + bottom.x) / 2f
            } else {
                val t = ((y - top.y) / span).coerceIn(0f, 1f)
                top.x + (bottom.x - top.x) * t
            }
        }
        return axis
    }

    private fun sample(pixels: IntArray, width: Int, height: Int, x: Float, y: Float): Int {
        val sx = x.coerceIn(0f, width - 1.001f)
        val sy = y.coerceIn(0f, height - 1.001f)
        val x0 = sx.toInt()
        val y0 = sy.toInt()
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val y1 = (y0 + 1).coerceAtMost(height - 1)
        val fx = sx - x0
        val fy = sy - y0
        val p00 = pixels[y0 * width + x0]
        val p10 = pixels[y0 * width + x1]
        val p01 = pixels[y1 * width + x0]
        val p11 = pixels[y1 * width + x1]
        fun channel(shift: Int): Int {
            val c00 = (p00 shr shift) and 0xFF
            val c10 = (p10 shr shift) and 0xFF
            val c01 = (p01 shr shift) and 0xFF
            val c11 = (p11 shr shift) and 0xFF
            val upper = c00 + (c10 - c00) * fx
            val lower = c01 + (c11 - c01) * fx
            return (upper + (lower - upper) * fy).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun distance(a: Pt, b: Pt): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }
}
