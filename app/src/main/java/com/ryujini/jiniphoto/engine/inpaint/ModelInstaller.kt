package com.ryujini.jiniphoto.engine.inpaint

import java.io.File
import java.security.MessageDigest

/**
 * 모델 내려받기 → 압축 풀기 → 검증 → 이름 바꾸기.
 *
 * `.part` 에 받고, 크기와 SHA-256 이 명세와 같을 때만 진짜 모델 파일 이름으로 바꿉니다.
 * 그래서 내려받는 중에 앱이 꺼지거나 와이파이가 끊겨도, 반쯤 받은 파일이 모델로 쓰이지 않습니다.
 */
class ModelInstaller(
    private val modelFile: File,
    private val zipFile: File,
    private val tflitePart: File,
    private val spec: ModelDownload,
    private val fetcher: HttpFetcher = UrlConnectionFetcher()
) {

    sealed class Result {
        data class Ready(val file: File) : Result()
        data class Failed(val message: String) : Result()
    }

    fun isReady(): Boolean = modelFile.isFile && modelFile.length() == spec.modelBytes

    /** [onProgress] (받은 바이트, 전체 바이트) */
    fun install(onProgress: (Long, Long) -> Unit = { _, _ -> }): Result {
        if (isReady()) return Result.Ready(modelFile)
        modelFile.parentFile?.mkdirs()

        return try {
            if (spec.zipEntry == null) {
                fetchInto(zipFile, onProgress)
                verifyAndPublish(zipFile)
            } else {
                fetchInto(zipFile, onProgress)
                if (zipFile.length() != spec.downloadBytes) {
                    return Result.Failed("내려받은 크기가 다릅니다 (${zipFile.length()} / ${spec.downloadBytes})")
                }
                if (!ZipExtract.extractEntry(zipFile, spec.zipEntry, tflitePart)) {
                    zipFile.delete()
                    return Result.Failed("압축 안에서 모델 파일을 찾지 못했습니다")
                }
                val result = verifyAndPublish(tflitePart)
                if (result is Result.Ready) zipFile.delete()
                result
            }
        } catch (e: Exception) {
            Result.Failed(e.message ?: "내려받지 못했습니다")
        }
    }

    private fun fetchInto(target: File, onProgress: (Long, Long) -> Unit) {
        val received = fetcher.download(spec.url, target, spec.downloadBytes, onProgress)
        if (received != spec.downloadBytes) {
            throw IllegalStateException("내려받은 크기가 다릅니다 ($received / ${spec.downloadBytes})")
        }
    }

    private fun verifyAndPublish(file: File): Result {
        if (file.length() != spec.modelBytes) {
            file.delete()
            return Result.Failed("모델 크기가 다릅니다 (${file.length()} / ${spec.modelBytes})")
        }
        val digest = sha256(file)
        if (!digest.equals(spec.modelSha256, ignoreCase = true)) {
            file.delete()
            return Result.Failed("모델 해시가 다릅니다")
        }
        if (file != modelFile) {
            if (modelFile.exists()) modelFile.delete()
            if (!file.renameTo(modelFile)) {
                file.copyTo(modelFile, overwrite = true)
                file.delete()
            }
        }
        return Result.Ready(modelFile)
    }

    companion object {
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            val bytes = digest.digest()
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) sb.append(String.format("%02x", b))
            return sb.toString()
        }
    }
}
