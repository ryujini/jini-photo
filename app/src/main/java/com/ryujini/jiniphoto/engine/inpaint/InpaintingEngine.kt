package com.ryujini.jiniphoto.engine.inpaint

import android.graphics.Bitmap
import com.ryujini.jiniphoto.engine.util.Resample
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 지우개가 쓰는 인페인팅 모델의 공통 규격. */
interface InpaintingEngine : Closeable {

    /** 화면에 보여 줄 이름. */
    val label: String

    /** APK 에 들어 있는 기본 모델인지(false), 내려받은 고화질 모델인지(true). */
    val highQuality: Boolean

    /**
     * [work] 사진에서 [mask] 가 true 인 곳을 주변에서 그려 메웁니다.
     * 마스크는 사진 픽셀 좌표계이고, 결과는 같은 크기의 새 Bitmap 입니다.
     */
    fun inpaint(work: Bitmap, mask: BooleanArray): Bitmap
}

/**
 * TFLite 인페인팅 모델 공통 처리: 창 자르기 → 모델 → 원래 자리에 붙이기.
 * 모델마다 다른 것은 [infer] 안에서만 다룹니다.
 */
abstract class TfliteInpainter(
    protected val interpreter: Interpreter,
    override val label: String,
    override val highQuality: Boolean,
    protected val modelSize: Int
) : InpaintingEngine {

    protected abstract fun infer(crop: IntArray, cropMask: BooleanArray, cropSize: Int): IntArray

    override fun inpaint(work: Bitmap, mask: BooleanArray): Bitmap {
        val width = work.width
        val height = work.height
        val sourcePixels = IntArray(width * height)
        work.getPixels(sourcePixels, 0, width, 0, 0, width, height)

        val box = InpaintCrop.plan(width, height, mask)
            ?: return Bitmap.createBitmap(sourcePixels, width, height, Bitmap.Config.ARGB_8888)

        val crop = IntArray(box.size * box.size)
        for (y in 0 until box.size) {
            val sourceRow = (box.top + y) * width + box.left
            val cropRow = y * box.size
            System.arraycopy(sourcePixels, sourceRow, crop, cropRow, box.size)
        }
        val cropMask = InpaintCrop.resample(mask, width, height, box)

        val filled = infer(crop, cropMask, box.size)
        val filledBox = if (box.size == modelSize) {
            filled
        } else {
            Resample.bilinear(filled, modelSize, modelSize, box.size, box.size)
        }

        val feather = (box.size / 192).coerceIn(2, 6)
        val composed = InpaintBlend.compose(sourcePixels, width, height, mask, box, filledBox, feather)
        return Bitmap.createBitmap(composed, width, height, Bitmap.Config.ARGB_8888)
    }

    override fun close() {
        runCatching { interpreter.close() }
    }

    protected fun directFloat(size: Int): ByteBuffer =
        ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder())
}
