package com.ryujini.jiniphoto.mask

/** 화면(view) 좌표 ↔ 사진 픽셀 좌표 변환. 확대·이동이 있어도 같은 식을 씁니다. */
interface ImageMapper {
    fun toImage(x: Float, y: Float): Vec2
    fun toView(point: Vec2): Vec2
}
