package com.ryujini.jiniphoto.update

import com.ryujini.jiniphoto.engine.inpaint.HttpFetcher
import com.ryujini.jiniphoto.engine.inpaint.UrlConnectionFetcher
import java.io.File

/**
 * 릴리스 APK 내려받기.
 *
 * - `cacheDir/updates/` 에 `.part` 로 받고, 이어받기(Range)를 씁니다.
 * - 크기와 APK 머리글을 확인한 뒤에만 진짜 파일 이름으로 바꿉니다.
 * - 한 번 끊기면 받은 곳부터 다시 시도합니다(기본 2회).
 */
class UpdateApkDownloader(
    private val fetcher: HttpFetcher = UrlConnectionFetcher(userAgent = "jini-photo (Android)"),
    private val attempts: Int = 2,
) {

    sealed interface Outcome {
        data class Ready(val file: File) : Outcome
        data class Failed(val message: String) : Outcome
    }

    fun download(
        url: String,
        cacheDir: File,
        version: String,
        expectedBytes: Long,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): Outcome {
        // 이미 다 받아 둔 파일이 있으면 다시 받지 않습니다.
        UpdateApkFiles.readyFile(cacheDir, version)?.let { return Outcome.Ready(it) }

        UpdateApkFiles.updatesDir(cacheDir).mkdirs()
        val part = UpdateApkFiles.partFile(cacheDir, version)
        val target = UpdateApkFiles.targetFile(cacheDir, version)

        var message = "APK 를 내려받지 못했습니다"
        repeat(attempts.coerceAtLeast(1)) { round ->
            try {
                val received = fetcher.download(url, part, expectedBytes, onProgress)
                if (expectedBytes > 0L && received != expectedBytes) {
                    throw IllegalStateException("내려받은 크기가 다릅니다 (${received} / ${expectedBytes})")
                }
                if (!UpdateApkFiles.isApk(part)) {
                    part.delete()
                    throw IllegalStateException("받은 파일이 APK 가 아닙니다")
                }
                if (!UpdateApkFiles.publish(part, target)) {
                    throw IllegalStateException("파일을 저장하지 못했습니다")
                }
                return Outcome.Ready(target)
            } catch (e: Exception) {
                message = e.message?.take(120) ?: e.javaClass.simpleName
                val last = round == attempts.coerceAtLeast(1) - 1
                if (!last) {
                    try {
                        Thread.sleep(1_000)
                    } catch (interrupted: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return Outcome.Failed(message)
                    }
                }
            }
        }
        return Outcome.Failed(message)
    }
}
