package com.ryujini.jiniphoto.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 설정 화면의 "업데이트 확인" 기능.
 *
 * 1. `https://api.github.com/repos/ryujini/jini-photo/releases/latest` 를 읽어 새 버전인지 봅니다.
 * 2. 새 버전이면 릴리스 APK 를 `cacheDir/updates/` 로 내려받습니다.
 * 3. FileProvider 주소로 패키지 설치 화면을 엽니다(출처를 알 수 없는 앱 설치 허용 필요).
 */
class UpdateClient(private val context: Context) {

    data class Check(val info: Releases.Info?, val newer: Boolean, val error: String?)

    sealed interface Download {
        data class Done(val file: File) : Download
        data class Failed(val message: String) : Download
    }

    fun check(currentVersion: String): Check {
        return try {
            val text = read(
                Releases.API_LATEST,
                mapOf(
                    "Accept" to "application/vnd.github+json",
                    "User-Agent" to "JiniPhoto/$currentVersion (Android)"
                )
            )
            val info = Releases.parse(text)
            Check(
                info = info,
                newer = info != null && Releases.isNewer(info.version, currentVersion),
                error = if (info == null) "응답을 해석하지 못했습니다" else null
            )
        } catch (e: IOException) {
            Check(null, false, e.message?.take(120) ?: "네트워크 오류")
        } catch (e: Exception) {
            Check(null, false, e.message?.take(120) ?: e.javaClass.simpleName)
        }
    }

    private fun read(url: String, headers: Map<String, String>): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            requestMethod = "GET"
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    fun download(info: Releases.Info, onProgress: (Long, Long) -> Unit): Download {
        val url = info.apkUrl ?: return Download.Failed("릴리스에 APK 파일이 없습니다")
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val name = "jini-photo-v${info.version}.apk"
        val part = File(dir, "$name.part")
        val target = File(dir, name)

        return try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 60_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "JiniPhoto (Android)")
                setRequestProperty("Accept", "application/octet-stream")
                if (part.length() > 0L) setRequestProperty("Range", "bytes=${part.length()}-")
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299 && code != 206) {
                    return Download.Failed("APK 를 내려받지 못했습니다(HTTP $code)")
                }
                val startAt = if (code == 206) part.length() else 0L
                if (code == 200 && part.exists()) part.delete()
                val total = connection.contentLengthLong.takeIf { it > 0L }?.plus(startAt) ?: info.apkSize
                connection.inputStream.use { input ->
                    part.appendOutput().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var downloaded = startAt
                        var lastEmit = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 400L) {
                                lastEmit = now
                                onProgress(downloaded, total)
                            }
                        }
                        onProgress(downloaded, total)
                    }
                }
            } finally {
                runCatching { connection.disconnect() }
            }

            if (part.length() < MIN_APK_BYTES) {
                part.delete()
                return Download.Failed("받은 파일이 너무 작습니다. 릴리스 APK 를 확인해 주세요.")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            Download.Done(target)
        } catch (e: Exception) {
            Download.Failed("APK 내려받기 실패: ${e.message?.take(120) ?: e.javaClass.simpleName}")
        }
    }

    private fun File.appendOutput() = java.io.FileOutputStream(this, this.length() > 0L)

    fun cachedApk(info: Releases.Info): File? {
        val file = File(File(context.cacheDir, "updates"), "jini-photo-v${info.version}.apk")
        return file.takeIf { it.isFile && it.length() >= MIN_APK_BYTES }
    }

    /** 이미 출처를 알 수 없는 앱 설치를 허용했는지. */
    fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(): Intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}")
    )

    /** 패키지 설치 화면을 여는 인텐트. FileProvider 주소라 다른 앱에 파일이 새지 않습니다. */
    fun installIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    companion object {
        const val MIN_APK_BYTES = 1024L * 512L
    }
}
