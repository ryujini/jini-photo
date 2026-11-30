package com.ryujini.jiniphoto.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.atomic.AtomicInteger

/**
 * 기기 안에서만 도는 ML Kit 글자 인식.
 * 한국어 인식기(한글 + 라틴 문자)와 기본(라틴) 인식기를 함께 돌려 결과를 합칩니다.
 * 인터넷도 API 키도 필요 없습니다.
 */
class TextOcr {

    private val korean: TextRecognizer? = runCatching {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }.getOrNull()

    private val latin: TextRecognizer? = runCatching {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }.getOrNull()

    fun recognize(bitmap: Bitmap, onDone: (String?) -> Unit, onError: (String) -> Unit) {
        val koreanRecognizer = korean
        val latinRecognizer = latin
        if (koreanRecognizer == null || latinRecognizer == null) {
            onError("글자 인식기를 준비하지 못했습니다")
            return
        }

        val image = InputImage.fromBitmap(bitmap, 0)
        val remaining = AtomicInteger(2)
        val results = arrayOfNulls<String>(2)
        val failures = AtomicInteger(0)

        fun finish() {
            if (remaining.decrementAndGet() != 0) return
            if (failures.get() >= 2) {
                onError("글자 인식에 실패했습니다")
                return
            }
            val merged = OcrTextMerger.merge(results[0], results[1])
            onDone(merged.takeIf { it.isNotBlank() })
        }

        fun handle(task: com.google.android.gms.tasks.Task<Text>, slot: Int) {
            task.addOnCompleteListener { finished ->
                if (finished.isSuccessful) {
                    results[slot] = finished.result?.text
                } else {
                    failures.incrementAndGet()
                }
                finish()
            }
        }

        handle(koreanRecognizer.process(image), 0)
        handle(latinRecognizer.process(image), 1)
    }

    fun close() {
        runCatching { korean?.close() }
        runCatching { latin?.close() }
    }
}
