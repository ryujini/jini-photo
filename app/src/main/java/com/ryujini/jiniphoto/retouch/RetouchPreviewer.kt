package com.ryujini.jiniphoto.retouch

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import com.ryujini.jiniphoto.engine.OnDeviceEditor
import java.io.Closeable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 상세 조절 슬라이더의 **실시간 미리보기** 계산기.
 *
 * - 사진은 크기별로 한 번만 분석(얼굴 메시·포즈·피부 마스크)하고 재사용합니다.
 *   슬라이더를 움직여도 MediaPipe 를 다시 돌리지 않아서 손가락을 따라옵니다.
 * - 끄는 동안에는 [PREVIEW_MAX_DIM] 로 작게 계산해 바로 보여 주고,
 *   손을 뗀 뒤에는 [FULL_MAX_DIM] 로 다시 계산해 고해상도로 바꿔 줍니다.
 * - 계산 중에 값이 또 바뀌면 이전 결과는 버리고 **최신 값만** 반영합니다. ([PreviewGate])
 *
 * 결과 Bitmap 은 화면 스레드로 넘깁니다. [onResult] 가 false 를 돌려주면
 * (그 사이 값이 바뀌었으면) 화면에 올리지 않습니다.
 */
class RetouchPreviewer(
    private val context: Context,
    private val onResult: (bitmap: Bitmap, settings: RetouchSettings, full: Boolean) -> Boolean,
    private val previewMaxDim: Int = PREVIEW_MAX_DIM,
    private val fullMaxDim: Int = FULL_MAX_DIM
) : Closeable {

    /** 분석해 둔 사진 한 벌(픽셀 + 얼굴 + 포즈 + 인물 마스크). */
    private class Frame(
        val width: Int,
        val height: Int,
        val pixels: IntArray,
        val faces: List<FaceMesh>,
        val pose: List<Pt?>,
        val personMask: FloatArray?
    )

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val gate = PreviewGate()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val frames = HashMap<Int, Frame>()

    private var analyzer: MediaPipeAnalyzer? = null
    private var source: Bitmap? = null

    /** 닫혔는지 — 닫은 뒤 도착한 옘 계산 결과는 버립니다. */
    @Volatile
    private var closed = false

    /** 아직 쓸 수 있는 계산기인지(다른 사진을 불러와 닫았으면 false). */
    fun isActive(): Boolean = !closed && source != null

    /** 미리보기할 원본 사진. 다른 사진이면 분석 결과를 버립니다. */
    @Synchronized
    fun setSource(bitmap: Bitmap) {
        if (source === bitmap) return
        source = bitmap
        synchronized(frames) { frames.clear() }
    }

    /** 새 값으로 미리보기를 요청합니다. 계산 중이면 최신 값으로 합쳐집니다. */
    fun request(settings: RetouchSettings, full: Boolean) {
        val bitmap = source ?: return
        gate.offer(settings, full)
        if (gate.begin()) {
            executor.execute { drain(bitmap) }
        }
    }

    /** 지금 계산 중이거나 기다리는 값이 있는지(고해상도 결과가 곧 올 예정인지). */
    fun isWorking(): Boolean = gate.isWorking()

    private fun drain(bitmap: Bitmap) {
        try {
            while (true) {
                val job = gate.take() ?: break
                if (source !== bitmap) break
                val maxDim = if (job.full) fullMaxDim else previewMaxDim
                val output = runCatching { render(bitmap, job.settings, maxDim) }.getOrNull() ?: continue
                if (!gate.isCurrent(job)) {
                    // 그 사이 슬라이더가 또 움직였습니다 — 이 결과는 버립니다.
                    continue
                }
                mainHandler.post {
                    if (gate.isCurrent(job)) {
                        onResult(output, job.settings, job.full)
                    }
                }
            }
        } finally {
            gate.finish()
            if (source === bitmap && gate.hasPending() && gate.begin()) {
                executor.execute { drain(bitmap) }
            }
        }
    }

    private fun render(bitmap: Bitmap, settings: RetouchSettings, maxDim: Int): Bitmap {
        val frame = frameFor(bitmap, maxDim)
        val output = StudioPipeline().run(
            StudioPipeline.Input(
                pixels = frame.pixels,
                width = frame.width,
                height = frame.height,
                faces = frame.faces,
                pose = frame.pose,
                personMask = frame.personMask,
                settings = settings,
                quality = RetouchQuality.HQ
            )
        )
        return Bitmap.createBitmap(output.pixels, output.width, output.height, Bitmap.Config.ARGB_8888)
    }

    private fun frameFor(bitmap: Bitmap, maxDim: Int): Frame {
        synchronized(frames) { frames[maxDim]?.let { return it } }

        val work = OnDeviceEditor.workCopy(bitmap, maxDim)
        val width = work.width
        val height = work.height
        val pixels = IntArray(width * height)
        work.getPixels(pixels, 0, width, 0, 0, width, height)

        val engine = analyzer ?: MediaPipeAnalyzer(context, RetouchQuality.HQ).also { analyzer = it }
        val analysis = engine.analyze(work)

        val frame = Frame(
            width = width,
            height = height,
            pixels = pixels,
            faces = analysis.faces,
            pose = analysis.pose,
            personMask = analysis.personMask
        )
        if (work !== bitmap) runCatching { work.recycle() }
        synchronized(frames) { frames[maxDim] = frame }
        return frame
    }

    override fun close() {
        closed = true
        source = null
        synchronized(frames) { frames.clear() }
        executor.shutdownNow()
        runCatching { analyzer?.close() }
        analyzer = null
    }

    companion object {
        /** 끄는 동안 쓰는 미리보기 사본의 긴 변. (작을수록 손가락을 잘 따라옵니다) */
        const val PREVIEW_MAX_DIM = 960

        /** 손을 뗀 뒤 다시 계산하는 고해상도 사본의 긴 변. (백그라운드 보정과 같은 화질) */
        const val FULL_MAX_DIM = RetouchService.BACKGROUND_MAX_DIM
    }
}
