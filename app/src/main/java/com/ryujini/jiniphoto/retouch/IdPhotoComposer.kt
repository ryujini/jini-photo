package com.ryujini.jiniphoto.retouch

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 증명·여권 사진 만들기 — **규격 크롭 + 인물 정렬(회전·가운데) + 배경 정리**.
 * 안드로이드에 기대지 않는 순수 계산(pixels IntArray)이라 단위 테스트로 확인합니다.
 *
 * 1) 두 눈을 잇는 선의 기울기만큼 사진을 돌려 얼굴을 수평으로 맞춥니다.
 * 2) 정수리~턱 길이가 규격 비율([RetouchSettings.idPhotoHeadRatio])이 되도록,
 *    정수리를 위 여백([RetouchSettings.idPhotoTopMargin])에 두고 얼굴을 가로 가운데에 놓아 자릅니다.
 * 3) 인물 분할 마스크(고퀄리티에서만 나옴)로 배경을 밝은 단색에 가깝게 정리합니다.
 *    마스크가 없으면 배경은 건드리지 않고, 크롭·정렬만 합니다.
 */
object IdPhotoComposer {

    /** 이마 점(10)에서 정수리까지를 이마~턱 길이의 몇 배로 볼지. */
    private const val CROWN_RATIO = 1.28f

    /** 정리했을 때의 배경색(거의 흰색). */
    const val BACKGROUND_COLOR = 0xFFF7F6F3.toInt()

    /** 너무 큰 결과로 메모리가 터지지 않게 두는 상한. */
    const val MAX_DIM = 2600

    /** 회전은 이 정도까지만 (고개를 크게 기울인 사진은 규격 사진이 아닙니다). */
    private const val MAX_ROLL_RAD = 0.26f

    data class Result(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        /** 실제로 규격 크롭을 했는지 */
        val cropped: Boolean
    )

    fun compose(
        pixels: IntArray,
        width: Int,
        height: Int,
        faces: List<FaceMesh>,
        settings: RetouchSettings,
        personMask: FloatArray? = null
    ): Result {
        if (!settings.idPhoto) return Result(pixels, width, height, false)
        if (width <= 0 || height <= 0 || pixels.size < width * height) {
            return Result(pixels, width, height, false)
        }
        val mesh = faces.firstOrNull { it.isUsable(24f) } ?: return Result(pixels, width, height, false)
        val chin = mesh.chin ?: return Result(pixels, width, height, false)
        val faceHeight = mesh.height
        if (faceHeight < 12f) return Result(pixels, width, height, false)

        val headRatio = settings.idPhotoHeadRatio.coerceIn(0.45f, 0.9f)
        val topMargin = settings.idPhotoTopMargin.coerceIn(0f, 0.3f)
        val crownY = chin.y - faceHeight * CROWN_RATIO
        val headHeight = chin.y - crownY
        if (headHeight < 16f) return Result(pixels, width, height, false)

        val targetHeight = (headHeight / headRatio).roundToInt().coerceIn(64, MAX_DIM)
        val targetWidth = (targetHeight * settings.idPhotoAspect)
            .roundToInt()
            .coerceIn(48, MAX_DIM)

        val anchor = eyeCenter(mesh) ?: mesh.center
        val roll = rollAngle(mesh)
        val cosA = cos(roll)
        val sinA = sin(roll)

        val anchorX = (targetWidth - 1) / 2f
        val anchorY = topMargin * targetHeight
        val out = IntArray(targetWidth * targetHeight)

        val backgroundStrength = settings.idPhotoBackground.coerceIn(0f, 1f)
        val maskUsable = personMask != null &&
            personMask.size >= width * height &&
            backgroundStrength > 0.01f

        for (y in 0 until targetHeight) {
            val dy = y + 0.5f - anchorY
            val row = y * targetWidth
            for (x in 0 until targetWidth) {
                val dx = x + 0.5f - anchorX
                val sx = anchor.x + dx * cosA - dy * sinA
                val sy = crownY + dx * sinA + dy * cosA
                if (sx < 0f || sy < 0f || sx > width - 1f || sy > height - 1f) {
                    out[row + x] = BACKGROUND_COLOR
                    continue
                }
                var color = sample(pixels, width, height, sx, sy)
                if (maskUsable) {
                    val person = sampleMask(personMask!!, width, height, sx, sy)
                    // 인물일 확률이 낮을수록 배경으로 보고 밝게 바꿉니다.
                    val backgroundWeight = ((0.62f - person) / 0.62f).coerceIn(0f, 1f)
                    val mix = QuinticFalloff.smoothStep(backgroundWeight * backgroundStrength)
                    if (mix > 0.002f) color = blend(color, BACKGROUND_COLOR, mix)
                }
                out[row + x] = color
            }
        }
        return Result(out, targetWidth, targetHeight, true)
    }

    /** 두 눈(33 · 263) 가운데 점. */
    fun eyeCenter(mesh: FaceMesh): Pt? {
        val left = mesh.at(33) ?: return null
        val right = mesh.at(263) ?: return null
        return Pt((left.x + right.x) / 2f, (left.y + right.y) / 2f)
    }

    /** 두 눈을 잇는 선의 기울기(라디안). 양수면 오른쪽 눈이 아래로 기울어진 사진입니다. */
    fun rollAngle(mesh: FaceMesh): Float {
        val left = mesh.at(33) ?: return 0f
        val right = mesh.at(263) ?: return 0f
        val dx = right.x - left.x
        val dy = right.y - left.y
        if (dx == 0f && dy == 0f) return 0f
        return atan2(dy, dx).coerceIn(-MAX_ROLL_RAD, MAX_ROLL_RAD)
    }

    /** 양선형 표본화(사진 안쪽 좌표만 들어옵니다). */
    fun sample(pixels: IntArray, width: Int, height: Int, x: Float, y: Float): Int {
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

    private fun sampleMask(mask: FloatArray, width: Int, height: Int, x: Float, y: Float): Float {
        val sx = x.coerceIn(0f, width - 1.001f)
        val sy = y.coerceIn(0f, height - 1.001f)
        val x0 = sx.toInt()
        val y0 = sy.toInt()
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val y1 = (y0 + 1).coerceAtMost(height - 1)
        val fx = sx - x0
        val fy = sy - y0
        val top = mask[y0 * width + x0] + (mask[y0 * width + x1] - mask[y0 * width + x0]) * fx
        val bottom = mask[y1 * width + x0] + (mask[y1 * width + x1] - mask[y1 * width + x0]) * fx
        return top + (bottom - top) * fy
    }

    private fun blend(from: Int, to: Int, mix: Float): Int {
        val k = mix.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * k).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}
