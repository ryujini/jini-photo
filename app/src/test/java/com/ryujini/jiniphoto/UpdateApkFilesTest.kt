package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.update.UpdateApkFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 업데이트 APK 파일 규칙.
 *
 * - `.part` 로 받아 두고, 크기와 ZIP(APK) 머리글이 맞을 때만 진짜 이름으로 바꿉니다.
 * - 반쯤 받은 파일이나 오류 페이지(HTML)는 APK 로 인정하지 않습니다.
 */
class UpdateApkFilesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun fakeApk(name: String, size: Long = UpdateApkFiles.MIN_APK_BYTES + 10L): File {
        val file = File(tmp.root, name)
        val bytes = ByteArray(size.toInt())
        bytes[0] = 'P'.code.toByte()
        bytes[1] = 'K'.code.toByte()
        bytes[2] = 3
        bytes[3] = 4
        file.writeBytes(bytes)
        return file
    }

    @Test
    fun `파일 이름은 버전으로 만든다`() {
        assertEquals("jini-photo-v1.2.3.apk", UpdateApkFiles.fileName("1.2.3"))
        assertEquals(
            File(UpdateApkFiles.updatesDir(tmp.root), "jini-photo-v1.2.3.apk"),
            UpdateApkFiles.targetFile(tmp.root, "1.2.3")
        )
        assertEquals("jini-photo-v1.2.3.apk.part", UpdateApkFiles.partFile(tmp.root, "1.2.3").name)
    }

    @Test
    fun `받은 비율`() {
        assertEquals(0, UpdateApkFiles.percent(0, 100))
        assertEquals(50, UpdateApkFiles.percent(50, 100))
        assertEquals(100, UpdateApkFiles.percent(100, 100))
        assertEquals(100, UpdateApkFiles.percent(120, 100))
        assertEquals(-1, UpdateApkFiles.percent(10, 0))
        assertEquals(-1, UpdateApkFiles.percent(10, -1))
    }

    @Test
    fun `APK 머리글과 크기를 확인한다`() {
        assertTrue(UpdateApkFiles.isApk(fakeApk("good.apk")))

        val tiny = File(tmp.root, "tiny.apk").apply { writeBytes(byteArrayOf(0x50, 0x4B, 3, 4)) }
        assertFalse(UpdateApkFiles.isApk(tiny))

        val html = File(tmp.root, "html.apk").apply {
            writeBytes(ByteArray((UpdateApkFiles.MIN_APK_BYTES + 10L).toInt()) { '<'.code.toByte() })
        }
        assertFalse(UpdateApkFiles.isApk(html))

        assertFalse(UpdateApkFiles.isApk(File(tmp.root, "none.apk")))
    }

    @Test
    fun `part 를 진짜 이름으로 바꾸고 기존 파일을 덮어쓴다`() {
        val part = fakeApk("update.apk.part")
        val target = File(tmp.root, "update.apk").apply { writeBytes(ByteArray(16)) }

        assertTrue(UpdateApkFiles.publish(part, target))
        assertFalse(part.exists())
        assertTrue(UpdateApkFiles.isApk(target))
    }

    @Test
    fun `다 받은 APK 만 쓴다`() {
        val dir = UpdateApkFiles.updatesDir(tmp.root).apply { mkdirs() }
        File(dir, "jini-photo-v2.0.0.apk.part").writeBytes(ByteArray(8))

        assertNull(UpdateApkFiles.readyFile(tmp.root, "2.0.0"))

        val done = fakeApk("updates/jini-photo-v2.0.0.apk")
        assertNotNull(done)
        assertNotNull(UpdateApkFiles.readyFile(tmp.root, "2.0.0"))
    }
}
