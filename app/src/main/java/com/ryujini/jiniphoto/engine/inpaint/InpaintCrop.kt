package com.ryujini.jiniphoto.engine.inpaint

/**
 * 인페인팅 모델은 512×512 한 장만 봅니다.
 * 그래서 지울 곳 주변을 넉넉히 담은 **정사각형 창**을 잘라 넣고, 결과를 원래 자리에 되돌려 놓습니다.
 */
data class CropBox(val left: Int, val top: Int, val size: Int) {
    val right: Int get() = left + size
    val bottom: Int get() = top + size
}

object InpaintCrop {

    /** 지울 곳 둘레를 지름의 몇 배까지 더 볼지. 0.85 면 사방으로 85% 씩 더 봅니다. */
    const val CONTEXT = 0.85f

    /** 창이 너무 작으면 문맥이 없어 결과가 나빠집니다. */
    const val MIN_SIZE = 96

    fun plan(
        width: Int,
        height: Int,
        mask: BooleanArray,
        context: Float = CONTEXT,
        minSize: Int = MIN_SIZE
    ): CropBox? {
        if (width <= 0 || height <= 0) return null
        require(mask.size >= width * height) { "마스크 크기가 사진보다 작습니다" }
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if (!mask[row + x]) continue
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        if (maxX < 0) return null

        val boxWidth = maxX - minX + 1
        val boxHeight = maxY - minY + 1
        val centerX = (minX + maxX + 1) / 2
        val centerY = (minY + maxY + 1) / 2

        val limit = minOf(width, height)
        var side = (maxOf(boxWidth, boxHeight) * (1f + context * 2f)).toInt() + 1
        side = side.coerceAtLeast(minSize)
        side = side.coerceAtMost(limit)
        // 지울 곳이 창보다 크면 그만큼은 담아야 합니다.
        side = side.coerceAtLeast(minOf(maxOf(boxWidth, boxHeight), limit))

        var left = centerX - side / 2
        var top = centerY - side / 2
        left = left.coerceIn(0, width - side)
        top = top.coerceIn(0, height - side)
        return CropBox(left, top, side)
    }

    /** 사진 좌표의 마스크를 창 안쪽 마스크로 옮깁니다. */
    fun resample(mask: BooleanArray, width: Int, height: Int, box: CropBox): BooleanArray {
        val out = BooleanArray(box.size * box.size)
        for (y in 0 until box.size) {
            val sy = (box.top + y).coerceIn(0, height - 1)
            for (x in 0 until box.size) {
                val sx = (box.left + x).coerceIn(0, width - 1)
                out[y * box.size + x] = mask[sy * width + sx]
            }
        }
        return out
    }
}
