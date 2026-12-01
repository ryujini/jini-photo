package com.ryujini.jiniphoto.engine.model

import android.content.Context
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest

/**
 * APK 안에 넣은 온디바이스 AI 모델 파일.
 *
 * 두 모델 모두 공개 라이선스 모델을 실제로 내려받아 APK `assets/` 에 넣었고,
 * 파일 크기와 SHA-256 을 여기에 적어 두어 '다른 파일로 바뀌지 않았는지' 테스트에서 확인합니다.
 *
 * - 캐리커처 : AnimeGANv2 (Hayao, 256×256, fp16) — TachibanaYoshino/AnimeGANv2, 학습된 가중치
 *              배포본을 PINTO_model_zoo(050_AnimeGANv2)의 float16 변환본으로 받았습니다.
 *              입력 [1,256,256,3] float32 (−1~1), 출력 [1,256,256,3] tanh.
 * - 지우개   : MI-GAN 512 (Places2, fp16) — Picsart-AI-Research/MI-GAN (MIT),
 *              litert-community/MI-GAN-512-Places2-LiteRT 배포본.
 *              입력 [1,4,512,512] = concat(mask−0.5, rgb·mask), 출력 [1,3,512,512] (−1~1).
 */
object ModelAssets {

    const val DIR = "models"

    const val CARICATURE = "$DIR/animeganv2_hayao_256.tflite"
    const val CARICATURE_BYTES = 4_361_568L
    const val CARICATURE_SHA256 =
        "a05eacfe9e8faede714cbbb88ec86c68d809f9fb934ca6f5ec8045617c470bcc"

    const val INPAINT = "$DIR/migan_512_places2.tflite"
    const val INPAINT_BYTES = 16_312_640L
    const val INPAINT_SHA256 =
        "ef53f8dca69e5ce29629441128322c4d9a0a527b2a043703e0ab497f2463c25f"

    /**
     * assets 의 모델을 메모리에 매핑해 엽니다.
     * `noCompress` 로 넣었기 때문에 파일 그대로 매핑되고, 앱 메모리를 두 배로 쓰지 않습니다.
     * (혹시 압축되어 openFd 가 실패하면 통째로 읽어 옵니다.)
     */
    fun map(context: Context, assetPath: String): ByteBuffer {
        val assets = context.assets
        runCatching {
            assets.openFd(assetPath).use { fd ->
                FileInputStream(fd.fileDescriptor).use { input ->
                    val channel = input.channel
                    return channel.map(
                        FileChannel.MapMode.READ_ONLY,
                        fd.startOffset,
                        fd.declaredLength
                    ).order(ByteOrder.LITTLE_ENDIAN)
                }
            }
        }
        val bytes = assets.open(assetPath).use { it.readBytes() }
        val direct = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.LITTLE_ENDIAN)
        direct.put(bytes)
        direct.rewind()
        return direct
    }

    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) sb.append(String.format("%02x", b))
        return sb.toString()
    }
}
