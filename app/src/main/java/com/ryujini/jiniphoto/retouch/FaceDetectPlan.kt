package com.ryujini.jiniphoto.retouch

import kotlin.math.roundToInt

/** 얼굴·몸 탐지에 쓰는 실행 장치. (MediaPipe Delegate 와 1:1로 대응) */
enum class FaceDevice { GPU, CPU }

/**
 * 얼굴 탐지 한 번의 조건.
 *
 * @param minConfidence FaceLandmarker 신뢰도 문턱
 * @param maxSide 긴 변을 이 크기(px)로 줄여서 찾을지. 0 이면 원본 그대로
 */
data class FaceDetectStep(
    val device: FaceDevice,
    val minConfidence: Float,
    val maxSide: Int = 0
) {
    /** 이 단계에서 사진을 줄여야 하는지. */
    val isShrunk: Boolean get() = maxSide > 0
}

/**
 * "가끔 같은 사진에서도 얼굴을 찾을 수 없다"를 없애기 위한 **다단계 폴백**.
 *
 * v1.1.4 는 GPU 델리게이트가 예외 없이 0개를 돌려주거나, 신뢰도 0.75 문턱에 걸리면
 * 곧바로 "얼굴을 찾지 못했어요"로 끝났습니다. 이제는 아래 순서로 다시 찾습니다.
 *
 *   1) 지금 델리게이트(대개 GPU) · 원래 신뢰도
 *   2) GPU 였다면 CPU 로 한 번 더
 *   3) CPU · 신뢰도 0.25 (얼굴이 조금 가려지거나 옆으로 돌아간 사진)
 *   4) CPU · 신뢰도 0.25 · 긴 변 640px 축소본 (아주 큰 사진에서 작게 나온 얼굴)
 *
 * 한 번이라도 성공한 조건은 기억해 두었다가 다음 사진에서 먼저 씁니다.
 * (순수 계산이라 JVM 단위 테스트로 순서·축소 크기를 확인합니다)
 */
object FaceDetectPlan {

    /** 두 번째 이후 재시도에서 낮추는 신뢰도. */
    const val RETRY_CONFIDENCE = 0.25f

    /** 마지막 재시도에서 줄이는 긴 변 길이. */
    const val RETRY_MAX_SIDE = 640

    fun steps(
        firstDevice: FaceDevice,
        minConfidence: Float,
        preferredMaxSide: Int = 0
    ): List<FaceDetectStep> {
        val list = ArrayList<FaceDetectStep>(4)
        list.add(FaceDetectStep(firstDevice, minConfidence, preferredMaxSide))
        if (firstDevice == FaceDevice.GPU) {
            list.add(FaceDetectStep(FaceDevice.CPU, minConfidence, preferredMaxSide))
        }
        list.add(FaceDetectStep(FaceDevice.CPU, RETRY_CONFIDENCE, preferredMaxSide))
        if (preferredMaxSide != RETRY_MAX_SIDE) {
            list.add(FaceDetectStep(FaceDevice.CPU, RETRY_CONFIDENCE, RETRY_MAX_SIDE))
        }
        return list
    }

    /** 긴 변이 [maxSide] 를 넘을 때만 줄인 크기. 줄일 필요가 없으면 null. */
    fun scaledSize(width: Int, height: Int, maxSide: Int): Pair<Int, Int>? {
        val longest = maxOf(width, height)
        if (maxSide <= 0 || longest <= 0 || longest <= maxSide) return null
        val ratio = maxSide.toDouble() / longest
        val scaledWidth = (width * ratio).roundToInt().coerceAtLeast(1)
        val scaledHeight = (height * ratio).roundToInt().coerceAtLeast(1)
        return scaledWidth to scaledHeight
    }

    /**
     * MediaPipe 는 랜드마크를 0~1 정규화 좌표로 돌려줍니다.
     * 그래서 축소본에서 찾아도 **원본 사진 좌표**로 그대로 옮길 수 있습니다.
     */
    fun faceFromNormalized(points: List<Pt>, width: Int, height: Int): FaceMesh =
        FaceMesh(points.map { Pt(it.x * width, it.y * height) })
}
