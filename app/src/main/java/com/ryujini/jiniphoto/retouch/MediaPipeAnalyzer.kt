package com.ryujini.jiniphoto.retouch

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.io.Closeable
import java.nio.ByteOrder

/**
 * MediaPipe Task 모델 두 개를 열어 한 장의 사진을 분석합니다.
 *
 * - Face Landmarker : 468점 얼굴 메시(고퀄리티는 얼굴 3명까지, 신뢰도 0.75)
 * - Pose Landmarker Heavy : 33개 관절 + 인물 분할 마스크(outputSegmentationMasks)
 *
 * 둘 다 GPU 를 먼저 시도하고, 기기에서 GPU 가 안 되면 CPU 로 다시 엽니다(GPU→CPU 폴백).
 * **얼굴은 [FaceDetectPlan] 의 다단계 폴백**을 씁니다: GPU→CPU, 신뢰도 0.25, 640px 축소본.
 * 서비스 스레드와 화면(미리보기)이 같은 분석기를 동시에 쓰지 않도록 모든 호출은
 * `@Synchronized` 입니다.
 * 모델 파일은 APK 안(assets/models)에 들어 있어 인터넷 없이 동작합니다.
 */
class MediaPipeAnalyzer(
    private val context: Context,
    private val quality: RetouchQuality
) : Closeable {

    data class Analysis(
        val faces: List<FaceMesh>,
        val pose: List<Pt?>,
        val personMask: FloatArray?,
        val maskWidth: Int,
        val maskHeight: Int
    )

    private var faceLandmarker: FaceLandmarker? = null
    private var faceDevice: FaceDevice = FaceDevice.CPU
    private var faceConfidence: Float = 0f
    private var poseLandmarker: PoseLandmarker? = null
    private var poseDevice: FaceDevice = FaceDevice.CPU
    /** GPU 로 열었다가 추론에 실패하면 CPU 로 내려가기 위해 기억해 둡니다. */
    private var faceGpuFailed = false
    private var poseGpuFailed = false
    /** 한 번이라도 성공한 조건 — 다음 사진에서 먼저 시도합니다. */
    private var workingConfidence: Float? = null
    private var workingMaxSide: Int = 0

    @Synchronized
    fun analyze(bitmap: Bitmap, progress: (String) -> Unit = {}): Analysis {
        val image = BitmapImageBuilder(bitmap).build()
        try {
            progress("얼굴을 찾는 중…")
            val faces = detectFaces(image, bitmap)

            if (!quality.usePose) {
                return Analysis(faces, emptyList(), null, 0, 0)
            }

            progress("몸의 관절과 실루엣을 찾는 중…")
            val poseOutcome = runCatching { detectPose(image, bitmap) }.getOrNull()
            return Analysis(
                faces = faces,
                pose = poseOutcome?.pose ?: emptyList(),
                personMask = poseOutcome?.mask,
                maskWidth = poseOutcome?.maskWidth ?: 0,
                maskHeight = poseOutcome?.maskHeight ?: 0
            )
        } finally {
            runCatching { image.close() }
        }
    }

    // ------------------------------------------------------------------ 얼굴

    /**
     * 얼굴을 찾을 때까지 [FaceDetectPlan] 단계를 차례로 시도합니다.
     * 모두 예외 없이 0개였으면 빈 목록, 계속 예외였으면 마지막 예외를 던집니다.
     */
    private fun detectFaces(image: MPImage, bitmap: Bitmap): List<FaceMesh> {
        val firstDevice = if (faceGpuFailed) FaceDevice.CPU else FaceDevice.GPU
        val baseConfidence = workingConfidence ?: quality.minConfidence
        val steps = FaceDetectPlan.steps(firstDevice, baseConfidence, workingMaxSide)
        var lastError: Throwable? = null

        for ((index, step) in steps.withIndex()) {
            val outcome = runCatching { detectFacesOnce(image, bitmap, step, primary = index == 0) }
            val faces = outcome.getOrNull()
            if (!faces.isNullOrEmpty()) {
                if (step.minConfidence < baseConfidence) workingConfidence = step.minConfidence
                if (step.maxSide > 0) workingMaxSide = step.maxSide
                return faces
            }
            outcome.exceptionOrNull()?.let { error ->
                lastError = error
                if (step.device == FaceDevice.GPU) {
                    // GPU 델리게이트가 이 기기에서 안 되면 CPU 로 다시 시도합니다.
                    faceGpuFailed = true
                    runCatching { faceLandmarker?.close() }
                    faceLandmarker = null
                }
            }
        }
        lastError?.let { throw it }
        return emptyList()
    }

    private fun detectFacesOnce(
        image: MPImage,
        bitmap: Bitmap,
        step: FaceDetectStep,
        primary: Boolean
    ): List<FaceMesh> {
        val shrink = FaceDetectPlan.scaledSize(bitmap.width, bitmap.height, step.maxSide)
        val scaled = if (shrink != null) {
            Bitmap.createScaledBitmap(bitmap, shrink.first, shrink.second, true)
        } else {
            null
        }
        var scaledImage: MPImage? = null
        try {
            val target = if (scaled != null) {
                BitmapImageBuilder(scaled).build().also { scaledImage = it }
            } else {
                image
            }
            val landmarker = if (primary) {
                ensureFaceLandmarker(step.device, step.minConfidence)
            } else {
                createFaceLandmarker(step.device, step.minConfidence)
            }
            try {
                val result = landmarker.detect(target)
                return result.faceLandmarks().map { landmarks ->
                    FaceDetectPlan.faceFromNormalized(
                        landmarks.map { Pt(it.x(), it.y()) },
                        bitmap.width,
                        bitmap.height
                    )
                }.filter { it.isUsable() }
            } finally {
                if (!primary) runCatching { landmarker.close() }
            }
        } finally {
            runCatching { scaledImage?.close() }
            scaled?.recycle()
        }
    }

    /** 오래 쓰는 얼굴 분석기. 같은 장치·신뢰도면 그대로 재사용합니다. */
    private fun ensureFaceLandmarker(device: FaceDevice, confidence: Float): FaceLandmarker {
        faceLandmarker?.let { if (faceDevice == device && faceConfidence == confidence) return it }
        runCatching { faceLandmarker?.close() }
        faceLandmarker = null

        var useDevice = device
        var created: FaceLandmarker? = null
        if (useDevice == FaceDevice.GPU) {
            val gpu = runCatching { createFaceLandmarker(FaceDevice.GPU, confidence) }
            if (gpu.isSuccess) {
                created = gpu.getOrThrow()
            } else {
                faceGpuFailed = true
                useDevice = FaceDevice.CPU
            }
        }
        val landmarker = created ?: createFaceLandmarker(useDevice, confidence)
        faceLandmarker = landmarker
        faceDevice = useDevice
        faceConfidence = confidence
        return landmarker
    }

    private fun createFaceLandmarker(device: FaceDevice, confidence: Float): FaceLandmarker =
        FaceLandmarker.createFromOptions(context, faceOptions(device, confidence))

    private fun faceOptions(device: FaceDevice, confidence: Float): FaceLandmarker.FaceLandmarkerOptions =
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(baseOptions(FACE_MODEL, device))
            .setRunningMode(RunningMode.IMAGE)
            .setNumFaces(quality.numFaces)
            .setMinFaceDetectionConfidence(confidence)
            .setMinFacePresenceConfidence(confidence)
            .setMinTrackingConfidence(confidence)
            .setOutputFaceBlendshapes(false)
            .build()

    // ------------------------------------------------------------------ 몸

    private data class PoseOutcome(
        val pose: List<Pt?>,
        val mask: FloatArray?,
        val maskWidth: Int,
        val maskHeight: Int
    )

    private fun detectPose(image: MPImage, bitmap: Bitmap): PoseOutcome {
        val landmarker = ensurePoseLandmarker()
        val result = try {
            landmarker.detect(image)
        } catch (first: Throwable) {
            if (poseDevice == FaceDevice.GPU) {
                poseGpuFailed = true
                runCatching { landmarker.close() }
                poseLandmarker = null
                ensurePoseLandmarker().detect(image)
            } else {
                throw first
            }
        }

        val pose = result.landmarks().firstOrNull()?.map {
            Pt(it.x() * bitmap.width, it.y() * bitmap.height)
        } ?: emptyList()

        var mask: FloatArray? = null
        var maskWidth = 0
        var maskHeight = 0
        if (quality.poseSegmentation) {
            val maskImage = result.segmentationMasks().orElse(null)?.firstOrNull()
            if (maskImage != null) {
                maskWidth = maskImage.width
                maskHeight = maskImage.height
                val values = readMask(maskImage)
                maskImage.close()
                if (values != null && values.size >= maskWidth * maskHeight) {
                    mask = MaskScale.bilinear(values, maskWidth, maskHeight, bitmap.width, bitmap.height)
                }
            }
        }
        return PoseOutcome(pose, mask, maskWidth, maskHeight)
    }

    /** 분할 마스크(0~1 확률)를 FloatArray 로 읽습니다. */
    private fun readMask(maskImage: MPImage): FloatArray? {
        return runCatching {
            val buffer = ByteBufferExtractor.extract(maskImage).order(ByteOrder.nativeOrder())
            val floats = buffer.asFloatBuffer()
            val values = FloatArray(floats.remaining())
            floats.get(values)
            values
        }.getOrNull()
    }

    private fun ensurePoseLandmarker(): PoseLandmarker {
        poseLandmarker?.let { return it }
        val created: PoseLandmarker
        val device: FaceDevice
        if (poseGpuFailed) {
            device = FaceDevice.CPU
            created = PoseLandmarker.createFromOptions(context, poseOptions(device))
        } else {
            val gpu = runCatching {
                PoseLandmarker.createFromOptions(context, poseOptions(FaceDevice.GPU))
            }
            if (gpu.isSuccess) {
                created = gpu.getOrThrow()
                device = FaceDevice.GPU
            } else {
                poseGpuFailed = true
                device = FaceDevice.CPU
                created = PoseLandmarker.createFromOptions(context, poseOptions(device))
            }
        }
        poseDevice = device
        poseLandmarker = created
        return created
    }

    private fun poseOptions(device: FaceDevice): PoseLandmarker.PoseLandmarkerOptions =
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions(POSE_MODEL, device))
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(quality.minConfidence)
            .setMinPosePresenceConfidence(quality.minConfidence)
            .setMinTrackingConfidence(quality.minConfidence)
            .setOutputSegmentationMasks(quality.poseSegmentation)
            .build()

    private fun baseOptions(assetPath: String, device: FaceDevice): BaseOptions =
        BaseOptions.builder()
            .setModelAssetPath(assetPath)
            .setDelegate(if (device == FaceDevice.GPU) Delegate.GPU else Delegate.CPU)
            .build()

    @Synchronized
    override fun close() {
        runCatching { faceLandmarker?.close() }
        faceLandmarker = null
        faceConfidence = 0f
        runCatching { poseLandmarker?.close() }
        poseLandmarker = null
    }

    companion object {
        const val FACE_MODEL = "models/face_landmarker.task"
        const val POSE_MODEL = "models/pose_landmarker_heavy.task"
    }
}
