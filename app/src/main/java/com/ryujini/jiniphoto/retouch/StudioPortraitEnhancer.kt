package com.ryujini.jiniphoto.retouch

import android.content.Context
import android.graphics.Bitmap
import com.ryujini.jiniphoto.engine.OnDeviceEditor
import java.io.Closeable

/**
 * 사진 한 장을 스튜디오 보정합니다. (Bitmap ↔ MediaPipe ↔ 순수 계산)
 *
 * 처리용 사본의 긴 변은 품질 모드에 따라 1280(빠른 보정) / 1600(고퀄리티)입니다.
 * 백그라운드 서비스는 [maxDim] 으로 더 큰 값(2048)을 줘서 고화질로 처리합니다.
 * 분석(MediaPipe)은 품질별로 한 번만 열어 재사용하고, 앱을 닫을 때 정리합니다.
 */
class StudioPortraitEnhancer(private val context: Context) : Closeable {

    data class Result(
        val bitmap: Bitmap,
        val faceCount: Int,
        val bodyAdjusted: Boolean,
        /** 증명·여권 규격으로 잘라 냈는지 */
        val cropped: Boolean = false
    )

    private var analyzer: MediaPipeAnalyzer? = null
    private var analyzerQuality: RetouchQuality? = null

    fun enhance(
        source: Bitmap,
        settings: RetouchSettings,
        quality: RetouchQuality,
        progress: (String) -> Unit = {},
        maxDim: Int = quality.workMaxDim
    ): Result {
        val work = OnDeviceEditor.workCopy(source, maxDim)
        val width = work.width
        val height = work.height
        val pixels = IntArray(width * height)
        work.getPixels(pixels, 0, width, 0, 0, width, height)

        val engine = analyzerFor(quality)
        val analysis = engine.analyze(work, progress)

        progress("5차 스무스스텝으로 윤곽을 다듬는 중…")
        val output = StudioPipeline().run(
            StudioPipeline.Input(
                pixels = pixels,
                width = width,
                height = height,
                faces = analysis.faces,
                pose = analysis.pose,
                personMask = analysis.personMask,
                settings = settings,
                quality = quality
            )
        )
        progress("2단 주파수로 피부를 정리하는 중…")
        val result = Bitmap.createBitmap(output.pixels, output.width, output.height, Bitmap.Config.ARGB_8888)
        return Result(
            bitmap = result,
            faceCount = analysis.faces.size,
            bodyAdjusted = analysis.personMask != null && analysis.pose.isNotEmpty() &&
                settings.bodySlimStrength > 0f,
            cropped = output.cropped
        )
    }

    private fun analyzerFor(quality: RetouchQuality): MediaPipeAnalyzer {
        val current = analyzer
        if (current != null && analyzerQuality == quality) return current
        runCatching { current?.close() }
        val created = MediaPipeAnalyzer(context, quality)
        analyzer = created
        analyzerQuality = quality
        return created
    }

    override fun close() {
        runCatching { analyzer?.close() }
        analyzer = null
        analyzerQuality = null
    }
}
