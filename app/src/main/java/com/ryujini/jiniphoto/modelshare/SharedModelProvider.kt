package com.ryujini.jiniphoto.modelshare

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.ryujini.jiniphoto.BuildConfig
import java.io.FileNotFoundException

/**
 * 다른 지니 앱에 Gemma 4 모델을 내주는 창구.
 *
 * 매니페스트의 `android:permission="com.ryujini.permission.JINI_MODEL_SHARE"`
 * (protectionLevel="signature") 때문에 같은 서명 키로 빌드된 지니 앱만 읽을 수 있습니다.
 * 파일을 복사하지 않고 읽기 전용 파일 서술자로 넘겨 저장 공간을 아낍니다.
 * 이 앱이 다른 앱의 모델을 빌려 쓰는 중이면 그 앱의 서술자를 그대로 전달합니다.
 */
class SharedModelProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    private fun store(): SharedModelStore {
        val ctx = context ?: throw IllegalStateException("ContentProvider 가 아직 준비되지 않았습니다")
        return SharedModelStore(ctx)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val request = ModelShareContract.parse(
            authority = uri.authority,
            segments = uri.pathSegments,
            id = uri.getQueryParameter(ModelShareContract.QUERY_ID)
        )
        return when (request) {
            is ModelShareContract.Request.Status -> statusCursor(projection)
            is ModelShareContract.Request.Listing -> listingCursor(projection)
            is ModelShareContract.Request.ModelFile -> throw IllegalArgumentException(
                "모델 파일은 openFile() 로 읽습니다: ${ModelShareContract.modelUri(uri.authority ?: "", request.id)}"
            )
        }
    }

    private fun statusCursor(projection: Array<out String>?): Cursor {
        val columns = projection?.toList() ?: ModelShareContract.COLUMNS.toList()
        val cursor = MatrixCursor(columns.toTypedArray(), 1)
        val model = store().activeModel()
        val version = BuildConfig.VERSION_NAME

        if (model == null) {
            cursor.addRow(ModelShareContract.rowValues(
                ModelShareContract.snapshotRow("", "", 0L, false),
                version,
                columns.toTypedArray()
            ))
        } else {
            cursor.addRow(ModelShareContract.rowValues(
                ModelShareContract.snapshotRow(model.modelId, model.fileName, model.sizeBytes, model.ready),
                version,
                columns.toTypedArray()
            ))
        }
        return cursor
    }

    /**
     * 지니브라우저 창구와 같은 모양의 목록(`name, size, mime`).
     * 그쪽 앱은 `/status` 를 모르고 이 목록만 읽기 때문에 같이 내줍니다.
     */
    private fun listingCursor(projection: Array<out String>?): Cursor {
        val columns = projection?.takeIf { it.isNotEmpty() }?.toList()
            ?: ModelShareContract.LISTING_COLUMNS.toList()
        val cursor = MatrixCursor(columns.toTypedArray())
        val model = store().activeModel() ?: return cursor
        val row = arrayOfNulls<Any>(columns.size)
        for ((index, column) in columns.withIndex()) {
            row[index] = when (column) {
                ModelShareContract.COL_NAME -> model.fileName
                ModelShareContract.COL_SIZE -> model.sizeBytes
                ModelShareContract.COL_MIME -> ModelShareContract.mimeOf(model.fileName)
                ModelShareContract.COL_MODEL_ID -> model.modelId
                ModelShareContract.COL_READY -> ModelShareContract.READY_YES
                ModelShareContract.COL_VERSION -> BuildConfig.VERSION_NAME
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    /** 모델 파일 이름으로 MIME 을 고릅니다(계약과 같은 규칙). */
    private fun mimeOf(fileName: String): String = ModelShareContract.mimeOf(fileName)

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val request = ModelShareContract.parse(
            authority = uri.authority,
            segments = uri.pathSegments,
            id = uri.getQueryParameter(ModelShareContract.QUERY_ID)
        )
        if (request !is ModelShareContract.Request.ModelFile) {
            throw FileNotFoundException("모델 파일 경로만 열 수 있습니다: $uri")
        }
        if (mode != "r" && mode != "rt") {
            throw IllegalArgumentException("읽기 전용(\"r\")으로만 열 수 있습니다: $mode")
        }

        val store = store()
        val local = store.localModel()
        if (local != null && matchesId(request.id, local)) {
            return ParcelFileDescriptor.open(store.fileOf(local.fileName), ParcelFileDescriptor.MODE_READ_ONLY)
        }

        val linked = store.linkedModel()
        if (linked != null && matchesId(request.id, linked)) {
            val resolver = context?.contentResolver
                ?: throw FileNotFoundException("모델을 읽을 수 없습니다")
            return openPeerModel(resolver, linked)
        }

        throw FileNotFoundException("지니포토에 공유할 모델이 없습니다. 설정에서 모델을 받아 주세요.")
    }

    /** id 를 주지 않았거나, 모델 id·파일 이름 중 하나와 같으면 그 모델입니다. */
    private fun matchesId(id: String?, model: SharedModel): Boolean =
        id == null || id == model.modelId || id == model.fileName

    /**
     * 빌려 온 모델은 동생 앱들의 창구를 그대로 넘겨 줍니다.
     * 앱마다 창구 모양이 달라서 `/model/<파일 이름>` → `/model?id=` → `/model` 순서로 시도합니다.
     */
    private fun openPeerModel(
        resolver: android.content.ContentResolver,
        linked: SharedModel,
    ): ParcelFileDescriptor {
        val candidates = listOf(
            ModelShareContract.modelFileUri(linked.authority, linked.fileName),
            ModelShareContract.modelUri(linked.authority, linked.modelId),
            ModelShareContract.modelUri(linked.authority, null),
        ).distinct()
        for (uri in candidates) {
            val descriptor = runCatching { resolver.openFileDescriptor(Uri.parse(uri), "r") }.getOrNull()
            if (descriptor != null) return descriptor
        }
        throw FileNotFoundException("빌려 온 모델을 열지 못했습니다: ${linked.fileName}")
    }

    override fun getType(uri: Uri): String = when (
        ModelShareContract.parse(uri.authority, uri.pathSegments, uri.getQueryParameter(ModelShareContract.QUERY_ID))
    ) {
        is ModelShareContract.Request.Status -> MIME_ITEM
        is ModelShareContract.Request.Listing -> MIME_DIR
        is ModelShareContract.Request.ModelFile -> mimeOf(uri.lastPathSegment.orEmpty())
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("공유 모델은 읽기 전용입니다")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("공유 모델은 읽기 전용입니다")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = throw UnsupportedOperationException("공유 모델은 읽기 전용입니다")

    companion object {
        const val MIME_ITEM = "vnd.android.cursor.item/vnd.ryujini.gemma"
        const val MIME_DIR = "vnd.android.cursor.dir/vnd.ryujini.model"
    }
}
