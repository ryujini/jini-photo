package com.ryujini.jiniphoto.engine.inpaint

import com.ryujini.jiniphoto.engine.util.Resample
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * 와이파이에서 내려받는 고화질 지우개 LaMa (Big-LaMa 512, fp16 · Apache-2.0).
 *
 * 입력 image [1,512,512,3] NHWC 0~1, mask [1,512,512,1] (1=지울 곳)
 * 출력 painted [1,512,512,3] NHWC 0~1 — 지운 자리만 새로 그리고 나머지는 그대로 둡니다.
 *
 * 모델이 104MB 라 APK 에 넣지 않고, 와이파이일 때 조용히 내려받아 씁니다.
 */
class LamaInpainter(file: File) : TfliteInpainter(
    interpreter = Interpreter(mapFile(file), Interpreter.Options().apply { setNumThreads(4) }),
    label = "고화질 LaMa",
    highQuality = true,
    modelSize = SIZE
) {

    override fun infer(crop: IntArray, cropMask: BooleanArray, cropSize: Int): IntArray {
        val size = modelSize
        val plane = size * size
        val rgb = Resample.bilinear(crop, cropSize, cropSize, size, size)
        val erase = Resample.nearestMask(cropMask, cropSize, cropSize, size, size)

        val image = directFloat(plane * 3)
        val imageFloats = image.asFloatBuffer()
        for (i in 0 until plane) {
            val pixel = rgb[i]
            imageFloats.put(((pixel shr 16) and 0xFF) / 255f)
            imageFloats.put(((pixel shr 8) and 0xFF) / 255f)
            imageFloats.put((pixel and 0xFF) / 255f)
        }
        imageFloats.rewind()

        val mask = directFloat(plane)
        val maskFloats = mask.asFloatBuffer()
        for (i in 0 until plane) maskFloats.put(if (erase[i]) 1f else 0f)
        maskFloats.rewind()

        val output = directFloat(plane * 3)
        interpreter.runForMultipleInputsOutputs(arrayOf(image, mask), mapOf(0 to output))
        output.rewind()
        val filled = FloatArray(plane * 3)
        output.asFloatBuffer().get(filled)

        val composed = IntArray(plane)
        for (i in 0 until plane) {
            val r = (filled[i * 3] * 255f).toInt().coerceIn(0, 255)
            val g = (filled[i * 3 + 1] * 255f).toInt().coerceIn(0, 255)
            val b = (filled[i * 3 + 2] * 255f).toInt().coerceIn(0, 255)
            composed[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return composed
    }

    companion object {
        const val SIZE = 512

        fun mapFile(file: File): ByteBuffer {
            RandomAccessFile(file, "r").use { raf ->
                return raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
                    .order(ByteOrder.LITTLE_ENDIAN)
            }
        }
    }
}
