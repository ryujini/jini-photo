package com.ryujini.jiniphoto.retouch

/**
 * MediaPipe Face Landmarker 가 돌려주는 얼굴 메시(468점).
 *
 * 점 번호는 MediaPipe 공식 표기를 그대로 씁니다. 아래 상수들은 그중에서도
 * '윤곽선 · 눈 · 입술 · 눈썹' 처럼 실제로 쓰는 점들만 모은 것입니다.
 */
class FaceMesh(val points: List<Pt>) {

    val size: Int get() = points.size

    fun at(index: Int): Pt? = points.getOrNull(index)

    fun polygon(indices: IntArray): List<Pt> = indices.toList().mapNotNull { at(it) }

    /** 얼굴 전체 테두리(이마 위 → 턱 끝). */
    val oval: List<Pt> get() = polygon(FaceLandmarks.FACE_OVAL)

    /** 이마 위(10) — 얼굴 위쪽 기준점. */
    val top: Pt? get() = at(10)

    /** 턱 끝(152). */
    val chin: Pt? get() = at(152)

    /** 얼굴 왼쪽 끝(234). */
    val leftSide: Pt? get() = at(234)

    /** 얼굴 오른쪽 끝(454). */
    val rightSide: Pt? get() = at(454)

    /** 얼굴 폭(귀~귀). 찾지 못하면 0. */
    val width: Float
        get() {
            val l = leftSide ?: return 0f
            val r = rightSide ?: return 0f
            return kotlin.math.abs(r.x - l.x)
        }

    /** 얼굴 높이(이마~턱). 찾지 못하면 0. */
    val height: Float
        get() {
            val t = top ?: return 0f
            val c = chin ?: return 0f
            return kotlin.math.abs(c.y - t.y)
        }

    val center: Pt
        get() {
            val l = leftSide
            val r = rightSide
            if (l != null && r != null) return Pt((l.x + r.x) / 2f, (l.y + r.y) / 2f)
            if (points.isEmpty()) return Pt(0f, 0f)
            return Pt(points.map { it.x }.average().toFloat(), points.map { it.y }.average().toFloat())
        }

    /** 이 얼굴이 보정할 만한 크기인지(작으면 얼굴이 아니라 오검출). */
    fun isUsable(minSide: Float = 24f): Boolean = width >= minSide && height >= minSide
}

object FaceLandmarks {

    /** Face Landmarker 는 보통 468점(홍채까지 쓰면 478점)을 돌려줍니다. */
    const val COUNT = 468

    const val FOREHEAD_TOP = 10
    const val CHIN_TIP = 152
    const val LEFT_FACE_SIDE = 234
    const val RIGHT_FACE_SIDE = 454

    /** 얼굴 테두리 36점. */
    val FACE_OVAL = intArrayOf(
        10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288,
        397, 365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136,
        172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109
    )

    /** 턱선(귀 아래 ~ 턱 끝 ~ 반대쪽 귀 아래). */
    val JAW_LINE = intArrayOf(
        93, 132, 58, 172, 136, 150, 149, 176, 148, 152,
        377, 400, 379, 365, 397, 288, 361, 323
    )

    /** 광대/볼 라인. */
    val CHEEK_LINE = intArrayOf(
        234, 127, 162, 116, 117, 118, 119, 120,
        454, 356, 389, 345, 346, 347, 348, 349
    )

    /** 턱 끝 주변(길이 보정). */
    val CHIN_AREA = intArrayOf(152, 148, 377, 176, 400)

    val LEFT_EYE = intArrayOf(33, 7, 163, 144, 145, 153, 154, 155, 133, 173, 157, 158, 159, 160, 161, 246)
    val RIGHT_EYE = intArrayOf(263, 249, 390, 373, 374, 380, 381, 382, 362, 398, 384, 385, 386, 387, 388, 466)
    val LEFT_BROW = intArrayOf(70, 63, 105, 66, 107, 55, 65, 52, 53, 46)
    val RIGHT_BROW = intArrayOf(300, 293, 334, 296, 336, 285, 295, 282, 283, 276)

    /** 입술 바깥 테두리 — 이 안쪽은 피부가 아니므로 피부 보정에서 뺍니다. */
    val LIPS_OUTER = intArrayOf(
        61, 146, 91, 181, 84, 17, 314, 405, 321, 375,
        291, 409, 270, 269, 267, 0, 37, 39, 40, 185
    )

    /** 콧구멍 주변(작게) — 코는 피부라 보정하되, 콧구멍은 조금만. */
    val NOSTRILS = intArrayOf(98, 327, 168, 6, 197, 195)
}
