package com.ryujini.jiniphoto.engine.caricature

import android.graphics.Bitmap
import com.ryujini.jiniphoto.engine.model.ModelAssets
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 캐리커처: 폰 안에서 도는 만화 변환 (AnimeGANv2 · Hayao).
 *
 * 사진을 256×256 으로 맞춰 모델에 넣고, 나온 만화 그림을 원래 크기로 늘려 돌려줍니다.
 * 인터넷도 API 키도 쓰지 않습니다. APK 에 모델이 들어 있어 설치 직후 바로 동작합니다.
 */
class AnimeGanStylizer(private val model: ByteBuffer) : Closeable {

    private val interpreter: Interpreter by lazy {
        Interpreter(
            model,
            Interpreter.Options().apply { setNumThreads(4) }
        )
    }

    /** [detail] 은 만화 그림에 남길 원본 결의 양(0~0.5). 0.15 정도가 자연스럽습니다. */
    @Synchronized
    fun stylize(source: Bitmap, detail: Float = 0.15f): Bitmap {
        val size = StyleNet.SIZE
        val square = Bitmap.createScaledBitmap(source, size, size, true)
        val sourcePixels = IntArray(size * size)
        square.getPixels(sourcePixels, 0, size, 0, 0, size, size)
        if (square !== source) square.recycle()

        val inputFloats = StyleNet.toModelInput(sourcePixels, size)
        val input = ByteBuffer.allocateDirect(inputFloats.size * 4)
            .order(ByteOrder.nativeOrder())
        input.asFloatBuffer().put(inputFloats)
        input.rewind()

        val output = ByteBuffer.allocateDirect(size * size * 3 * 4)
            .order(ByteOrder.nativeOrder())

        interpreter.run(input, output)
        output.rewind()
        val outputFloats = FloatArray(size * size * 3)
        output.asFloatBuffer().get(outputFloats)

        val styled = StyleNet.fromModelOutput(outputFloats, size)
        val blended = StyleNet.blend(styled, sourcePixels, detail)
        val small = Bitmap.createBitmap(blended, size, size, Bitmap.Config.ARGB_8888)
        if (source.width == size && source.height == size) return small

        val result = Bitmap.createScaledBitmap(small, source.width, source.height, true)
        if (result !== small) small.recycle()
        return result
    }

    override fun close() {
        runCatching { interpreter.close() }
    }

    companion object {
        fun open(context: android.content.Context): AnimeGanStylizer =
            AnimeGanStylizer(ModelAssets.map(context, ModelAssets.CARICATURE))
    }
}
