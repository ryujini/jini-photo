package com.ryujini.jiniphoto.engine.inpaint

import com.ryujini.jiniphoto.engine.util.SoftMask
import kotlin.math.roundToInt

/**
 * 모델이 채운 창을 원본 사진 위에 자연스럽게 붙입니다. (순수 계산 · 단위 테스트 대상)
 *
 * 지운 자리만 바꾸고, 그 둘레는 페더링해서 경계선이 보이지 않게 섞습니다.
 */
object InpaintBlend {

    fun compose(
        source: IntArray,
        width: Int,
        height: Int,
        mask: BooleanArray,
        box: CropBox,
        filled: IntArray,
        feather: Int = 3
    ): IntArray {
        require(filled.size >= box.size * box.size) { "채운 그림이 창보다 작습니다" }
        val out = source.copyOf()
        val alpha = SoftMask.blur(SoftMask.fromBoolean(InpaintCrop.resample(mask, width, height, box)), box.size, box.size, feather)
        for (y in 0 until box.size) {
            val ty = box.top + y
            if (ty < 0 || ty >= height) continue
            for (x in 0 until box.size) {
                val tx = box.left + x
                if (tx < 0 || tx >= width) continue
                val a = alpha[y * box.size + x]
                if (a <= 0.004f) continue
                val index = ty * width + tx
                if (a >= 0.996f) {
                    out[index] = filled[y * box.size + x]
                } else {
                    out[index] = mix(source[index], filled[y * box.size + x], a)
                }
            }
        }
        return out
    }

    private fun mix(base: Int, over: Int, amount: Float): Int {
        val r = ((base shr 16) and 0xFF) + ((((over shr 16) and 0xFF) - ((base shr 16) and 0xFF)) * amount).roundToInt()
        val g = ((base shr 8) and 0xFF) + ((((over shr 8) and 0xFF) - ((base shr 8) and 0xFF)) * amount).roundToInt()
        val b = (base and 0xFF) + (((over and 0xFF) - (base and 0xFF)) * amount).roundToInt()
        return (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }
}
