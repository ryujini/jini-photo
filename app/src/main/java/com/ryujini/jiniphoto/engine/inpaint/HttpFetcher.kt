package com.ryujini.jiniphoto.engine.inpaint

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** 파일을 내려받는 방법. 테스트에서 가짜 구현으로 바꿔 끼웁니다. */
interface HttpFetcher {
    /**
     * [url] 을 [target] 에 내려받습니다.
     * 이미 받아 둔 [target] 이 있으면 이어받기를 시도합니다.
     * [onProgress] 로 (받은 바이트, 전체 바이트) 를 알립니다. 전체를 모르면 0.
     */
    fun download(url: String, target: File, expectedBytes: Long, onProgress: (Long, Long) -> Unit): Long
}

/** 실제 HTTP 내려받기. 와이파이에서 조용히 받는 데 씁니다. */
class UrlConnectionFetcher(
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 30_000,
    private val userAgent: String = "jini-photo (Android)"
) : HttpFetcher {

    override fun download(
        url: String,
        target: File,
        expectedBytes: Long,
        onProgress: (Long, Long) -> Unit
    ): Long {
        var received = if (target.isFile) target.length() else 0L
        var connection = open(url, received)
        var response = connection.responseCode

        // 서버가 이어받기를 지원하지 않으면 처음부터 다시 받습니다.
        if (received > 0 && response != HttpURLConnection.HTTP_PARTIAL) {
            target.delete()
            received = 0L
            connection.disconnect()
            connection = open(url, 0)
            response = connection.responseCode
        }

        if (response !in 200..299) {
            connection.disconnect()
            throw IllegalStateException("서버 응답 $response")
        }

        val total = when {
            response == HttpURLConnection.HTTP_PARTIAL -> received + connection.contentLengthLong.coerceAtLeast(0)
            else -> connection.contentLengthLong.coerceAtLeast(0)
        }.let { if (it > 0) it else expectedBytes }

        try {
            connection.inputStream.use { input ->
                FileOutputStream(target, received > 0).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = received
                    onProgress(done, total)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        onProgress(done, total)
                    }
                    output.flush()
                    return done
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String, from: Long): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = connectTimeoutMs
        connection.readTimeout = readTimeoutMs
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", userAgent)
        if (from > 0) connection.setRequestProperty("Range", "bytes=$from-")
        return connection
    }
}

/** zip 안의 모델 파일 하나를 꺼냅니다. */
object ZipExtract {

    fun extractEntry(zipFile: File, entryName: String, target: File): Boolean {
        java.util.zip.ZipFile(zipFile).use { zip ->
            val entry = zip.getEntry(entryName) ?: zip.entries().asSequence()
                .firstOrNull { !it.isDirectory && it.name.endsWith(entryName.substringAfterLast('/')) }
                ?: return false
            val input = zip.getInputStream(entry)
            return copy(input, target)
        }
    }

    private fun copy(input: InputStream, target: File): Boolean = input.use { source ->
        FileOutputStream(target, false).use { output ->
            source.copyTo(output, 128 * 1024)
            output.flush()
        }
        true
    }
}
