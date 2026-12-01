package com.ryujini.jiniphoto.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 폰 안에서 도는 사진 처리 알고리즘(순수 함수).
 *
 * 안드로이드 Bitmap 대신 ARGB int 배열만 다루므로 JVM 단위 테스트(`./gradlew testDebugUnitTest`)에서
 * 그대로 돌려 결과를 확인합니다. Bitmap 변환은 [OnDeviceEditor] 가 맡습니다.
 *
 * - [retouch]   : 인물 보정 — 피부 영역만 부드럽게(Soft-skin) + 화사함/채도/선명도
 * - [inpaint]   : 지우개 — 마스크 안쪽을 주변 색으로 채우는 반복 보간
 * - [cartoonize]: 캐리커처 — 색 단순화(posterize) + 윤곽선 강조
 */
object PixelOps {

    data class Size(val width: Int, val height: Int) {
        val count: Int get() = width * height
    }

    fun sizeOf(pixels: IntArray, width: Int, height: Int): Size {
        require(width > 0 && height > 0) { "사진 크기는 0보다 커야 합니다" }
        require(pixels.size >= width * height) { "픽셀 수가 크기와 맞지 않습니다" }
        return Size(width, height)
    }

    // ------------------------------------------------------------------ 색 도우미

    fun red(pixel: Int): Int = (pixel shr 16) and 0xFF

    fun green(pixel: Int): Int = (pixel shr 8) and 0xFF

    fun blue(pixel: Int): Int = pixel and 0xFF

    fun alpha(pixel: Int): Int = (pixel ushr 24) and 0xFF

    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a.coerceIn(0, 255) shl 24) or
            (r.coerceIn(0, 255) shl 16) or
            (g.coerceIn(0, 255) shl 8) or
            b.coerceIn(0, 255)

    fun luminance(r: Int, g: Int, b: Int): Int = (r * 77 + g * 150 + b * 29) shr 8

    fun mix(a: Int, b: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        return argb(
            (alpha(a) * (1f - t) + alpha(b) * t).toInt(),
            (red(a) * (1f - t) + red(b) * t).toInt(),
            (green(a) * (1f - t) + green(b) * t).toInt(),
            (blue(a) * (1f - t) + blue(b) * t).toInt()
        )
    }

    // ------------------------------------------------------------------ 피부 영역

    /**
     * 피부색 판정(YCbCr 계열의 흔한 규칙). 밝은 피부부터 어두운 피부까지 넓게 잡되,
     * 회색·파랑·초록 배경은 걸러지도록 색 간격을 함께 봅니다.
     */
    fun isSkin(r: Int, g: Int, b: Int): Boolean {
        val maxC = max(r, max(g, b))
        val minC = minOf(r, g, b)
        if (r <= 60 || g <= 30 || r <= b) return false
        if (maxC - minC <= 8) return false
        if (abs(r - g) <= 5) return false
        val cb = 128 - 0.168736 * r - 0.331264 * g + 0.5 * b
        val cr = 128 + 0.5 * r - 0.418688 * g - 0.081312 * b
        return cb in 77.0..127.0 && cr in 133.0..173.0
    }

    fun skinMask(pixels: IntArray, width: Int, height: Int): BooleanArray {
        val size = sizeOf(pixels, width, height)
        val mask = BooleanArray(size.count)
        for (i in 0 until size.count) {
            val px = pixels[i]
            mask[i] = isSkin(red(px), green(px), blue(px))
        }
        return mask
    }

    // ------------------------------------------------------------------ 마스크 크기 바꾸기

    /**
     * 원본 사진 좌표계의 마스크([srcWidth]×[srcHeight])를 다른 크기([dstWidth]×[dstHeight])로 옮깁니다.
     *
     * [OnDeviceEditor] 가 사진을 줄인 사본에서 처리할 때, 화면에서 칠한 마스크를 그 사본 크기에
     * 맞추는 데 씁니다. 목적 픽셀이 원본의 true 픽셀을 하나라도 덮으면 true 로 잡으므로
     * (최대값 표본화) 줄일 때 얇은 획이 사라지지 않고, 늘릴 때는 칠한 칸이 그대로 넓어집니다.
     */
    fun resampleMask(
        mask: BooleanArray,
        srcWidth: Int,
        srcHeight: Int,
        dstWidth: Int,
        dstHeight: Int
    ): BooleanArray {
        require(srcWidth > 0 && srcHeight > 0) { "원본 크기는 0보다 커야 합니다" }
        require(dstWidth > 0 && dstHeight > 0) { "바꿀 크기는 0보다 커야 합니다" }
        require(mask.size >= srcWidth * srcHeight) { "마스크 크기가 원본 사진과 맞지 않습니다" }
        if (srcWidth == dstWidth && srcHeight == dstHeight) {
            return mask.copyOf(dstWidth * dstHeight)
        }

        val out = BooleanArray(dstWidth * dstHeight)
        val xRatio = srcWidth.toFloat() / dstWidth
        val yRatio = srcHeight.toFloat() / dstHeight
        for (dy in 0 until dstHeight) {
            val syFrom = (dy * yRatio).toInt().coerceIn(0, srcHeight - 1)
            val syTo = (((dy + 1) * yRatio).toInt() - 1).coerceIn(syFrom, srcHeight - 1)
            for (dx in 0 until dstWidth) {
                val sxFrom = (dx * xRatio).toInt().coerceIn(0, srcWidth - 1)
                val sxTo = (((dx + 1) * xRatio).toInt() - 1).coerceIn(sxFrom, srcWidth - 1)
                var hit = false
                for (sy in syFrom..syTo) {
                    val row = sy * srcWidth
                    for (sx in sxFrom..sxTo) {
                        if (mask[row + sx]) {
                            hit = true
                            break
                        }
                    }
                    if (hit) break
                }
                out[dy * dstWidth + dx] = hit
            }
        }
        return out
    }

    // ------------------------------------------------------------------ 흐림(박스)

    /**
     * 반지름 [radius] 의 박스 흐림. 가로·세로 두 번 훑는 분리형이라 큰 사진에서도 빠릅니다.
     * 모서리는 사진 안쪽 픽셀만 평균에 넣습니다.
     */
    fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val size = sizeOf(pixels, width, height)
        if (radius <= 0) return pixels.copyOf()
        val horizontal = IntArray(size.count)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                var n = 0
                val from = max(0, x - radius)
                val to = minOf(width - 1, x + radius)
                for (sx in from..to) {
                    val px = pixels[row + sx]
                    a += alpha(px)
                    r += red(px)
                    g += green(px)
                    b += blue(px)
                    n++
                }
                horizontal[row + x] = argb(a / n, r / n, g / n, b / n)
            }
        }
        val out = IntArray(size.count)
        for (x in 0 until width) {
            for (y in 0 until height) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                var n = 0
                val from = max(0, y - radius)
                val to = minOf(height - 1, y + radius)
                for (sy in from..to) {
                    val px = horizontal[sy * width + x]
                    a += alpha(px)
                    r += red(px)
                    g += green(px)
                    b += blue(px)
                    n++
                }
                out[y * width + x] = argb(a / n, r / n, g / n, b / n)
            }
        }
        return out
    }

    // ------------------------------------------------------------------ 인물 보정

    /**
     * 피부만 부드럽게 만들고, 눈·머리카락·옷은 그대로 둡니다.
     * 마지막에 밝기·채도를 살짝 올리고 샤프닝을 더해 "화사하고 선명한" 느낌을 냅니다.
     *
     * @param strength 0..1, 기본 0.85
     */
    fun retouch(pixels: IntArray, width: Int, height: Int, strength: Float = 0.85f): IntArray {
        val size = sizeOf(pixels, width, height)
        val amount = strength.coerceIn(0f, 1f)
        if (amount <= 0f) return pixels.copyOf()

        val skin = skinMask(pixels, width, height)
        val soft = boxBlur(pixels, width, height, 3)
        val fine = boxBlur(pixels, width, height, 1)

        val out = IntArray(size.count)
        for (i in 0 until size.count) {
            val original = pixels[i]
            var result = if (skin[i]) mix(original, soft[i], 0.62f * amount) else original

            // 화사함 + 약한 채도 보정
            val r = red(result)
            val g = green(result)
            val b = blue(result)
            val gray = luminance(r, g, b)
            val bright = 1f + 0.055f * amount
            val sat = 1f + 0.10f * amount
            var nr = (gray + (r - gray) * sat) * bright + 2f * amount
            var ng = (gray + (g - gray) * sat) * bright + 1f * amount
            var nb = (gray + (b - gray) * sat) * bright
            result = argb(alpha(original), nr.toInt(), ng.toInt(), nb.toInt())
            nr = red(result).toFloat()
            ng = green(result).toFloat()
            nb = blue(result).toFloat()

            if (!skin[i]) {
                // 피부가 아닌 곳은 디테일을 살립니다(언샤프 마스크).
                val er = red(original) - red(fine[i])
                val eg = green(original) - green(fine[i])
                val eb = blue(original) - blue(fine[i])
                result = argb(
                    alpha(original),
                    (nr + er * 0.32f * amount).toInt(),
                    (ng + eg * 0.32f * amount).toInt(),
                    (nb + eb * 0.32f * amount).toInt()
                )
            }
            out[i] = result
        }
        return out
    }

    // ------------------------------------------------------------------ 지우개(보간)

    /**
     * 마스크 안쪽 픽셀을 바깥 색에서부터 한 겹씩 채워 넣습니다.
     * 채운 픽셀은 다음 겹의 재료가 되므로 넓은 영역도 끊김 없이 메워집니다.
     *
     * @param maxRounds 너무 큰 영역에서 멈추지 않도록 두는 상한
     */
    fun inpaint(
        pixels: IntArray,
        width: Int,
        height: Int,
        mask: BooleanArray,
        maxRounds: Int = 256
    ): IntArray {
        val size = sizeOf(pixels, width, height)
        require(mask.size >= size.count) { "마스크 크기가 사진과 맞지 않습니다" }
        val out = pixels.copyOf()
        var remaining = 0
        var minX = width
        var maxX = -1
        var minY = height
        var maxY = -1
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (!mask[y * width + x]) continue
                remaining++
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        if (remaining == 0) return out

        // 마스크가 덮은 네모 안만 훑어 넓은 사진에서도 빠르게 끝냅니다.
        val known = BooleanArray(size.count) { !mask[it] }
        var round = 0
        while (remaining > 0 && round < maxRounds) {
            var filledThisRound = 0
            for (y in minY..maxY) {
                for (x in minX..maxX) {
                    val index = y * width + x
                    if (!mask[index] || known[index]) continue
                    var a = 0
                    var r = 0
                    var g = 0
                    var b = 0
                    var n = 0
                    for (dy in -1..1) {
                        val sy = y + dy
                        if (sy < 0 || sy >= height) continue
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val sx = x + dx
                            if (sx < 0 || sx >= width) continue
                            val ni = sy * width + sx
                            if (!known[ni]) continue
                            val px = out[ni]
                            a += alpha(px)
                            r += red(px)
                            g += green(px)
                            b += blue(px)
                            n++
                        }
                    }
                    if (n > 0) {
                        out[index] = argb(a / n, r / n, g / n, b / n)
                        known[index] = true
                        filledThisRound++
                    }
                }
            }
            if (filledThisRound == 0) break
            remaining -= filledThisRound
            round++
        }

        // 아직 남은 픽셀이 있으면 가장 가까운 채워진 픽셀 색을 그대로 옮깁니다.
        if (remaining > 0) fillFromNearest(out, known, mask, width, height)

        // 채운 영역만 한 번 더 부드럽게 해 이음매를 지웁니다.
        val smooth = boxBlur(out, width, height, 2)
        for (i in 0 until size.count) {
            if (!mask[i]) continue
            out[i] = mix(out[i], smooth[i], 0.55f)
        }
        return out
    }

    private fun fillFromNearest(
        pixels: IntArray,
        known: BooleanArray,
        mask: BooleanArray,
        width: Int,
        height: Int
    ) {
        val queue = ArrayDeque<Int>()
        for (i in known.indices) if (known[i]) queue.addLast(i)
        val visited = known.copyOf()
        while (queue.isNotEmpty()) {
            val index = queue.removeFirst()
            val x = index % width
            val y = index / width
            for (dy in -1..1) {
                val sy = y + dy
                if (sy < 0 || sy >= height) continue
                for (dx in -1..1) {
                    val sx = x + dx
                    if (sx < 0 || sx >= width) continue
                    val ni = sy * width + sx
                    if (visited[ni]) continue
                    visited[ni] = true
                    if (mask[ni]) {
                        pixels[ni] = pixels[index]
                    }
                    queue.addLast(ni)
                }
            }
        }
    }

    // ------------------------------------------------------------------ 캐리커처

    /**
     * 윤곽선을 살리고 색을 단순화한 카툰/스케치 느낌.
     *
     * @param levels 색 단계 수(작을수록 만화 같음)
     * @param edgeThreshold 이 값보다 큰 밝기 변화를 윤곽선으로 그립니다
     */
    fun cartoonize(
        pixels: IntArray,
        width: Int,
        height: Int,
        levels: Int = 6,
        edgeThreshold: Int = 26
    ): IntArray {
        val size = sizeOf(pixels, width, height)
        val safeLevels = levels.coerceIn(2, 12)
        val base = boxBlur(pixels, width, height, 1)
        val gray = IntArray(size.count) { luminance(red(base[it]), green(base[it]), blue(base[it])) }
        val step = 255f / (safeLevels - 1)
        val out = IntArray(size.count)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                val px = base[index]
                val r = red(px)
                val g = green(px)
                val b = blue(px)

                // 채도를 살짝 올린 뒤 단계별로 양자화
                val grayValue = luminance(r, g, b)
                val sat = 1.22f
                val sr = quantize(grayValue + (r - grayValue) * sat, step)
                val sg = quantize(grayValue + (g - grayValue) * sat, step)
                val sb = quantize(grayValue + (b - grayValue) * sat, step)

                val edge = sobel(gray, width, height, x, y)
                out[index] = if (edge >= edgeThreshold) {
                    // 윤곽선은 어두운 회색으로. 색 위에 얹어 만화 선처럼 보이게 합니다.
                    argb(
                        alpha(px),
                        (sr * 0.32f).toInt(),
                        (sg * 0.30f).toInt(),
                        (sb * 0.30f).toInt()
                    )
                } else {
                    argb(alpha(px), sr, sg, sb)
                }
            }
        }
        return out
    }

    private fun quantize(value: Float, step: Float): Int {
        val v = value.coerceIn(0f, 255f)
        val q = (kotlin.math.round(v / step) * step).toInt()
        return q.coerceIn(0, 255)
    }

    fun sobel(gray: IntArray, width: Int, height: Int, x: Int, y: Int): Int {
        fun at(sx: Int, sy: Int): Int {
            val cx = sx.coerceIn(0, width - 1)
            val cy = sy.coerceIn(0, height - 1)
            return gray[cy * width + cx]
        }
        val gx = -at(x - 1, y - 1) + at(x + 1, y - 1) -
            2 * at(x - 1, y) + 2 * at(x + 1, y) -
            at(x - 1, y + 1) + at(x + 1, y + 1)
        val gy = -at(x - 1, y - 1) - 2 * at(x, y - 1) - at(x + 1, y - 1) +
            at(x - 1, y + 1) + 2 * at(x, y + 1) + at(x + 1, y + 1)
        return sqrt((gx * gx + gy * gy).toFloat()).toInt()
    }

    /** 결과 사진이 원본과 얼마나 다른지(0..255). 테스트와 화면 안내에 씁니다. */
    fun averageDifference(a: IntArray, b: IntArray): Int {
        if (a.isEmpty() || a.size != b.size) return 0
        var sum = 0L
        for (i in a.indices) {
            sum += abs(red(a[i]) - red(b[i]))
            sum += abs(green(a[i]) - green(b[i]))
            sum += abs(blue(a[i]) - blue(b[i]))
        }
        return (sum / (a.size * 3L)).toInt()
    }
}
