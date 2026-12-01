package com.ryujini.jiniphoto.retouch

/** 사진 픽셀 좌표의 한 점. (안드로이드에 기대지 않는 순수 값) */
data class Pt(val x: Float, val y: Float) {
    fun distanceTo(other: Pt): Float {
        val dx = x - other.x
        val dy = y - other.y
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}
