package com.ryujini.jiniphoto.retouch

import android.graphics.Bitmap
import android.graphics.PointF
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.segmentation.Segmenter
import com.ryujini.jiniphoto.engine.OnDeviceEditor
import java.io.Closeable
import java.util.concurrent.TimeUnit

/**
 * 인물 보정 — Google ML Kit 으로 인물·배경을 나누고, 얼굴을 찾고, 포즈 관절을 찾은 뒤
 * [PortraitPipeline] 에 넘겨 픽셀을 다듬습니다.
 *
 * 모두 폰 안에서 도는 모델이라 사진이 밖으로 나가지 않고, 인터넷도 키도 필요 없습니다.
 * ML Kit 을 못 쓰는 상황(모델 준비 실패 등)에서는 그 단계만 건너뛰고 나머지는 그대로 진행합니다.
 */
class MlKitPortraitEnhancer(
    private val pipeline: PortraitPipeline = PortraitPipeline()
) : Closeable {

    private val segmenter: Segmenter by lazy {
        Segmentation.getClient(
            SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .build()
        )
    }

    private val faceDetector: FaceDetector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
                .setMinFaceSize(0.08f)
                .build()
        )
    }

    private val poseDetector: PoseDetector by lazy {
        PoseDetection.getClient(
            PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE)
                .build()
        )
    }

    /** [progress] 로 지금 하는 일을 알려 줍니다. 결과는 폰 안 처리 크기(긴 변 최대 1600)입니다. */
    fun enhance(source: Bitmap, progress: (String) -> Unit = {}): Bitmap {
        val work = OnDeviceEditor.workCopy(source)
        val width = work.width
        val height = work.height
        val pixels = IntArray(width * height)
        work.getPixels(pixels, 0, width, 0, 0, width, height)

        val input = InputImage.fromBitmap(work, 0)

        progress("인물과 배경을 나누는 중…")
        val personAlpha = runCatching { personMask(input, width, height) }.getOrNull()

        progress("얼굴을 찾는 중…")
        val faces = runCatching { faces(input) }.getOrDefault(emptyList())

        progress("몸의 관절을 찾는 중…")
        val pose = runCatching { pose(input) }.getOrDefault(emptyList())

        progress("피부와 몸매를 다듬는 중…")
        val output = pipeline.run(
            PortraitPipeline.Input(
                pixels = pixels,
                width = width,
                height = height,
                personAlpha = personAlpha,
                faces = faces,
                pose = pose
            )
        )
        return Bitmap.createBitmap(output, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun personMask(input: InputImage, width: Int, height: Int): ByteArray? {
        val mask = Tasks.await(segmenter.process(input), TIMEOUT_SECONDS, TimeUnit.SECONDS)
        val buffer = mask.buffer
        if (mask.width != width || mask.height != height) return null
        val bytes = ByteArray(width * height)
        buffer.rewind()
        buffer.get(bytes, 0, minOf(bytes.size, buffer.remaining()))
        return bytes
    }

    private fun faces(input: InputImage): List<FaceShape> {
        val detected = Tasks.await(faceDetector.process(input), TIMEOUT_SECONDS, TimeUnit.SECONDS)
        return detected.mapNotNull { face -> face.toShape() }
    }

    private fun pose(input: InputImage): List<Pt?> {
        // ML Kit 포즈 감지는 사진 한 장에서 사람 한 명의 관절을 돌려줍니다.
        val result = Tasks.await(poseDetector.process(input), TIMEOUT_SECONDS, TimeUnit.SECONDS)
        return landmarks(result)
    }

    private fun landmarks(pose: Pose): List<Pt?> {
        val size = PoseLandmark.RIGHT_FOOT_INDEX + 1
        val out = ArrayList<Pt?>(size)
        for (i in 0 until size) out.add(null)
        for (landmark in pose.allPoseLandmarks) {
            val type = landmark.landmarkType
            if (type in 0 until size) {
                val position = landmark.position
                out[type] = Pt(position.x, position.y)
            }
        }
        return out
    }

    private fun Face.toShape(): FaceShape? {
        val oval = contourPoints(FaceContour.FACE) ?: return null
        if (oval.size < 3) return null
        val eyes = listOfNotNull(
            contourPoints(FaceContour.LEFT_EYE),
            contourPoints(FaceContour.RIGHT_EYE)
        )
        val brows = listOfNotNull(
            contourPoints(FaceContour.LEFT_EYEBROW_TOP),
            contourPoints(FaceContour.RIGHT_EYEBROW_TOP),
            contourPoints(FaceContour.LEFT_EYEBROW_BOTTOM),
            contourPoints(FaceContour.RIGHT_EYEBROW_BOTTOM)
        )
        val lips = listOfNotNull(
            contourPoints(FaceContour.UPPER_LIP_TOP),
            contourPoints(FaceContour.LOWER_LIP_BOTTOM)
        )
        return FaceShape(oval = oval, eyes = eyes, brows = brows, lips = lips)
    }

    private fun Face.contourPoints(type: Int): List<Pt>? {
        val contour = getContour(type) ?: return null
        val points: List<PointF> = contour.points
        if (points.size < 3) return null
        return points.map { Pt(it.x, it.y) }
    }

    override fun close() {
        runCatching { segmenter.close() }
        runCatching { faceDetector.close() }
        runCatching { poseDetector.close() }
    }

    companion object {
        private const val TIMEOUT_SECONDS = 20L
    }
}
