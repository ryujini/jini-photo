package com.ryujini.jiniphoto.retouch

import kotlin.math.abs

/**
 * 468점 얼굴 메시에서 '턱선 · 광대 · 턱 길이' 이동량을 만듭니다.
 *
 * 각 점의 이동량은 자기 얼굴 중심선까지의 거리에 세기를 곱한 값이라, 얼굴이 크든 작든
 * 같은 비율로 당겨집니다. 세로 방향(어느 높이에서 얼마나)은 5차 곡선으로 부드럽게
 * 번지고, 이동 반경([RetouchSettings.warpRadiusRatio]) 밖은 전혀 건드리지 않습니다.
 */
object FaceWarp {

    private const val JAW_BAND_CENTER = 0.86f
    private const val JAW_BAND_HALF = 0.30f
    private const val CHEEK_BAND_CENTER = 0.46f
    private const val CHEEK_BAND_HALF = 0.30f

    fun controls(mesh: FaceMesh, settings: RetouchSettings): List<WarpControl> {
        val top = mesh.top ?: return emptyList()
        val chin = mesh.chin ?: return emptyList()
        val left = mesh.leftSide ?: return emptyList()
        val right = mesh.rightSide ?: return emptyList()

        val faceHeight = abs(chin.y - top.y)
        val faceWidth = abs(right.x - left.x)
        if (faceHeight < 8f || faceWidth < 8f) return emptyList()

        val centerX = (left.x + right.x) / 2f
        val radius = (settings.warpRadiusRatio * faceWidth).coerceAtLeast(4f)
        val controls = ArrayList<WarpControl>(40)

        fun normalizedHeight(point: Pt): Float = ((point.y - top.y) / faceHeight).coerceIn(0f, 1f)

        fun add(x: Float, y: Float, dx: Float, dy: Float) {
            if (abs(dx) < 0.01f && abs(dy) < 0.01f) return
            controls.add(WarpControl(x, y, dx, dy, radius))
        }

        // 1) 턱선: 턱 끝에 가까울수록 강하게, 귀 아래에서는 0 으로.
        if (settings.jawSlimStrength > 0f) {
            for (index in FaceLandmarks.JAW_LINE) {
                val point = mesh.at(index) ?: continue
                val t = normalizedHeight(point)
                val taper = QuinticFalloff.falloff(abs(t - JAW_BAND_CENTER) / JAW_BAND_HALF)
                if (taper <= 0.01f) continue
                val dx = (centerX - point.x) * settings.jawSlimStrength * taper
                add(point.x, point.y, dx, 0f)
            }
        }

        // 2) 광대/볼: 얼굴 가운데 높이에서 폭을 줄입니다.
        if (settings.cheekSlimStrength > 0f) {
            for (index in FaceLandmarks.CHEEK_LINE) {
                val point = mesh.at(index) ?: continue
                val t = normalizedHeight(point)
                val taper = QuinticFalloff.falloff(abs(t - CHEEK_BAND_CENTER) / CHEEK_BAND_HALF)
                if (taper <= 0.01f) continue
                val dx = (centerX - point.x) * settings.cheekSlimStrength * taper
                add(point.x, point.y, dx, 0f)
            }
        }

        // 3) 턱 길이: 음수면 턱을 짧게(위로), 양수면 길게.
        if (settings.chinLengthOffset != 0f) {
            for (index in FaceLandmarks.CHIN_AREA) {
                val point = mesh.at(index) ?: continue
                val t = normalizedHeight(point)
                val taper = QuinticFalloff.falloff(abs(t - 1f) / 0.35f)
                if (taper <= 0.01f) continue
                val weight = if (index == FaceLandmarks.CHIN_TIP) 1f else 0.6f
                val dy = settings.chinLengthOffset * faceHeight * taper * weight
                add(point.x, point.y, 0f, dy)
            }
        }

        return controls
    }
}
