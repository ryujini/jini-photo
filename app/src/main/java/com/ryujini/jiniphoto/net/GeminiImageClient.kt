package com.ryujini.jiniphoto.net

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Gemini 이미지 모델(generateContent)에 사진과 프롬프트를 보내고 결과 사진을 받아옵니다.
 *
 * - 키는 요청 헤더 x-goog-api-key 로만 보내고 로그에 남기지 않습니다.
 * - 모델을 찾지 못하면 GeminiModels.candidates 순서대로 다른 모델을 한 번 더 시도합니다.
 */
class GeminiImageClient(
    private val apiKey: String,
    private val endpointBase: String = GeminiRequestBuilder.ENDPOINT_BASE
) {

    sealed class Outcome {
        data class Success(
            val bitmap: Bitmap,
            val model: String,
            val note: String?
        ) : Outcome()

        data class Failure(
            val kind: GeminiErrors.Kind,
            val message: String,
            val triedModels: List<String>
        ) : Outcome()
    }

    fun edit(
        source: Bitmap,
        prompt: String,
        preferredModel: String?,
        timeoutMs: Int = 180_000
    ): Outcome {
        val body = GeminiRequestBuilder.build(
            prompt = prompt,
            images = listOf(
                GeminiRequestBuilder.InlineImage("image/jpeg", encodeJpeg(source))
            )
        )

        val tried = ArrayList<String>()
        var lastFailure: Outcome.Failure? = null

        for (model in GeminiModels.candidates(preferredModel)) {
            tried.add(model)
            val outcome = callModel(model, body, timeoutMs)
            when (outcome) {
                is CallOutcome.Success -> {
                    val bitmap = decode(outcome.parsed.images.first())
                    if (bitmap != null) {
                        return Outcome.Success(bitmap, model, outcome.parsed.text)
                    }
                    lastFailure = Outcome.Failure(
                        GeminiErrors.Kind.NO_IMAGE,
                        "결과 사진을 열지 못했습니다",
                        tried.toList()
                    )
                }

                is CallOutcome.Error -> {
                    val kind = GeminiErrors.classify(outcome.httpCode, outcome.message)
                    lastFailure = Outcome.Failure(kind, outcome.message, tried.toList())
                    val retryNext = GeminiModels.shouldTryNextModel(
                        outcome.httpCode ?: 0,
                        outcome.message
                    )
                    if (!retryNext) return lastFailure
                }
            }
        }

        return lastFailure ?: Outcome.Failure(
            GeminiErrors.Kind.MODEL_UNAVAILABLE,
            "사용할 수 있는 이미지 모델을 찾지 못했습니다",
            tried
        )
    }

    private sealed class CallOutcome {
        data class Success(val parsed: GeminiResponseParser.Parsed) : CallOutcome()
        data class Error(val httpCode: Int?, val message: String) : CallOutcome()
    }

    private fun callModel(model: String, body: String, timeoutMs: Int): CallOutcome {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL("$endpointBase/models/$model:generateContent")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-goog-api-key", apiKey)
            }

            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                val parsed = GeminiResponseParser.parse(text, code)
                return CallOutcome.Error(
                    code,
                    parsed.errorMessage ?: "HTTP $code"
                )
            }

            val parsed = GeminiResponseParser.parse(text, code)
            if (parsed.failed || !parsed.hasImage) {
                CallOutcome.Error(null, parsed.errorMessage ?: "이미지가 없습니다")
            } else {
                CallOutcome.Success(parsed)
            }
        } catch (e: IOException) {
            CallOutcome.Error(null, e.message ?: "네트워크 오류")
        } catch (e: Exception) {
            CallOutcome.Error(null, e.message ?: "요청 실패")
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    private fun encodeJpeg(bitmap: Bitmap): String {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }

    private fun decode(image: GeminiResponseParser.ParsedImage): Bitmap? {
        return try {
            val bytes = Base64.decode(image.base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }
}
