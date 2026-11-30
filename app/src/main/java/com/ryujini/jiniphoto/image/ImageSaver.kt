package com.ryujini.jiniphoto.image

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * 편집한 사진을 갤러리(MediaStore)에 저장하고, 공유용 Uri 를 만듭니다.
 */
object ImageSaver {

    private const val ALBUM = "지니포토"

    data class SaveResult(val uri: Uri? = null, val error: String? = null) {
        val ok: Boolean get() = uri != null && error == null
    }

    fun saveToGallery(context: Context, bitmap: Bitmap, quality: Int = 95): SaveResult {
        val name = "jini_photo_${System.currentTimeMillis()}.jpg"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveWithMediaStore(context, bitmap, name, quality)
        } else {
            saveToPublicPictures(context, bitmap, name, quality)
        }
    }

    private fun saveWithMediaStore(
        context: Context,
        bitmap: Bitmap,
        name: String,
        quality: Int
    ): SaveResult {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val uri = try {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        } catch (e: Exception) {
            null
        } ?: return SaveResult(error = "갤러리 항목을 만들지 못했습니다")

        return try {
            val stream = resolver.openOutputStream(uri)
                ?: return SaveResult(error = "파일을 열지 못했습니다")
            stream.use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }

            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            SaveResult(uri = uri)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            SaveResult(error = e.message ?: "저장 중 오류")
        }
    }

    @Suppress("DEPRECATION")
    private fun saveToPublicPictures(
        context: Context,
        bitmap: Bitmap,
        name: String,
        quality: Int
    ): SaveResult {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            ALBUM
        )
        if (!dir.exists() && !dir.mkdirs()) {
            return SaveResult(error = "사진 폴더를 만들지 못했습니다")
        }
        val file = File(dir, name)
        return try {
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
            MediaScannerConnection.scanFile(
                context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null
            )
            SaveResult(uri = Uri.fromFile(file))
        } catch (e: IOException) {
            SaveResult(error = e.message ?: "저장 중 오류")
        }
    }

    /** 공유 시트에 넘길 cache 파일 Uri (FileProvider). */
    fun shareUri(context: Context, bitmap: Bitmap): Uri? {
        return try {
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            val file = File(dir, "jini_photo_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
        } catch (e: Exception) {
            null
        }
    }
}
