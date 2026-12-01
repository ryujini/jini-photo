package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.FaceLandmarks
import com.ryujini.jiniphoto.retouch.FaceMesh
import com.ryujini.jiniphoto.retouch.Pt
import kotlin.math.cos
import kotlin.math.sin

/**
 * 테스트용 가짜 얼굴 메시.
 *
 * 실제 사진 없이도 '턱선·광대·턱 길이'가 어디를 어떻게 당기는지 계산할 수 있도록
 * 468점을 타원 위에 배치합니다. (10=이마, 152=턱, 234/454=좌우 끝)
 */
object TestFaceMesh {

    fun face(
        centerX: Float = 200f,
        centerY: Float = 200f,
        width: Float = 100f,
        height: Float = 120f
    ): FaceMesh {
        val points = MutableList(FaceLandmarks.COUNT) { Pt(centerX, centerY) }

        fun place(index: Int, angleDegrees: Float, scale: Float = 1f) {
            val angle = Math.toRadians(angleDegrees.toDouble())
            points[index] = Pt(
                centerX + (width / 2f) * scale * cos(angle).toFloat(),
                centerY + (height / 2f) * scale * sin(angle).toFloat()
            )
        }

        // 얼굴 테두리: 목록 순서대로 한 바퀴(위 → 오른쪽 → 턱 → 왼쪽).
        FaceLandmarks.FACE_OVAL.forEachIndexed { index, landmark ->
            place(landmark, -90f + 360f * index / FaceLandmarks.FACE_OVAL.size)
        }

        // 턱선: 왼쪽 아래 → 턱 끝 → 오른쪽 아래
        FaceLandmarks.JAW_LINE.forEachIndexed { index, landmark ->
            place(landmark, 170f - 140f * index / (FaceLandmarks.JAW_LINE.size - 1))
        }

        // 광대: 왼쪽 옆 → 오른쪽 옆 (가운데 높이)
        val cheek = FaceLandmarks.CHEEK_LINE
        cheek.forEachIndexed { index, landmark ->
            val angle = if (index < cheek.size / 2) {
                200f - 40f * index / (cheek.size / 2 - 1)
            } else {
                340f + 40f * (index - cheek.size / 2) / (cheek.size / 2 - 1)
            }
            place(landmark, angle)
        }

        // 눈·눈썹·입술은 얼굴 안 작은 영역에 모아 둡니다.
        FaceLandmarks.LEFT_EYE.forEachIndexed { index, landmark ->
            place(landmark, 180f + 360f * index / FaceLandmarks.LEFT_EYE.size, 0.18f)
        }
        FaceLandmarks.RIGHT_EYE.forEachIndexed { index, landmark ->
            place(landmark, 360f * index / FaceLandmarks.RIGHT_EYE.size, 0.18f)
        }
        FaceLandmarks.LEFT_BROW.forEachIndexed { index, landmark ->
            place(landmark, 200f, 0.22f)
        }
        FaceLandmarks.RIGHT_BROW.forEachIndexed { index, landmark ->
            place(landmark, 340f, 0.22f)
        }
        FaceLandmarks.LIPS_OUTER.forEachIndexed { index, landmark ->
            val angle = 360f * index / FaceLandmarks.LIPS_OUTER.size
            points[landmark] = Pt(
                centerX + 18f * cos(Math.toRadians(angle.toDouble())).toFloat(),
                centerY + 60f * 0.35f + 10f * sin(Math.toRadians(angle.toDouble())).toFloat()
            )
        }
        FaceLandmarks.NOSTRILS.forEach { landmark -> points[landmark] = Pt(centerX, centerY + 25f) }

        return FaceMesh(points)
    }

    /** 화면 전체가 한 색인 단색 사진. */
    fun flat(pixels: Int, width: Int, height: Int, color: Int = 0xFF808080.toInt()): IntArray =
        IntArray(width * height) { color }
}
