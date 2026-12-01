package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.engine.inpaint.AutoDownloadPolicy
import com.ryujini.jiniphoto.engine.inpaint.HttpFetcher
import com.ryujini.jiniphoto.engine.inpaint.InpaintingFacade
import com.ryujini.jiniphoto.engine.inpaint.InpaintChoice
import com.ryujini.jiniphoto.engine.inpaint.LamaModelStore
import com.ryujini.jiniphoto.engine.inpaint.ModelDownload
import com.ryujini.jiniphoto.engine.inpaint.ModelInstaller
import com.ryujini.jiniphoto.engine.model.ModelAssets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 고화질 지우개(LaMa) 내려받기 규칙.
 *
 * - `.part` 에 받고, 크기와 SHA-256 이 맞을 때만 진짜 모델 이름으로 바꿉니다.
 * - 반쯤 받은 파일이나 다른 파일은 모델로 쓰이지 않습니다.
 * - 와이파이일 때만, 아직 없을 때만 조용히 시작합니다.
 */
class ModelInstallerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val modelBytes = "LAMA-MODEL-CONTENT".toByteArray()

    private fun zipOf(entry: String, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(entry))
            zip.write(content)
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    private fun specFor(zip: ByteArray, entry: String = LamaModelStore.SPEC.zipEntry!!): ModelDownload =
        ModelDownload(
            url = "https://example.com/fake.zip",
            zipEntry = entry,
            downloadBytes = zip.size.toLong(),
            modelBytes = modelBytes.size.toLong(),
            modelSha256 = ModelAssets.sha256(modelBytes)
        )

    private class FakeFetcher(private val payload: ByteArray) : HttpFetcher {
        var calls = 0
            private set

        override fun download(
            url: String,
            target: File,
            expectedBytes: Long,
            onProgress: (Long, Long) -> Unit
        ): Long {
            calls++
            FileOutputStream(target).use { it.write(payload) }
            onProgress(payload.size.toLong(), payload.size.toLong())
            return payload.size.toLong()
        }
    }

    private class ExplodingFetcher : HttpFetcher {
        override fun download(
            url: String,
            target: File,
            expectedBytes: Long,
            onProgress: (Long, Long) -> Unit
        ): Long = throw AssertionError("이미 모델이 있으면 내려받지 않아야 합니다")
    }

    @Test
    fun `압축을 풀어 검증한 뒤에만 모델 이름으로 바뀐다`() {
        val dir = tmp.newFolder("models")
        val zip = zipOf(LamaModelStore.SPEC.zipEntry!!, modelBytes)
        val progress = ArrayList<Long>()
        val subject = ModelInstaller(
            modelFile = File(dir, LamaModelStore.FILE_NAME),
            zipFile = File(dir, LamaModelStore.ZIP_NAME + ".part"),
            tflitePart = File(dir, LamaModelStore.FILE_NAME + ".part"),
            spec = specFor(zip),
            fetcher = FakeFetcher(zip)
        )

        val result = subject.install { done, _ -> progress.add(done) }

        assertTrue(result is ModelInstaller.Result.Ready)
        val model = File(dir, LamaModelStore.FILE_NAME)
        assertTrue("모델 파일이 생겼습니다", model.isFile)
        assertTrue("내용이 같습니다", modelBytes.contentEquals(model.readBytes()))
        assertFalse("압축 파일은 지웁니다", File(dir, LamaModelStore.ZIP_NAME + ".part").exists())
        assertFalse(".part 가 남으면 안 됩니다", File(dir, LamaModelStore.FILE_NAME + ".part").exists())
        assertTrue("진행률을 알려 줍니다", progress.isNotEmpty())
        assertTrue("받은 크기를 알려 줍니다", progress.last() > 0)
    }

    @Test
    fun `해시가 다르면 모델로 쓰지 않는다`() {
        val dir = tmp.newFolder("models-bad")
        val zip = zipOf(LamaModelStore.SPEC.zipEntry!!, "다른 파일".toByteArray())
        val subject = ModelInstaller(
            modelFile = File(dir, LamaModelStore.FILE_NAME),
            zipFile = File(dir, LamaModelStore.ZIP_NAME + ".part"),
            tflitePart = File(dir, LamaModelStore.FILE_NAME + ".part"),
            spec = specFor(zip),
            fetcher = FakeFetcher(zip)
        )

        val result = subject.install()

        assertTrue(result is ModelInstaller.Result.Failed)
        assertFalse("검증에 실패한 파일은 모델이 되지 않습니다", File(dir, LamaModelStore.FILE_NAME).exists())
        assertFalse(".part 도 남기지 않습니다", File(dir, LamaModelStore.FILE_NAME + ".part").exists())
    }

    @Test
    fun `압축 안에 모델이 없으면 실패로 알린다`() {
        val dir = tmp.newFolder("models-noentry")
        val zip = zipOf("readme.txt", modelBytes)
        val subject = ModelInstaller(
            modelFile = File(dir, LamaModelStore.FILE_NAME),
            zipFile = File(dir, LamaModelStore.ZIP_NAME + ".part"),
            tflitePart = File(dir, LamaModelStore.FILE_NAME + ".part"),
            spec = specFor(zip),
            fetcher = FakeFetcher(zip)
        )

        assertTrue(subject.install() is ModelInstaller.Result.Failed)
        assertFalse(File(dir, LamaModelStore.FILE_NAME).exists())
    }

    @Test
    fun `이미 받아 둔 모델이 있으면 다시 받지 않는다`() {
        val dir = tmp.newFolder("models-ready")
        File(dir, LamaModelStore.FILE_NAME).writeBytes(modelBytes)
        val zip = zipOf(LamaModelStore.SPEC.zipEntry!!, modelBytes)
        val subject = ModelInstaller(
            modelFile = File(dir, LamaModelStore.FILE_NAME),
            zipFile = File(dir, LamaModelStore.ZIP_NAME + ".part"),
            tflitePart = File(dir, LamaModelStore.FILE_NAME + ".part"),
            spec = specFor(zip),
            fetcher = ExplodingFetcher()
        )

        assertTrue(subject.isReady())
        assertTrue(subject.install() is ModelInstaller.Result.Ready)
    }

    @Test
    fun `LaMa 모델 주소와 크기는 실제 배포본과 맞춰져 있다`() {
        val spec = LamaModelStore.SPEC
        assertTrue("https 주소여야 합니다", spec.url.startsWith("https://"))
        assertTrue("zip 을 내려받습니다", spec.url.endsWith(".zip"))
        assertEquals("zip 안의 모델 파일", "lama_big_dft_512_fp16.tflite", spec.zipEntry)
        assertEquals(95_116_821L, spec.downloadBytes)
        assertEquals(103_629_376L, spec.modelBytes)
        assertEquals(64, spec.modelSha256.length)
        assertEquals(
            "c583378ab73b8639d26941d08b4a800071f310f8773867019d599390b394a81f",
            spec.modelSha256
        )
    }

    @Test
    fun `모델이 준비되면 LaMa 를, 아니면 내장 MI-GAN 을 고른다`() {
        assertEquals(InpaintChoice.LAMA, InpaintingFacade.choose(lamaReady = true))
        assertEquals(InpaintChoice.MIGAN, InpaintingFacade.choose(lamaReady = false))
        assertEquals("내장 MI-GAN", InpaintChoice.MIGAN.label)
        assertEquals("고화질 LaMa", InpaintChoice.LAMA.label)
    }

    @Test
    fun `와이파이이고 아직 없을 때만 조용히 내려받는다`() {
        assertTrue(AutoDownloadPolicy.shouldStart(ready = false, unmetered = true, alreadyRunning = false))
        assertFalse("이미 있으면 받지 않습니다", AutoDownloadPolicy.shouldStart(true, true, false))
        assertFalse("모바일 데이터로는 받지 않습니다", AutoDownloadPolicy.shouldStart(false, false, false))
        assertFalse("이미 받고 있으면 또 시작하지 않습니다", AutoDownloadPolicy.shouldStart(false, true, true))
    }
}
