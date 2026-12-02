package com.ryujini.jiniphoto.retouch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream

/**
 * 백그라운드 보정에 쓰는 임시 파일.
 *
 * 원본 사진은 `cacheDir/retouch/source.png`, 결과는 `cacheDir/retouch/result-<시각>.png` 에 둡니다.
 * (다른 앱이 읽을 수 없는 앱 전용 저장소이고, 결과 파일 이름이 실행마다 달라
 *  같은 결과를 두 번 올리는 일이 없습니다.)
 */
object RetouchStore {

    private const val DIR = "retouch"

    const val EXTRA_RESULT = "retouch_result_path"
    const val EXTRA_SOURCE = "retouch_source_path"

    fun dir(cacheDir: File): File = File(cacheDir, DIR).apply { mkdirs() }

    fun sourceFile(cacheDir: File): File = File(dir(cacheDir), "source.png")

    fun resultFile(cacheDir: File, stamp: Long = System.currentTimeMillis()): File =
        File(dir(cacheDir), "result-$stamp.png")

    /** 사진을 PNG 로 저장합니다(보정 손실 없이 서비스에 넘기려고). */
    fun write(bitmap: Bitmap, file: File): Boolean = try {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            output.flush()
        }
        file.isFile && file.length() > 0
    } catch (e: Exception) {
        false
    }

    /** 파일에서 사진을 읽습니다. 메모리를 아끼려고 큰 사진은 반으로 줄여 읽습니다. */
    fun read(file: File, maxDim: Int = 2600): Bitmap? {
        if (!file.isFile || file.length() <= 0L) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / sample > maxDim) sample *= 2
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            )
        } catch (e: Exception) {
            null
        }
    }

    /** 지난 결과 파일을 지웁니다(이번 결과와 원본은 남깁니다). */
    fun clearOldResults(cacheDir: File, keep: File? = null) {
        val files = dir(cacheDir).listFiles() ?: return
        for (file in files) {
            if (file.name.startsWith("result-") && file != keep) {
                runCatching { file.delete() }
            }
        }
    }
}
