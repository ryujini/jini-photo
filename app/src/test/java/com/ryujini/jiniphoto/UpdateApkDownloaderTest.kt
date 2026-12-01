package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.engine.inpaint.HttpFetcher
import com.ryujini.jiniphoto.update.UpdateApkDownloader
import com.ryujini.jiniphoto.update.UpdateApkFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 업데이트 APK 내려받기 규칙.
 *
 * - 받은 파일이 APK(크기·머리글)일 때만 진짜 이름으로 바꿉니다.
 * - 크기가 릴리스와 다르거나 서버가 실패하면 설치는 열지 않고, 한 번은 다시 시도합니다.
 * - 이미 다 받아 둔 파일이 있으면 다시 받지 않습니다.
 */
class UpdateApkDownloaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val payload: ByteArray = ByteArray((UpdateApkFiles.MIN_APK_BYTES + 32L).toInt()).apply {
        this[0] = 'P'.code.toByte()
        this[1] = 'K'.code.toByte()
        this[2] = 3
        this[3] = 4
        for (i in 4 until size) this[i] = (i % 251).toByte()
    }

    private class FakeFetcher(
        private val payload: ByteArray,
        private val failTimes: Int = 0,
        private val reportedSize: Long = payload.size.toLong(),
    ) : HttpFetcher {
        var calls = 0
            private set
        var lastProgress = 0L
            private set

        override fun download(
            url: String,
            target: File,
            expectedBytes: Long,
            onProgress: (Long, Long) -> Unit
        ): Long {
            calls++
            if (calls <= failTimes) throw IllegalStateException("서버 응답 500")
            target.parentFile?.mkdirs()
            target.writeBytes(payload)
            lastProgress = payload.size.toLong()
            onProgress(payload.size.toLong(), if (expectedBytes > 0) expectedBytes else payload.size.toLong())
            return reportedSize
        }
    }

    private fun downloader(fetcher: HttpFetcher, attempts: Int = 2) =
        UpdateApkDownloader(fetcher = fetcher, attempts = attempts)

    @Test
    fun `다 받으면 APK 이름으로 바뀌고 진행률을 알린다`() {
        val fetcher = FakeFetcher(payload)
        var progress = -1L
        val outcome = downloader(fetcher).download(
            url = "https://example.com/jini-photo.apk",
            cacheDir = tmp.root,
            version = "1.1.2",
            expectedBytes = payload.size.toLong()
        ) { done, _ -> progress = done }

        assertTrue(outcome is UpdateApkDownloader.Outcome.Ready)
        val file = (outcome as UpdateApkDownloader.Outcome.Ready).file
        assertEquals("jini-photo-v1.1.2.apk", file.name)
        assertTrue(UpdateApkFiles.isApk(file))
        assertFalse(UpdateApkFiles.partFile(tmp.root, "1.1.2").exists())
        assertEquals(payload.size.toLong(), progress)
        assertEquals(1, fetcher.calls)
    }

    @Test
    fun `크기가 릴리스와 다르면 설치하지 않는다`() {
        val fetcher = FakeFetcher(payload)
        val outcome = downloader(fetcher).download(
            url = "https://example.com/jini-photo.apk",
            cacheDir = tmp.root,
            version = "1.1.2",
            expectedBytes = payload.size.toLong() + 1L
        )

        assertTrue(outcome is UpdateApkDownloader.Outcome.Failed)
        assertFalse(UpdateApkFiles.targetFile(tmp.root, "1.1.2").exists())
    }

    @Test
    fun `한 번 실패해도 이어서 다시 받는다`() {
        val fetcher = FakeFetcher(payload, failTimes = 1)
        val outcome = downloader(fetcher, attempts = 2).download(
            url = "https://example.com/jini-photo.apk",
            cacheDir = tmp.root,
            version = "1.1.2",
            expectedBytes = payload.size.toLong()
        )

        assertTrue(outcome is UpdateApkDownloader.Outcome.Ready)
        assertEquals(2, fetcher.calls)
    }

    @Test
    fun `이미 받아 둔 APK 가 있으면 다시 받지 않는다`() {
        val dir = UpdateApkFiles.updatesDir(tmp.root).apply { mkdirs() }
        File(dir, "jini-photo-v1.1.2.apk").writeBytes(payload)
        val fetcher = FakeFetcher(payload)

        val outcome = downloader(fetcher).download(
            url = "https://example.com/jini-photo.apk",
            cacheDir = tmp.root,
            version = "1.1.2",
            expectedBytes = payload.size.toLong()
        )

        assertTrue(outcome is UpdateApkDownloader.Outcome.Ready)
        assertEquals(0, fetcher.calls)
    }
}
