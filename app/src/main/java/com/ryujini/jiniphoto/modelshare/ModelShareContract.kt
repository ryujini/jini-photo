package com.ryujini.jiniphoto.modelshare

/**
 * 지니 앱끼리 Gemma 4 모델 파일을 나눠 쓰는 ContentProvider 계약.
 *
 * 네 앱이 모두 같은 서명 키(`jini-apps-release.p12`)로 빌드되므로
 * `com.ryujini.permission.JINI_MODEL_SHARE`(protectionLevel="signature") 를 함께 갖습니다.
 *
 * 읽는 쪽(다른 지니 앱):
 * ```
 * contentResolver.query(
 *     "content://com.ryujini.jiniphoto.modelshare/status".toUri(),
 *     null, null, null, null
 * )?.use { c -> /* model_id, file_name, size_bytes, ready, version */ }
 *
 * contentResolver.openFileDescriptor(
 *     "content://com.ryujini.jiniphoto.modelshare/model".toUri(), "r"
 * )?.use { pfd -> /* 사본 없이 읽기 전용 파일 서술자로 그대로 사용 */ }
 * ```
 * 안드로이드 클래스에 기대지 않아 JVM 단위 테스트에서 계약을 확인합니다.
 */
object ModelShareContract {

    const val PERMISSION = "com.ryujini.permission.JINI_MODEL_SHARE"
    const val PERMISSION_LABEL = "지니 앱 모델 공유"

    const val LOCAL_AUTHORITY = "com.ryujini.jiniphoto.modelshare"
    const val AUTHORITY_SUFFIX = ".modelshare"

    data class ShareApp(val label: String, val authority: String, val role: String)

    /** 모델을 주고받는 지니 앱 네 개. 순서가 곧 "먼저 찾아볼 순서"입니다. */
    val APPS: List<ShareApp> = listOf(
        ShareApp("지니 AI 허브", "com.ryujini.jiniai.provider", "Gemma 4 모델 보관"),
        ShareApp("지니브라우저", "com.ryujini.cleanshieldbrowser.modelshare", "웹 요약·번역"),
        ShareApp("지니장기", "com.ryujini.jinijanggi.modelshare", "대국 해설·힌트"),
        ShareApp("일영 한글자막", "com.ryujini.jakolivesubtitle.modelshare", "자막 다듬기·용어 설명"),
        ShareApp("지니포토", LOCAL_AUTHORITY, "사진 설명·글자 정리"),
    )

    val AUTHORITIES: List<String> = APPS.map { it.authority }

    fun labelOf(authority: String?): String {
        val key = authority?.trim().orEmpty()
        return APPS.firstOrNull { it.authority == key }?.label ?: key.ifEmpty { "알 수 없는 앱" }
    }

    fun isShareAuthority(authority: String?): Boolean {
        val key = authority?.trim().orEmpty()
        return key.isNotEmpty() && (key.endsWith(AUTHORITY_SUFFIX) || key == "com.ryujini.jiniai.provider")
    }

    const val PATH_STATUS = "status"
    const val PATH_MODEL = "model"

    /**
     * 지니브라우저가 쓰는 목록 창구 모양(`/models` → `name, size, mime`).
     * 우리 앱도 같은 목록을 내주고, 다른 앱을 찾을 때 `/status` 가 비어 있으면 이 목록을 봅니다.
     */
    const val PATH_MODELS = "models"

    const val COL_NAME = "name"
    const val COL_SIZE = "size"
    const val COL_MIME = "mime"

    val LISTING_COLUMNS: Array<String> = arrayOf(COL_NAME, COL_SIZE, COL_MIME)

    /** 질의 파라미터로 특정 모델을 고를 때. 없으면 "사용 중" 모델. */
    const val QUERY_ID = "id"

    const val COL_MODEL_ID = "model_id"
    const val COL_FILE_NAME = "file_name"
    const val COL_SIZE_BYTES = "size_bytes"
    const val COL_READY = "ready"
    const val COL_VERSION = "version"

    /** `/status` 커서의 열 순서. 계약이므로 바꾸지 않습니다. */
    val COLUMNS: Array<String> = arrayOf(
        COL_MODEL_ID,
        COL_FILE_NAME,
        COL_SIZE_BYTES,
        COL_READY,
        COL_VERSION,
    )

    fun statusUri(authority: String): String = "content://$authority/$PATH_STATUS"

    fun modelsUri(authority: String): String = "content://$authority/$PATH_MODELS"

    fun modelUri(authority: String, id: String? = null): String {
        val base = "content://$authority/$PATH_MODEL"
        return if (id.isNullOrBlank()) base else "$base?$QUERY_ID=$id"
    }

    /** 파일 이름을 경로에 붙이는 모양(`/model/<파일 이름>`). 지니브라우저·일영 한글자막이 이 모양으로 읽습니다. */
    fun modelFileUri(authority: String, fileName: String): String {
        val base = "content://$authority/$PATH_MODEL"
        return if (fileName.isBlank()) base else "$base/${encodePathSegment(fileName)}"
    }

    /** 경로 한 칸에 쓸 수 없는 문자(`/`, 공백, `?`, `#`, `%`)만 %XX 로 바꿉니다. */
    fun encodePathSegment(raw: String): String {
        val builder = StringBuilder(raw.length)
        for (ch in raw) {
            val safe = ch.isLetterOrDigit() || ch in SAFE_PATH_CHARS
            if (safe) {
                builder.append(ch)
            } else {
                for (byte in ch.toString().toByteArray(Charsets.UTF_8)) {
                    builder.append('%').append(HEX[(byte.toInt() shr 4) and 0xF]).append(HEX[byte.toInt() and 0xF])
                }
            }
        }
        return builder.toString()
    }

    private val SAFE_PATH_CHARS = charArrayOf('-', '_', '.', '~', '(', ')').toSet()
    private const val HEX = "0123456789ABCDEF"

    sealed interface Request {
        /** 앱이 가진 모델 한 줄. 없으면 ready=0 인 빈 줄. */
        data object Status : Request

        /** 가진 모델 파일 목록(`name, size, mime`). 지니브라우저 창구 모양과 같습니다. */
        data object Listing : Request

        /** 모델 파일 자체. id 가 null 이면 사용 중인 모델. */
        data class ModelFile(val id: String?) : Request
    }

    /**
     * authority/경로만 보고 요청 종류를 가립니다.
     *  - `/status`        → [Request.Status]
     *  - `/models`        → [Request.Listing]
     *  - `/model`         → [Request.ModelFile] (사용 중인 모델)
     *  - `/model/<이름>`  → [Request.ModelFile] (이름을 id 로)
     *  - `/model?id=<id>` → [Request.ModelFile]
     * @throws IllegalArgumentException 계약에 없는 authority·경로일 때
     */
    fun parse(authority: String?, segments: List<String>?, id: String? = null): Request {
        require(authority != null && isShareAuthority(authority)) { "알 수 없는 authority: $authority" }
        require(!segments.isNullOrEmpty()) { "경로가 없습니다" }
        require(segments.size <= 2) { "하위 경로는 지원하지 않습니다: ${segments.joinToString("/")}" }
        val name = segments.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        return when (segments[0]) {
            PATH_STATUS -> if (name == null) {
                Request.Status
            } else {
                throw IllegalArgumentException("status 아래에는 하위 경로가 없습니다: ${segments.joinToString("/")}")
            }

            PATH_MODELS -> if (name == null) {
                Request.Listing
            } else {
                throw IllegalArgumentException("models 아래에는 하위 경로가 없습니다: ${segments.joinToString("/")}")
            }

            PATH_MODEL -> Request.ModelFile(id?.trim()?.takeIf { it.isNotEmpty() } ?: name)
            else -> throw IllegalArgumentException("알 수 없는 경로: ${segments[0]}")
        }
    }

    fun snapshotRow(
        modelId: String,
        fileName: String,
        sizeBytes: Long,
        ready: Boolean,
    ): Map<String, Any?> = mapOf(
        COL_MODEL_ID to modelId,
        COL_FILE_NAME to fileName,
        COL_SIZE_BYTES to sizeBytes,
        COL_READY to if (ready) READY_YES else READY_NO,
    )

    const val READY_YES = 1
    const val READY_NO = 0

    fun rowValues(
        row: Map<String, Any?>,
        version: String,
        projection: Array<out String>? = null,
    ): Array<Any?> {
        val columns = projection?.map { it }?.toTypedArray() ?: COLUMNS
        return Array(columns.size) { i ->
            when (columns[i]) {
                COL_VERSION -> version
                else -> row[columns[i]]
            }
        }
    }

    fun emptyStatusRow(version: String, projection: Array<out String>? = null): Array<Any?> =
        rowValues(
            snapshotRow(modelId = "", fileName = "", sizeBytes = 0L, ready = false),
            version,
            projection,
        )

    /** `/models` 목록 한 줄(지니브라우저 창구 모양). */
    fun listingRow(fileName: String, sizeBytes: Long, mime: String = mimeOf(fileName)): Map<String, Any?> =
        mapOf(
            COL_NAME to fileName,
            COL_SIZE to sizeBytes,
            COL_MIME to mime,
        )

    /** 모델 파일로 볼 만한 확장자. 지니브라우저 창구의 목록 기준에 `.litertlm` 을 더했습니다. */
    val MODEL_EXTENSIONS = setOf("litertlm", "gguf", "ggml", "bin", "task", "tflite", "onnx", "model")

    /** 이보다 작은 파일은 반쪽짜리 내려받기로 보고 목록에서 버립니다. */
    const val MIN_MODEL_BYTES = 1024L * 1024L

    fun mimeOf(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "task" -> "application/x-tflite-task"
        "tflite" -> "application/x-tflite"
        "onnx" -> "application/onnx"
        else -> "application/octet-stream"
    }

    fun looksLikeModel(fileName: String): Boolean =
        fileName.substringAfterLast('.', "").lowercase() in MODEL_EXTENSIONS

    /**
     * `/models` 목록의 한 줄을 [SharedModel] 로. 이 창구는 모델 id·준비 여부를 주지 않으므로
     * 파일 이름에서 id 를 만들고, 너무 작은 파일과 모델 확장자가 아닌 것은 버립니다.
     */
    fun modelFromListingRow(
        authority: String,
        columns: List<String>,
        values: List<Any?>,
    ): SharedModel? {
        fun value(column: String): Any? {
            val index = columns.indexOf(column)
            return if (index in values.indices) values[index] else null
        }

        val name = value(COL_NAME)?.toString()?.trim().orEmpty()
        val size = when (val raw = value(COL_SIZE)) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull() ?: 0L
            else -> 0L
        }
        if (name.isEmpty() || size < MIN_MODEL_BYTES || !looksLikeModel(name)) return null
        return SharedModel(
            authority = authority,
            modelId = name.substringBeforeLast('.'),
            fileName = name,
            sizeBytes = size,
            ready = true,
            version = value(COL_VERSION)?.toString().orEmpty(),
        )
    }

    /** 커서 한 줄을 [SharedModel] 로. 모델이 없거나 준비되지 않았으면 null. */
    fun modelFromRow(
        authority: String,
        columns: List<String>,
        values: List<Any?>,
    ): SharedModel? {
        fun value(column: String): Any? {
            val index = columns.indexOf(column)
            return if (index in values.indices) values[index] else null
        }

        val id = value(COL_MODEL_ID)?.toString()?.trim().orEmpty()
        val fileName = value(COL_FILE_NAME)?.toString()?.trim().orEmpty()
        val size = when (val raw = value(COL_SIZE_BYTES)) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull() ?: 0L
            else -> 0L
        }
        val ready = when (val raw = value(COL_READY)) {
            is Boolean -> raw
            is Number -> raw.toInt() == READY_YES
            is String -> raw == "1" || raw.equals("true", ignoreCase = true)
            else -> false
        }
        val version = value(COL_VERSION)?.toString().orEmpty()
        if (id.isEmpty() || fileName.isEmpty()) return null
        return SharedModel(
            authority = authority,
            modelId = id,
            fileName = fileName,
            sizeBytes = size,
            ready = ready,
            version = version,
        )
    }
}

/** 다른 앱(또는 이 앱)이 가진 Gemma 모델 하나. */
data class SharedModel(
    val authority: String,
    val modelId: String,
    val fileName: String,
    val sizeBytes: Long,
    val ready: Boolean,
    val version: String = "",
) {
    val appLabel: String get() = ModelShareContract.labelOf(authority)
    val sizeText: String get() = ModelShareSize.text(sizeBytes)
}

/** 저장 공간 표시용 숫자 서식. */
object ModelShareSize {

    fun text(bytes: Long): String {
        if (bytes <= 0L) return "-"
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024.0 && unit < units.lastIndex) {
            value /= 1024.0
            unit++
        }
        val pattern = if (units[unit] == "GB") "%.2f %s" else "%.1f %s"
        return java.util.Locale.US.let { String.format(it, pattern, value, units[unit]) }
    }
}
