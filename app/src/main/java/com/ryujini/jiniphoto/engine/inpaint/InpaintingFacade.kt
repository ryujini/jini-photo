package com.ryujini.jiniphoto.engine.inpaint

import android.content.Context
import android.graphics.Bitmap
import com.ryujini.jiniphoto.engine.model.ModelAssets
import java.io.Closeable

/** 지우개 한 번의 결과. 어떤 모델로 지웠는지 함께 돌려줍니다. */
data class InpaintOutcome(
    val bitmap: Bitmap,
    val engineLabel: String,
    val highQuality: Boolean
)

/**
 * 지우개 모델 고르기와 폴백.
 *
 * 1) APK 에 들어 있는 MI-GAN 으로 설치 직후 바로 지울 수 있습니다.
 * 2) 와이파이에서 LaMa 를 다 받아 두면 그때부터 LaMa(고화질)를 씁니다.
 * 3) LaMa 파일이 깨졌거나 메모리가 모자라 열지 못하면 조용히 MI-GAN 으로 돌아갑니다.
 */
class InpaintingFacade(
    private val context: Context,
    private val store: LamaModelStore,
    private val openLama: (java.io.File) -> InpaintingEngine = { LamaInpainter(it) }
) : Closeable {

    private var bundled: InpaintingEngine? = null
    private var downloaded: InpaintingEngine? = null
    private var downloadedBroken = false

    /** 지금 지우개가 쓸 모델 이름. 아직 열지 않았으면 준비 상태만 보고 알려 줍니다. */
    fun previewLabel(): String = when {
        downloaded != null -> "고화질 LaMa"
        downloadedBroken -> "내장 MI-GAN"
        store.isReady() -> "고화질 LaMa"
        else -> "내장 MI-GAN"
    }

    @Synchronized
    fun inpaint(work: Bitmap, mask: BooleanArray): InpaintOutcome {
        if (!downloadedBroken) {
            val highQuality = openDownloaded()
            if (highQuality != null) {
                val bitmap = runCatching { highQuality.inpaint(work, mask) }.getOrNull()
                if (bitmap != null) return InpaintOutcome(bitmap, highQuality.label, true)
                // 결과를 못 만들면 이번만 내장 모델로 대신합니다.
            }
        }
        val bundledEngine = bundled ?: MiganInpainter(
            ModelAssets.map(context, ModelAssets.INPAINT)
        ).also { bundled = it }
        return InpaintOutcome(bundledEngine.inpaint(work, mask), bundledEngine.label, false)
    }

    private fun openDownloaded(): InpaintingEngine? {
        downloaded?.let { return it }
        val file = store.readyOrNull() ?: return null
        return try {
            openLama(file).also { downloaded = it }
        } catch (e: Throwable) {
            // 파일이 깨졌거나 메모리가 모자란 경우 — 이번 실행에서는 다시 시도하지 않습니다.
            downloadedBroken = true
            null
        }
    }

    override fun close() {
        runCatching { downloaded?.close() }
        runCatching { bundled?.close() }
        downloaded = null
        bundled = null
    }

    companion object {
        /** 지금 상태에서 실제로 쓸 모델. 테스트로 확인합니다. */
        fun choose(lamaReady: Boolean): InpaintChoice = if (lamaReady) InpaintChoice.LAMA else InpaintChoice.MIGAN
    }
}

enum class InpaintChoice(val label: String) {
    MIGAN("내장 MI-GAN"),
    LAMA("고화질 LaMa")
}

/**
 * 와이파이일 때 조용히 내려받을지 정하는 규칙.
 * - 이미 있으면 받지 않습니다.
 * - 지금 받고 있으면 또 시작하지 않습니다.
 * - 요금이 나가는 연결(모바일 데이터)에서는 사용자 몰래 받지 않습니다.
 */
object AutoDownloadPolicy {
    fun shouldStart(ready: Boolean, unmetered: Boolean, alreadyRunning: Boolean): Boolean =
        !ready && unmetered && !alreadyRunning
}
