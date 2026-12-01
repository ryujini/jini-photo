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
    private var faceDelegate: Delegate = Delegate.CPU
    private var poseLandmarker: PoseLandmarker? = null
    private var poseDelegate: Delegate = Delegate.CPU
    /** GPU 로 열었다가 추론에 실패하면 CPU 로 내려가기 위해 기억해 둡니다. */
    private var faceGpuFailed = false
    private var poseGpuFailed = false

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

    private fun detectFaces(image: MPImage, bitmap: Bitmap): List<FaceMesh> {
        val landmarker = ensureFaceLandmarker()
        val result = try {
            landmarker.detect(image)
        } catch (first: Throwable) {
            // GPU 델리게이트가 이 기기에서 안 되면 CPU 로 다시 시도합니다.
            if (faceDelegate == Delegate.GPU) {
                faceGpuFailed = true
                runCatching { landmarker.close() }
                faceLandmarker = null
                ensureFaceLandmarker().detect(image)
            } else {
                throw first
            }
        }
        return result.faceLandmarks().map { landmarks ->
            FaceMesh(
                landmarks.map { Pt(it.x() * bitmap.width, it.y() * bitmap.height) }
            )
        }.filter { it.isUsable() }
    }

    private fun ensureFaceLandmarker(): FaceLandmarker {
        faceLandmarker?.let { return it }
        val created: FaceLandmarker
        val delegate: Delegate
        if (faceGpuFailed) {
            delegate = Delegate.CPU
            created = FaceLandmarker.createFromOptions(context, faceOptions(delegate))
        } else {
            val gpu = runCatching {
                FaceLandmarker.createFromOptions(context, faceOptions(Delegate.GPU))
            }
            if (gpu.isSuccess) {
                created = gpu.getOrThrow()
                delegate = Delegate.GPU
            } else {
                delegate = Delegate.CPU
                created = FaceLandmarker.createFromOptions(context, faceOptions(delegate))
            }
        }
        faceDelegate = delegate
        faceLandmarker = created
        return created
    }

    private fun faceOptions(delegate: Delegate): FaceLandmarker.FaceLandmarkerOptions =
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(baseOptions(FACE_MODEL, delegate))
            .setRunningMode(RunningMode.IMAGE)
            .setNumFaces(quality.numFaces)
            .setMinFaceDetectionConfidence(quality.minConfidence)
            .setMinFacePresenceConfidence(quality.minConfidence)
            .setMinTrackingConfidence(quality.minConfidence)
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
            if (poseDelegate == Delegate.GPU) {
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
        val delegate: Delegate
        if (poseGpuFailed) {
            delegate = Delegate.CPU
            created = PoseLandmarker.createFromOptions(context, poseOptions(delegate))
        } else {
            val gpu = runCatching {
                PoseLandmarker.createFromOptions(context, poseOptions(Delegate.GPU))
            }
            if (gpu.isSuccess) {
                created = gpu.getOrThrow()
                delegate = Delegate.GPU
            } else {
                delegate = Delegate.CPU
                created = PoseLandmarker.createFromOptions(context, poseOptions(delegate))
            }
        }
        poseDelegate = delegate
        poseLandmarker = created
        return created
    }

    private fun poseOptions(delegate: Delegate): PoseLandmarker.PoseLandmarkerOptions =
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions(POSE_MODEL, delegate))
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(quality.minConfidence)
            .setMinPosePresenceConfidence(quality.minConfidence)
            .setMinTrackingConfidence(quality.minConfidence)
            .setOutputSegmentationMasks(quality.poseSegmentation)
            .build()

    private fun baseOptions(assetPath: String, delegate: Delegate): BaseOptions =
        BaseOptions.builder()
            .setModelAssetPath(assetPath)
            .setDelegate(delegate)
            .build()

    override fun close() {
        runCatching { faceLandmarker?.close() }
        faceLandmarker = null
        runCatching { poseLandmarker?.close() }
        poseLandmarker = null
    }

    companion object {
        const val FACE_MODEL = "models/face_landmarker.task"
        const val POSE_MODEL = "models/pose_landmarker_heavy.task"
    }
}
