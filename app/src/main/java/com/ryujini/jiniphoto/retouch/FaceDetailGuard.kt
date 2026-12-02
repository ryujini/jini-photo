package com.ryujini.jiniphoto.retouch

import com.ryujini.jiniphoto.engine.util.SoftMask
import kotlin.math.abs

/**
 * 얼굴에서 '움직이면 안 되는' 핵심(눈·눈썹·코·입)을 지키는 계산. (순수 계산)
 *
 * 기존 문제: 턱선·광대 이동점의 힘이 얼굴 폭의 40% 넘는 반경으로 번져 얼굴 한가운데까지
 * 조금씩 움직였고, 그 부분이 다시 표본화(보간)되면서 눈·입 주변이 뿌옇게 흐려졌습니다.
 *
 * 해결:
 *  1) [protectMask] 로 핵심 영역을 0~1 마스크로 잡고,
 *     [MeshWarp.buildField] 가 그 영역의 이동량을 거의 0 으로 줄입니다(자리 이동 없음).
 *  2) [restoreDetail] 로 워핑 후 사진에 원본의 고주파(눈썹·속눈썹·입술 결)를 되살립니다.
 *     이동량이 큰 곳(최대 6%)에서는 어긋남이 생기지 않도록 되살리지 않습니다.
 */
object FaceDetailGuard {

    /** 이동량이 이보다 크면 고주파를 되살리지 않습니다(픽셀). */
    private const val DETAIL_SHIFT_LIMIT = 2.2f

    /** 얼굴 테두리 안쪽 전체에 주는 약한 보호(0~1). */
    private const val FACE_SOFT_PROTECT = 0.35f

    /**
     * 얼굴 핵심 영역 보호 마스크(0~1).
     * 눈·눈썹·입술·콧구멍은 1.0, 얼굴 안쪽은 0.35 로 두고 테두리를 부드럽게 폅니다.
     */
    fun protectMask(width: Int, height: Int, faces: List<FaceMesh>): FloatArray {
        val mask = FloatArray(width * height)
        if (width <= 0 || height <= 0) return mask
        for (face in faces) {
            if (!face.isUsable()) continue
            val oval = face.oval
            if (oval.size >= 3) {
                // 얼굴 안쪽에 약한 보호를 깔아 둡니다(살짝만 되살림).
                MeshSkinMask.fillPolygon(mask, width, height, oval, FACE_SOFT_PROTECT)
            }
            val polygons = listOf(
                face.polygon(FaceLandmarks.LEFT_EYE),
                face.polygon(FaceLandmarks.RIGHT_EYE),
                face.polygon(FaceLandmarks.LEFT_BROW),
                face.polygon(FaceLandmarks.RIGHT_BROW),
                face.polygon(FaceLandmarks.LIPS_OUTER),
                face.polygon(FaceLandmarks.NOSTRILS)
            )
            for (polygon in polygons) {
                if (polygon.size < 3) continue
                MeshSkinMask.fillPolygon(mask, width, height, polygon, 1f)
            }
            // 콧대: 두 눈 가운데 ~ 콧구멍까지의 좁은 띠.
            val eyes = eyeCenter(face)
            val nostrils = face.polygon(FaceLandmarks.NOSTRILS)
            if (eyes != null && nostrils.size >= 2) {
                val bottom = nostrils.maxOf { it.y }
                val half = (face.width * 0.09f).coerceAtLeast(2f)
                val strip = listOf(
                    Pt(eyes.x - half, eyes.y),
                    Pt(eyes.x + half, eyes.y),
                    Pt(eyes.x + half, bottom),
                    Pt(eyes.x - half, bottom)
                )
                MeshSkinMask.fillPolygon(mask, width, height, strip, 1f)
            }
        }
        val radius = (minOf(width, height) * 0.012f).toInt().coerceIn(1, 24)
        return SoftMask.blur(mask, width, height, radius)
    }

    private fun eyeCenter(face: FaceMesh): Pt? {
        val left = face.at(33) ?: return null
        val right = face.at(263) ?: return null
        return Pt((left.x + right.x) / 2f, (left.y + right.y) / 2f)
    }

    /**
     * 워핑으로 흐려진 사진에 원본의 고주파를 되살립니다.
     *
     * 새 값 = 워핑 결과 + (원본 - 원본을 살짝 흐린 값) × 보호마스크 × (이동이 작을수록 1)
     */
    fun restoreDetail(
        warped: IntArray,
        original: IntArray,
        width: Int,
        height: Int,
        mask: FloatArray,
        field: DisplacementField
    ): IntArray {
        if (warped.size != original.size || mask.size < width * height) return warped
        val blurred = blur3(original, width, height)
        val out = warped.copyOf()
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val index = row + x
                val protect = mask[index]
                if (protect <= 0.02f) continue
                val shift = kotlin.math.hypot(field.dxAt(x + 0.5f, y + 0.5f), field.dyAt(x + 0.5f, y + 0.5f))
                if (shift > DETAIL_SHIFT_LIMIT) continue
                val weight = protect * (1f - shift / DETAIL_SHIFT_LIMIT)
                if (weight <= 0.01f) continue
                val source = original[index]
                val low = blurred[index]
                out[index] = addDetail(warped[index], source, low, weight)
            }
        }
        return out
    }

    private fun addDetail(base: Int, source: Int, low: Int, weight: Float): Int {
        fun channel(shift: Int): Int {
            val detail = ((source shr shift) and 0xFF) - ((low shr shift) and 0xFF)
            val value = ((base shr shift) and 0xFF) + detail * weight
            return value.toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** 3×3 평균으로 '저주파'를 만듭니다. */
    fun blur3(pixels: IntArray, width: Int, height: Int): IntArray {
        if (width <= 0 || height <= 0) return pixels.copyOf()
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var r = 0
                var g = 0
                var b = 0
                var count = 0
                for (dy in -1..1) {
                    val sy = (y + dy).coerceIn(0, height - 1)
                    for (dx in -1..1) {
                        val sx = (x + dx).coerceIn(0, width - 1)
                        val color = pixels[sy * width + sx]
                        r += (color shr 16) and 0xFF
                        g += (color shr 8) and 0xFF
                        b += color and 0xFF
                        count++
                    }
                }
                out[row + x] = (0xFF shl 24) or
                    ((r / count) shl 16) or
                    ((g / count) shl 8) or
                    (b / count)
            }
        }
        return out
    }

    /** 보호 마스크가 얼굴 핵심을 제대로 덮고 있는지(테스트·안내용). */
    fun averageProtection(mask: FloatArray): Float {
        if (mask.isEmpty()) return 0f
        var sum = 0f
        for (value in mask) sum += value
        return sum / mask.size
    }

    /** 보호 마스크의 최댓값(테스트용). */
    fun maxProtection(mask: FloatArray): Float = mask.maxOrNull() ?: 0f

    /** 마스크가 비어 있는지. */
    fun isEmpty(mask: FloatArray): Boolean = mask.all { abs(it) < 0.001f }
}
