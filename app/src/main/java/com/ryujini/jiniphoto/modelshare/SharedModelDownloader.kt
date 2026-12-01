package com.ryujini.jiniphoto.modelshare

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 공유 Gemma 모델을 처음 한 번만 내려받습니다.
 *
 * - `.part` 에 받고 끝나면 `.litertlm` 이름으로 바꿉니다.
 * - 진행률은 400ms 간격으로 알립니다.
 * - 실패해도 `.part` 는 남겨 두어 다음에 이어받습니다(Range 요청).
 */
class SharedModelDownloader(private val store: SharedModelStore) {

    sealed interface Event {
        data class Started(val fileName: String, val totalBytes: Long) : Event
        data class Progress(val downloaded: Long, val totalBytes: Long) : Event
        data class Done(val file: File, val bytes: Long) : Event
        data class Failed(val message: String) : Event
    }

    private val cancelled = AtomicBoolean(false)

    fun cancel() {
        cancelled.set(true)
    }

    fun download(url: String, preferredName: String?, onEvent: (Event) -> Unit) {
        val parsed = runCatching { URL(url.trim()) }.getOrNull()
        if (parsed == null || (parsed.protocol != "https" && parsed.protocol != "http")) {
            onEvent(Event.Failed("모델 주소가 올바르지 않습니다. https:// 로 시작하는 주소를 넣어 주세요."))
            return
        }

        val fileName = store.sanitize(
            preferredName?.takeIf { it.isNotBlank() }
                ?: parsed.path.substringAfterLast('/').takeIf { it.isNotBlank() }
                ?: SharedModelStore.DEFAULT_NAME
        )
        val part = store.partFileOf(fileName)
        var redirects = 0
        var currentUrl = url.trim()

        try {
            while (true) {
                if (cancelled.get()) return
                val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "JiniPhoto/1.1 (Android)")
                    setRequestProperty("Accept", "*/*")
                    if (part.length() > 0L) setRequestProperty("Range", "bytes=${part.length()}-")
                }
                try {
                    val code = connection.responseCode
                    if (code in REDIRECTS) {
                        val location = connection.getHeaderField("Location")
                        if (location.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                            onEvent(Event.Failed("모델 주소가 계속 다른 곳으로 넘어갑니다. 주소를 확인해 주세요."))
                            return
                        }
                        redirects++
                        currentUrl = URL(URL(currentUrl), location).toString()
                        continue
                    }
                    if (code == HttpURLConnection.HTTP_PARTIAL || code == HttpURLConnection.HTTP_OK) {
                        val startAt = if (code == HttpURLConnection.HTTP_OK) 0L else part.length()
                        if (code == HttpURLConnection.HTTP_OK && part.exists()) part.delete()
                        val total = connection.contentLengthLong.takeIf { it > 0L }?.plus(startAt) ?: -1L
                        onEvent(Event.Started(fileName, total))

                        connection.inputStream.use { input ->
                            part.outputStream().use { output ->
                                val buffer = ByteArray(BUFFER)
                                var downloaded = startAt
                                var lastEmit = 0L
                                while (true) {
                                    if (cancelled.get()) return
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    downloaded += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit >= PROGRESS_MS) {
                                        lastEmit = now
                                        onEvent(Event.Progress(downloaded, total))
                                    }
                                }
                                onEvent(Event.Progress(downloaded, total))
                            }
                        }

                        if (part.length() < SharedModelStore.MIN_BYTES) {
                            part.delete()
                            onEvent(Event.Failed("받은 파일이 너무 작습니다(${ModelShareSize.text(part.length())}). 모델 주소를 확인해 주세요."))
                            return
                        }
                        val target = store.fileOf(store.uniqueName(fileName))
                        if (target.exists()) target.delete()
                        if (!part.renameTo(target)) {
                            part.copyTo(target, overwrite = true)
                            part.delete()
                        }
                        store.registerLocal(target)
                        onEvent(Event.Done(target, target.length()))
                        return
                    }
                    if (code == 416) {
                        part.delete()
                        onEvent(Event.Failed("이어받기 위치가 맞지 않아 처음부터 다시 시도해 주세요."))
                        return
                    }
                    onEvent(Event.Failed("모델을 내려받지 못했습니다(HTTP $code). 주소를 확인해 주세요."))
                    return
                } finally {
                    runCatching { connection.disconnect() }
                }
            }
        } catch (e: IOException) {
            if (!cancelled.get()) {
                onEvent(
                    Event.Failed(
                        "네트워크 오류로 멈췄습니다: ${e.message?.take(160) ?: e.javaClass.simpleName}. " +
                            "받은 부분(${ModelShareSize.text(part.length())})은 남아 있어 다시 누르면 이어받습니다."
                    )
                )
            }
        } catch (e: Exception) {
            if (!cancelled.get()) {
                onEvent(Event.Failed("모델을 내려받지 못했습니다: ${e.message ?: e.javaClass.simpleName}"))
            }
        }
    }

    companion object {
        private const val BUFFER = 128 * 1024
        private const val PROGRESS_MS = 400L
        private const val MAX_REDIRECTS = 6
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)

        /** Gemma 4 E2B (LiteRT-LM). 지니 AI 허브와 같은 파일입니다. */
        const val DEFAULT_MODEL_URL =
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"

        const val DEFAULT_MODEL_NAME = "gemma-4-E2B-it.litertlm"
    }
}
