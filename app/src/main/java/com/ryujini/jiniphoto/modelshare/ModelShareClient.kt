package com.ryujini.jiniphoto.modelshare

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri

/**
 * 다른 지니 앱의 `*.modelshare` 창구를 차례로 조회해 이미 받아 둔 Gemma 모델을 찾습니다.
 * (같은 서명 키로 빌드된 앱만 열 수 있습니다.)
 *
 * 지니 앱마다 창구 모양이 두 가지라서 둘 다 읽습니다.
 *  - `/status` → `model_id, file_name, size_bytes, ready, version` (지니장기 · 일영 한글자막 · 지니포토)
 *  - `/models` → `name, size, mime` 목록 (지니브라우저, 일영 한글자막은 둘 다)
 * 파일은 `/model` 또는 `/model/<파일 이름>` 중 열리는 쪽으로 받습니다.
 */
class ModelShareClient(context: Context) {

    private val resolver: ContentResolver = context.applicationContext.contentResolver

    /** 이 앱을 뺀 다른 지니 앱들. */
    fun peerAuthorities(): List<String> =
        ModelShareContract.AUTHORITIES.filterNot { it == ModelShareContract.LOCAL_AUTHORITY }

    /** 한 앱의 모델 상태. `/status` 가 비어 있으면 `/models` 목록을 봅니다. 앱이 없거나 권한이 없으면 null. */
    fun query(authority: String): SharedModel? = readStatus(authority) ?: readListing(authority)

    /** `/status` 창구(한 줄)를 읽습니다. 준비되지 않았으면 null. */
    fun readStatus(authority: String): SharedModel? = try {
        resolver.query(Uri.parse(ModelShareContract.statusUri(authority)), null, null, null, null)
            ?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    val model = ModelShareContract.modelFromRow(authority, cursor.columnNames.toList(), rowOf(cursor))
                    model?.takeIf { it.ready && it.sizeBytes >= ModelShareContract.MIN_MODEL_BYTES }
                }
            }
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: Exception) {
        null
    }

    /**
     * `/models` 목록(지니브라우저 모양)을 읽어 모델로 쓸 만한 가장 큰 파일을 고릅니다.
     * 이 창구는 모델 id·준비 여부를 주지 않으므로 파일 이름에서 id 를 만들고 크기로 걸러 냅니다.
     */
    fun readListing(authority: String): SharedModel? = try {
        resolver.query(Uri.parse(ModelShareContract.modelsUri(authority)), null, null, null, null)
            ?.use { cursor ->
                val columns = cursor.columnNames.toList()
                var best: SharedModel? = null
                while (cursor.moveToNext()) {
                    val candidate = ModelShareContract.modelFromListingRow(authority, columns, rowOf(cursor))
                        ?: continue
                    val current = best
                    if (current == null || candidate.sizeBytes > current.sizeBytes) best = candidate
                }
                best
            }
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: Exception) {
        null
    }

    /** 준비된 모델을 가진 다른 앱들을 찾습니다. 먼저 찾은 순서대로. */
    fun scan(): List<SharedModel> = peerAuthorities().mapNotNull { query(it) }

    fun firstReady(): SharedModel? = scan().firstOrNull()

    /**
     * 다른 앱의 모델 파일을 엽니다. `/model` 이 먼저, 안 되면 `/model/<파일 이름>` 으로 시도합니다.
     */
    fun openModel(model: SharedModel): android.os.ParcelFileDescriptor? {
        val candidates = listOf(
            ModelShareContract.modelFileUri(model.authority, model.fileName),
            ModelShareContract.modelUri(model.authority, model.modelId),
            ModelShareContract.modelUri(model.authority, null),
        ).distinct()
        for (uri in candidates) {
            val descriptor = runCatching { resolver.openFileDescriptor(Uri.parse(uri), "r") }.getOrNull()
            if (descriptor != null) return descriptor
        }
        return null
    }

    /** 이 앱이 지금 다른 앱에 내줄 수 있는 모델(직접 가진 것 또는 빌려 온 것). */
    fun ownModel(store: SharedModelStore): SharedModel? = store.activeModel()

    private fun rowOf(cursor: Cursor): List<String?> =
        (0 until cursor.columnCount).map { index ->
            if (cursor.isNull(index)) null else cursor.getString(index)
        }
}
