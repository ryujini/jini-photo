package com.ryujini.jiniphoto.retouch

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 한 점을 어디로 얼마나 당길지. (픽셀 단위)
 *
 * @param x,y    기준점
 * @param dx,dy  그 점이 옮겨질 방향·거리(결과 화면 기준)
 * @param radius 이 거리까지 5차 스무스스텝으로 힘이 줄어듭니다
 */
data class WarpControl(
    val x: Float,
    val y: Float,
    val dx: Float,
    val dy: Float,
    val radius: Float
)

/**
 * 격자(mesh) 위에 계산해 둔 이동량.
 *
 * 픽셀마다 격자 값을 양선형으로 보간해 쓰기 때문에, 이웃한 칸 사이가 끊기지 않고
 * 사진이 한 장의 고무판처럼 매끄럽게 휘어집니다. 128/160 같은 격자 크기는
 * 이 '고무판의 해상도' 입니다.
 */
class DisplacementField(
    val width: Int,
    val height: Int,
    val columns: Int,
    val rows: Int,
    private val dxGrid: FloatArray,
    private val dyGrid: FloatArray
) {

    fun dxAt(x: Float, y: Float): Float = sample(dxGrid, x, y)

    fun dyAt(x: Float, y: Float): Float = sample(dyGrid, x, y)

    private fun sample(grid: FloatArray, x: Float, y: Float): Float {
        if (columns <= 0 || rows <= 0) return 0f
        val gx = (x / width * columns).coerceIn(0f, columns - 0.0001f)
        val gy = (y / height * rows).coerceIn(0f, rows - 0.0001f)
        val x0 = gx.toInt()
        val y0 = gy.toInt()
        val x1 = (x0 + 1).coerceAtMost(columns)
        val y1 = (y0 + 1).coerceAtMost(rows)
        val fx = gx - x0
        val fy = gy - y0
        val rowLength = columns + 1
        val topLeft = grid[y0 * rowLength + x0]
        val topRight = grid[y0 * rowLength + x1]
        val bottomLeft = grid[y1 * rowLength + x0]
        val bottomRight = grid[y1 * rowLength + x1]
        val top = topLeft + (topRight - topLeft) * fx
        val bottom = bottomLeft + (bottomRight - bottomLeft) * fx
        return top + (bottom - top) * fy
    }
}

/**
 * 5차 스무스스텝 메시 워핑.
 *
 * 원본을 늘이고 줄이는 대신 **결과 화면의 각 점이 원본 어디를 볼지**(역방향 매핑)를
 * 계산합니다. 구멍이나 겹침이 생기지 않고, 힘은 경계에서 5차 곡선으로 0 이 됩니다.
 */
object MeshWarp {

    /** 너무 큰 이동으로 사진이 찢어지지 않게 두는 상한(짧은 변 대비). */
    private const val MAX_SHIFT_RATIO = 0.06f

    /**
     * 격자 위에 이동량을 쌓습니다.
     *
     * [protection] 이 주어지면 그 자리(얼굴 핵심)의 이동량을 거의 0 으로 줄입니다.
     * 눈·코·입이 움직이지 않으면 다시 표본화되지 않아 선명하게 남습니다.
     */
    fun buildField(
        width: Int,
        height: Int,
        gridSize: Int,
        controls: List<WarpControl>,
        protection: FloatArray? = null
    ): DisplacementField {
        val columns = gridSize.coerceIn(8, 512)
        val rows = (columns.toFloat() * height / width).roundToInt().coerceIn(8, 512)
        val count = (columns + 1) * (rows + 1)
        val dx = FloatArray(count)
        val dy = FloatArray(count)
        val weight = FloatArray(count)
        if (width <= 0 || height <= 0) {
            return DisplacementField(0, 0, columns, rows, dx, dy)
        }
        val stepX = width.toFloat() / columns
        val stepY = height.toFloat() / rows
        val hasProtection = protection != null && protection.size >= width * height

        for (control in controls) {
            if (control.radius < 0.5f) continue
            if (abs(control.dx) < 0.001f && abs(control.dy) < 0.001f) continue
            val left = ((control.x - control.radius) / stepX).toInt().coerceIn(0, columns)
            val right = ((control.x + control.radius) / stepX).toInt().coerceIn(0, columns)
            val top = ((control.y - control.radius) / stepY).toInt().coerceIn(0, rows)
            val bottom = ((control.y + control.radius) / stepY).toInt().coerceIn(0, rows)
            if (left > right || top > bottom) continue
            for (j in top..bottom) {
                val vy = j * stepY
                val rowLength = columns + 1
                for (i in left..right) {
                    val vx = i * stepX
                    val distance = hypot(vx - control.x, vy - control.y)
                    if (distance > control.radius) continue
                    var w = QuinticFalloff.falloff(distance / control.radius)
                    if (w <= 0.0004f) continue
                    if (hasProtection) {
                        val px = vx.toInt().coerceIn(0, width - 1)
                        val py = vy.toInt().coerceIn(0, height - 1)
                        val protect = protection!![py * width + px].coerceIn(0f, 1f)
                        w *= (1f - 0.92f * protect)
                        if (w <= 0.0004f) continue
                    }
                    val index = j * rowLength + i
                    dx[index] += w * control.dx
                    dy[index] += w * control.dy
                    weight[index] += w
                }
            }
        }

        // 여러 기준점이 겹치는 곳은 힘을 평균 내 과하게 당기지 않습니다.
        for (index in dx.indices) {
            val sum = weight[index]
            if (sum > 1f) {
                dx[index] /= sum
                dy[index] /= sum
            }
        }
        return DisplacementField(width, height, columns, rows, dx, dy)
    }

    /**
     * 이동량을 적용해 새 픽셀 배열을 만듭니다.
     *
     * 얼굴 핵심([protection] > 0)은 bicubic 으로 표본화해 가장자리를 덜 무디게 하고,
     * 나머지는 빠른 양선형(bilinear)으로 처리합니다.
     */
    fun apply(
        pixels: IntArray,
        width: Int,
        height: Int,
        field: DisplacementField,
        protection: FloatArray? = null
    ): IntArray {
        if (width <= 0 || height <= 0) return pixels.copyOf()
        val limit = minOf(width, height) * MAX_SHIFT_RATIO
        val hasProtection = protection != null && protection.size >= width * height
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            val py = y + 0.5f
            val row = y * width
            for (x in 0 until width) {
                val px = x + 0.5f
                val dx = field.dxAt(px, py)
                val dy = field.dyAt(px, py)
                if (abs(dx) < 0.01f && abs(dy) < 0.01f) {
                    out[row + x] = pixels[row + x]
                    continue
                }
                val sx = (px - dx.coerceIn(-limit, limit))
                val sy = (py - dy.coerceIn(-limit, limit))
                val sharp = hasProtection && protection!![row + x] > 0.05f
                out[row + x] = if (sharp) {
                    sampleCubic(pixels, width, height, sx, sy)
                } else {
                    sample(pixels, width, height, sx, sy)
                }
            }
        }
        return out
    }

    /** 양선형 표본화. 사진 밖은 가장자리 픽셀로 채웁니다. */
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

    /**
     * 세제곱 표본화(Catmull-Rom). 양선형보다 가장자리가 덜 무디어
     * 눈썹·속눈썹 같은 가는 결이 살아남습니다.
     */
    fun sampleCubic(pixels: IntArray, width: Int, height: Int, x: Float, y: Float): Int {
        val sx = x.coerceIn(0f, width - 1.001f)
        val sy = y.coerceIn(0f, height - 1.001f)
        val x0 = sx.toInt()
        val y0 = sy.toInt()
        val fx = sx - x0
        val fy = sy - y0

        val wx = FloatArray(4) { cubicWeight(fx - (it - 1)) }
        val wy = FloatArray(4) { cubicWeight(fy - (it - 1)) }

        fun channel(shift: Int): Int {
            var total = 0f
            for (j in 0 until 4) {
                val py = (y0 + j - 1).coerceIn(0, height - 1)
                var rowSum = 0f
                for (i in 0 until 4) {
                    val px = (x0 + i - 1).coerceIn(0, width - 1)
                    val c = (pixels[py * width + px] shr shift) and 0xFF
                    rowSum += c * wx[i]
                }
                total += rowSum * wy[j]
            }
            return total.roundToInt().coerceIn(0, 255)
        }

        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** Catmull-Rom(a = -0.5) 가중치. */
    private fun cubicWeight(t: Float): Float {
        val a = -0.5f
        val x = abs(t)
        return when {
            x <= 1f -> (a + 2f) * x * x * x - (a + 3f) * x * x + 1f
            x < 2f -> a * x * x * x - 5f * a * x * x + 8f * a * x - 4f * a
            else -> 0f
        }
    }
}
