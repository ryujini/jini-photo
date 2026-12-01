package com.ryujini.jiniphoto.engine.inpaint

import java.io.File

/**
 * 내려받는 모델의 명세(주소·크기·해시).
 * 고정해 두면 '주소가 바뀌었는지', '내려받은 파일이 그 모델이 맞는지' 를 확인할 수 있습니다.
 */
data class ModelDownload(
    val url: String,
    /** zip 안에 들어 있는 모델 파일 이름. null 이면 zip 없이 바로 내려받습니다. */
    val zipEntry: String?,
    /** 내려받을 zip(또는 모델)의 바이트 수. */
    val downloadBytes: Long,
    /** 압축을 푼 모델의 바이트 수. */
    val modelBytes: Long,
    /** 압축을 푼 모델의 SHA-256. */
    val modelSha256: String
)

/**
 * 고화질 지우개 LaMa 모델을 폰에 두고 관리합니다.
 *
 * - 설치 위치: 앱 내부 저장소 `files/models/lama_big_512_fp16.tflite`
 * - 내려받는 중에는 `.part` 로만 저장하고, 크기와 해시가 맞을 때만 이름을 바꿉니다.
 *   그래서 다운로드가 중간에 끊겨도 반쯤 받은 파일을 모델로 착각하지 않습니다.
 */
class LamaModelStore(dir: File) {

    val directory: File = dir

    val modelFile: File = File(dir, FILE_NAME)

    /** 내려받은 zip 을 잠시 두는 곳(이어받기용). */
    val zipPart: File = File(dir, "$ZIP_NAME.part")

    /** 압축을 푼 모델을 검증하는 동안 두는 곳. */
    val tflitePart: File = File(dir, "$FILE_NAME.part")

    fun isReady(): Boolean = modelFile.isFile && modelFile.length() == SPEC.modelBytes

    fun readyOrNull(): File? = if (isReady()) modelFile else null

    fun sizeText(): String {
        if (!isReady()) return ""
        val mb = modelFile.length() / (1024.0 * 1024.0)
        return String.format("%.1fMB", mb)
    }

    fun delete() {
        modelFile.delete()
        zipPart.delete()
        tflitePart.delete()
    }

    companion object {
        const val FILE_NAME = "lama_big_512_fp16.tflite"
        const val ZIP_NAME = "lama_big_512_fp16.zip"

        /**
         * 실제로 내려받아 확인한 공개 배포본입니다(2026-12-01 확인).
         * Xalcker/perspectia-models — Big-LaMa 512 (Apache-2.0) 의 LiteRT(fp16) 변환본.
         * zip 95,116,821 바이트, 안의 .tflite 103,629,376 바이트.
         */
        val SPEC = ModelDownload(
            url = "https://huggingface.co/Xalcker/perspectia-models/resolve/main/tflite/lama_big_dft_512_fp16.zip",
            zipEntry = "lama_big_dft_512_fp16.tflite",
            downloadBytes = 95_116_821L,
            modelBytes = 103_629_376L,
            modelSha256 = "c583378ab73b8639d26941d08b4a800071f310f8773867019d599390b394a81f"
        )
    }
}
