package com.ryujini.jiniphoto.mask

/** 사용자가 화면에 그은 한 획. 점들은 view 좌표로 저장하고, 필요할 때 사진 좌표로 바꿉니다. */
class MaskStroke(val radius: Float) {
    val points = ArrayList<Vec2>()

    fun add(point: Vec2) {
        points.add(point)
    }

    val isEmpty: Boolean get() = points.isEmpty()
    val lastPoint: Vec2? get() = points.lastOrNull()
}
