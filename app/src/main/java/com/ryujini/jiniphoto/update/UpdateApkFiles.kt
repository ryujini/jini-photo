package com.ryujini.jiniphoto.update

import java.io.File
import java.io.FileInputStream

/**
 * 새 버전 APK 를 앱 전용 저장소(`cacheDir/updates/`)에 두고 확인하는 규칙.
 *
 * - 내려받는 동안에는 `....apk.part` 로만 저장합니다.
 * - 크기와 ZIP(APK) 머리글을 확인한 뒤에만 진짜 이름(`jini-photo-vX.Y.Z.apk`)으로 바꿉니다.
 *   그래서 도중에 앱이 꺼지거나 인터넷이 끊겨도 반쯤 받은 파일을 설치 화면에 넘기지 않습니다.
 * - 앱 전용 저장소라 다른 앱이 읽을 수 없고, 설치 화면에는 FileProvider 주소로만 넘깁니다.
 */
object UpdateApkFiles {

    /** 이보다 작으면 APK 가 아니라 오류 페이지를 받은 것으로 봅니다. */
    const val MIN_APK_BYTES = 512L * 1024L

    private const val DIR_NAME = "updates"

    fun updatesDir(cacheDir: File): File = File(cacheDir, DIR_NAME)

    fun fileName(version: String): String = "jini-photo-v$version.apk"

    fun targetFile(cacheDir: File, version: String): File =
        File(updatesDir(cacheDir), fileName(version))

    fun partFile(cacheDir: File, version: String): File =
        File(updatesDir(cacheDir), fileName(version) + ".part")

    /** 다 받아 둔 APK. 없거나 깨졌으면 null. */
    fun readyFile(cacheDir: File, version: String): File? =
        targetFile(cacheDir, version).takeIf { isApk(it) }

    /** 크기와 ZIP 머리글(PK\u0003\u0004)을 보고 진짜 APK 인지 확인합니다. */
    fun isApk(file: File): Boolean {
        if (!file.isFile || file.length() < MIN_APK_BYTES) return false
        val head = ByteArray(4)
        return try {
            FileInputStream(file).use { input ->
                if (input.read(head) != 4) return false
            }
            head[0] == 'P'.code.toByte() &&
                head[1] == 'K'.code.toByte() &&
                head[2] == 3.toByte() &&
                head[3] == 4.toByte()
        } catch (e: Exception) {
            false
        }
    }

    /** 받은 양/전체 → 0~100. 전체를 모르면 -1. */
    fun percent(done: Long, total: Long): Int =
        if (total <= 0L) -1 else ((done * 100L) / total).toInt().coerceIn(0, 100)

    /** `.part` 를 진짜 이름으로 바꿉니다. 실패하면 target 을 남기지 않습니다. */
    fun publish(part: File, target: File): Boolean {
        target.delete()
        if (part.renameTo(target)) return true
        return try {
            part.copyTo(target, overwrite = true)
            part.delete()
            true
        } catch (e: Exception) {
            target.delete()
            false
        }
    }
}
