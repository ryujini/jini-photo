package com.ryujini.jiniphoto.retouch

/**
 * 큰 반지름 박스 흐림(빠른 버전).
 *
 * 사진 한 장(1600px)에서 반지름 30~40px 흐림을 두 번(미세·광역) 돌려야 해서,
 * 픽셀마다 창을 다시 더하는 방식(O(반지름)) 대신 미끄러지는 합(O(1))으로 계산합니다.
 * 가장자리는 사진 안쪽 픽셀을 반복해 채웁니다(테두리가 어두워지지 않음).
 */
object FastBlur {

    fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int): IntArray {
        if (radius <= 0 || width <= 0 || height <= 0) return pixels.copyOf()
        val r = radius.coerceAtLeast(1)
        val window = r * 2 + 1
        val horizontal = IntArray(pixels.size)

        for (y in 0 until height) {
            val row = y * width
            var a = 0
            var red = 0
            var green = 0
            var blue = 0
            for (i in -r..r) {
                val px = pixels[row + i.coerceIn(0, width - 1)]
                a += (px ushr 24) and 0xFF
                red += (px shr 16) and 0xFF
                green += (px shr 8) and 0xFF
                blue += px and 0xFF
            }
            for (x in 0 until width) {
                horizontal[row + x] = pack(a / window, red / window, green / window, blue / window)
                val outPx = pixels[row + (x - r).coerceIn(0, width - 1)]
                val inPx = pixels[row + (x + r + 1).coerceIn(0, width - 1)]
                a += ((inPx ushr 24) and 0xFF) - ((outPx ushr 24) and 0xFF)
                red += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
                green += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
                blue += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }

        val out = IntArray(pixels.size)
        for (x in 0 until width) {
            var a = 0
            var red = 0
            var green = 0
            var blue = 0
            for (i in -r..r) {
                val px = horizontal[i.coerceIn(0, height - 1) * width + x]
                a += (px ushr 24) and 0xFF
                red += (px shr 16) and 0xFF
                green += (px shr 8) and 0xFF
                blue += px and 0xFF
            }
            for (y in 0 until height) {
                out[y * width + x] = pack(a / window, red / window, green / window, blue / window)
                val outPx = horizontal[(y - r).coerceIn(0, height - 1) * width + x]
                val inPx = horizontal[(y + r + 1).coerceIn(0, height - 1) * width + x]
                a += ((inPx ushr 24) and 0xFF) - ((outPx ushr 24) and 0xFF)
                red += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
                green += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
                blue += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }
        return out
    }

    private fun pack(a: Int, r: Int, g: Int, b: Int): Int =
        (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or
            (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}
