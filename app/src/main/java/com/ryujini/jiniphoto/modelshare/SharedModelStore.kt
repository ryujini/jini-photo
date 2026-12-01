package com.ryujini.jiniphoto.modelshare

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * 이 앱이 가진(또는 다른 앱에서 빌려 온) Gemma 모델 상태.
 *
 * - 직접 가진 모델: `filesDir/modelshare/<파일 이름>` 에 두고 다른 앱에 내줍니다.
 * - 빌려 온 모델: 파일을 복사하지 않고 "어느 앱의 어떤 모델"인지만 기억합니다.
 *   모델 파일은 수 GB 라서 앱마다 사본을 만들면 저장 공간이 금방 동납니다.
 */
class SharedModelStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun dir(): File = File(appContext.filesDir, DIR_NAME).apply { if (!isDirectory) mkdirs() }

    fun fileOf(fileName: String): File = File(dir(), fileName)

    fun partFileOf(fileName: String): File = File(dir(), "$fileName$PART_SUFFIX")

    /** 이 앱이 직접 가진 모델 파일. 없으면 null. */
    fun localFile(): File? {
        val name = prefs.getString(KEY_FILE_NAME, null)?.takeIf { it.isNotBlank() } ?: return null
        val file = fileOf(name)
        return file.takeIf { it.isFile && it.length() >= MIN_BYTES }
    }

    fun localModel(): SharedModel? {
        val file = localFile() ?: return null
        return SharedModel(
            authority = ModelShareContract.LOCAL_AUTHORITY,
            modelId = prefs.getString(KEY_MODEL_ID, null)?.takeIf { it.isNotBlank() }
                ?: file.name.substringBeforeLast('.'),
            fileName = file.name,
            sizeBytes = file.length(),
            ready = true,
            version = prefs.getString(KEY_VERSION, "").orEmpty(),
        )
    }

    /** 다른 앱에서 빌려 온 모델. */
    fun linkedModel(): SharedModel? {
        val authority = prefs.getString(KEY_LINK_AUTHORITY, null)?.takeIf { it.isNotBlank() }
            ?: return null
        val id = prefs.getString(KEY_LINK_MODEL_ID, null)?.takeIf { it.isNotBlank() } ?: return null
        return SharedModel(
            authority = authority,
            modelId = id,
            fileName = prefs.getString(KEY_LINK_FILE_NAME, "").orEmpty(),
            sizeBytes = prefs.getLong(KEY_LINK_SIZE, 0L),
            ready = true,
            version = prefs.getString(KEY_LINK_VERSION, "").orEmpty(),
        )
    }

    /** 지금 쓸 수 있는 모델: 직접 가진 것 → 빌려 온 것 순서. */
    fun activeModel(): SharedModel? = localModel() ?: linkedModel()

    fun setLinked(model: SharedModel) {
        prefs.edit()
            .putString(KEY_LINK_AUTHORITY, model.authority)
            .putString(KEY_LINK_MODEL_ID, model.modelId)
            .putString(KEY_LINK_FILE_NAME, model.fileName)
            .putLong(KEY_LINK_SIZE, model.sizeBytes)
            .putString(KEY_LINK_VERSION, model.version)
            .apply()
    }

    fun clearLinked() {
        prefs.edit()
            .remove(KEY_LINK_AUTHORITY)
            .remove(KEY_LINK_MODEL_ID)
            .remove(KEY_LINK_FILE_NAME)
            .remove(KEY_LINK_SIZE)
            .remove(KEY_LINK_VERSION)
            .apply()
    }

    /** 내려받거나 가져온 파일을 이 앱의 공유 모델로 등록합니다. */
    fun registerLocal(movedFile: File, version: String = "") {
        val file = if (movedFile.parentFile?.absolutePath == dir().absolutePath) {
            movedFile
        } else {
            val target = fileOf(sanitize(movedFile.name))
            if (target.exists()) target.delete()
            if (!movedFile.renameTo(target)) {
                movedFile.copyTo(target, overwrite = true)
                movedFile.delete()
            }
            target
        }
        prefs.edit()
            .putString(KEY_FILE_NAME, file.name)
            .putString(KEY_MODEL_ID, file.name.substringBeforeLast('.'))
            .putString(KEY_VERSION, version)
            .apply()
        clearLinked()
    }

    fun importStream(input: InputStream, fileName: String, version: String = ""): File {
        val target = fileOf(uniqueName(sanitize(fileName)))
        val tmp = File(target.absolutePath + IMPORT_SUFFIX)
        try {
            input.use { source -> tmp.outputStream().use { sink -> source.copyTo(sink, COPY_BUFFER) } }
            if (tmp.length() < MIN_BYTES) {
                throw IOException("받은 파일이 너무 작습니다(${ModelShareSize.text(tmp.length())}). 모델 파일이 맞는지 확인해 주세요.")
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
        registerLocal(target, version)
        return target
    }

    fun deleteLocal(): Boolean {
        val file = localFile() ?: return false
        file.delete()
        prefs.edit().remove(KEY_FILE_NAME).remove(KEY_MODEL_ID).remove(KEY_VERSION).apply()
        return true
    }

    fun bytesOnDisk(): Long =
        dir().listFiles()?.filter { it.isFile && !it.name.endsWith(PART_SUFFIX) }?.sumOf { it.length() } ?: 0L

    fun sanitize(raw: String): String {
        val name = raw.substringAfterLast('/').substringAfterLast('\\').trim()
            .map { if (it.isISOControl() || it in ILLEGAL_NAME_CHARS) '_' else it }
            .joinToString("")
            .trim('.')
        return name.takeIf { it.isNotBlank() && it != "." && it != ".." }?.take(MAX_NAME) ?: DEFAULT_NAME
    }

    fun uniqueName(name: String): String {
        if (!fileOf(name).exists()) return name
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var n = 2
        while (n < 500) {
            val candidate = if (ext.isEmpty()) "$base-$n" else "$base-$n.$ext"
            if (!fileOf(candidate).exists()) return candidate
            n++
        }
        return "$base-${System.currentTimeMillis()}"
    }

    /** 다른 앱의 모델을 이 앱에서 열 수 있는 content:// 주소. */
    fun linkedUri(): String? {
        val linked = linkedModel() ?: return null
        return ModelShareContract.modelFileUri(linked.authority, linked.fileName)
    }

    companion object {
        private const val PREFS_NAME = "jiniphoto_modelshare"
        private const val KEY_FILE_NAME = "local_file_name"
        private const val KEY_MODEL_ID = "local_model_id"
        private const val KEY_VERSION = "local_version"
        private const val KEY_LINK_AUTHORITY = "link_authority"
        private const val KEY_LINK_MODEL_ID = "link_model_id"
        private const val KEY_LINK_FILE_NAME = "link_file_name"
        private const val KEY_LINK_SIZE = "link_size"
        private const val KEY_LINK_VERSION = "link_version"

        const val DIR_NAME = "modelshare"
        const val PART_SUFFIX = ".part"
        const val IMPORT_SUFFIX = ".importing"
        const val COPY_BUFFER = 256 * 1024
        const val MIN_BYTES = 1024L * 1024L
        const val MAX_NAME = 96
        const val DEFAULT_NAME = "gemma-4-E2B-it.litertlm"

        private val ILLEGAL_NAME_CHARS = charArrayOf(':', '*', '?', '"', '<', '>', '|')
    }
}
