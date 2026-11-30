package com.ryujini.jiniphoto.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.IOException

/**
 * 갤러리 사진을 메모리에 맞게 읽고, EXIF 회전을 적용하고, API 용으로 줄입니다.
 */
object BitmapLoader {

    private const val TAG_ORIENTATION = ExifInterface.TAG_ORIENTATION

    fun load(context: Context, uri: Uri, maxDim: Int = 2048): Bitmap? {
        val resolver = context.contentResolver

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        } catch (e: IOException) {
            return null
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sample = Scaling.sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDim)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        var bitmap = try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: IOException) {
            null
        } ?: return null

        val orientation = try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }

        bitmap = applyOrientation(bitmap, orientation)
        return fitForApi(bitmap, maxDim)
    }

    fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (e: OutOfMemoryError) {
            bitmap
        }
    }

    /** 긴 변을 maxDim 이하로 줄인 사본. 이미 작으면 그대로 돌려줍니다. */
    fun fitForApi(bitmap: Bitmap, maxDim: Int = 1536): Bitmap {
        val (w, h) = Scaling.targetSize(bitmap.width, bitmap.height, maxDim)
        if (w == bitmap.width && h == bitmap.height) return bitmap
        return try {
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        } catch (e: OutOfMemoryError) {
            bitmap
        }
    }

    /** 사진 좌표 사각형(left, top, right, bottom)을 잘라 냅니다. */
    fun crop(bitmap: Bitmap, rect: IntArray?): Bitmap? {
        if (rect == null || rect.size < 4) return null
        val left = rect[0].coerceIn(0, bitmap.width - 1)
        val top = rect[1].coerceIn(0, bitmap.height - 1)
        val right = rect[2].coerceIn(left + 1, bitmap.width)
        val bottom = rect[3].coerceIn(top + 1, bitmap.height)
        if (right - left < 2 || bottom - top < 2) return null
        return try {
            Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
