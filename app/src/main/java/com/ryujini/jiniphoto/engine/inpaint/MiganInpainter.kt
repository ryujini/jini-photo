package com.ryujini.jiniphoto.engine.inpaint

import com.ryujini.jiniphoto.engine.util.Resample
import org.tensorflow.lite.Interpreter

/**
 * APK 에 들어 있는 MI-GAN 512 (Places2, fp16 · MIT).
 *
 * 입력  [1,4,512,512] = concat(mask−0.5, rgb·mask) — mask 1=남길 곳, 0=지울 곳, rgb −1~1
 * 출력  [1,3,512,512] — 지운 자리를 그려 넣은 그림 (−1~1)
 * 합성  rgb·mask + out·(1−mask)
 *
 * 설치 직후, 인터넷이 없어도 바로 동작하는 기본 지우개입니다.
 */
class MiganInpainter(model: java.nio.ByteBuffer) : TfliteInpainter(
    interpreter = Interpreter(model, Interpreter.Options().apply { setNumThreads(4) }),
    label = "내장 MI-GAN",
    highQuality = false,
    modelSize = SIZE
) {

    override fun infer(crop: IntArray, cropMask: BooleanArray, cropSize: Int): IntArray {
        val size = modelSize
        val rgb = Resample.bilinear(crop, cropSize, cropSize, size, size)
        val erase = Resample.nearestMask(cropMask, cropSize, cropSize, size, size)

        val plane = size * size
        val input = directFloat(plane * 4)
        val floats = input.asFloatBuffer()
        val maskPlane = FloatArray(plane)
        for (i in 0 until plane) {
            maskPlane[i] = if (erase[i]) 0f else 1f
        }
        floats.put(maskPlane)
        for (channel in 0..2) {
            val shift = 16 - channel * 8
            for (i in 0 until plane) {
                val value = ((rgb[i] shr shift) and 0xFF) / 255f * 2f - 1f
                floats.put(value * maskPlane[i])
            }
        }
        floats.rewind()

        val output = directFloat(plane * 3)
        interpreter.run(input, output)
        output.rewind()
        val generated = FloatArray(plane * 3)
        output.asFloatBuffer().get(generated)

        val composed = IntArray(plane)
        for (i in 0 until plane) {
            val keep = maskPlane[i]
            val index = rgb[i]
            if (keep >= 1f) {
                composed[i] = index
                continue
            }
            val r = mix(((index shr 16) and 0xFF), generated[i], keep)
            val g = mix(((index shr 8) and 0xFF), generated[plane + i], keep)
            val b = mix((index and 0xFF), generated[plane * 2 + i], keep)
            composed[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return composed
    }

    private fun mix(original: Int, generatedMinusOneToOne: Float, keep: Float): Int {
        val generated = ((generatedMinusOneToOne + 1f) * 127.5f)
        val value = original * keep + generated * (1f - keep)
        return value.toInt().coerceIn(0, 255)
    }

    companion object {
        const val SIZE = 512
    }
}
