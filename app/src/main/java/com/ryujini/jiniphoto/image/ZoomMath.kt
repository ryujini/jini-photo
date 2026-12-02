package com.ryujini.jiniphoto.image

import com.ryujini.jiniphoto.mask.Vec2
import kotlin.math.min

/**
 * 사진 보기 화면의 확대 상태. (순수 계산 · 단위 테스트 대상)
 *
 * - [scale] : fitCenter 로 꼭 맞춘 크기(1.0)에 대한 배율. 1.0 ~ [ZoomMath.MAX_SCALE]
 * - [tx], [ty] : 사진의 왼쪽 위 모서리가 화면(view) 안 어디에 있는지(픽셀)
 *
 * 사진 좌표 → 화면 좌표는 `화면 = 사진 * (fitScale * scale) + (tx, ty)` 입니다.
 */
data class ZoomState(
    val scale: Float = 1f,
    val tx: Float = 0f,
    val ty: Float = 0f
)

/**
 * 두 손가락 핀치 확대·축소와 드래그 이동의 계산.
 *
 * 화면 코드([com.ryujini.jiniphoto.view.ZoomImageView])와 좌표 변환([com.ryujini.jiniphoto.mask.MaskOverlayView])이
 * 같은 식을 쓰도록 한곳에 모아 둡니다. 확대해도 영역 지정 좌표가 어긋나지 않는 이유가 여기 있습니다.
 */
object ZoomMath {

    const val MIN_SCALE = 1f
    const val MAX_SCALE = 6f

    fun fitScale(viewWidth: Int, viewHeight: Int, imageWidth: Int, imageHeight: Int): Float {
        if (viewWidth <= 0 || viewHeight <= 0 || imageWidth <= 0 || imageHeight <= 0) return 1f
        return min(viewWidth.toFloat() / imageWidth, viewHeight.toFloat() / imageHeight)
    }

    /** 확대하지 않은 상태: 사진을 화면 가운데에 꼭 맞춥니다. */
    fun fit(viewWidth: Int, viewHeight: Int, imageWidth: Int, imageHeight: Int): ZoomState {
        val base = fitScale(viewWidth, viewHeight, imageWidth, imageHeight)
        val width = imageWidth * base
        val height = imageHeight * base
        return ZoomState(1f, (viewWidth - width) / 2f, (viewHeight - height) / 2f)
    }

    /** 배율·위치가 화면 밖으로 새지 않게 다듬습니다. */
    fun clamp(
        state: ZoomState,
        viewWidth: Int,
        viewHeight: Int,
        imageWidth: Int,
        imageHeight: Int
    ): ZoomState {
        val base = fitScale(viewWidth, viewHeight, imageWidth, imageHeight)
        val scale = state.scale.coerceIn(MIN_SCALE, MAX_SCALE)
        val total = base * scale
        val width = imageWidth * total
        val height = imageHeight * total
        val tx = if (width <= viewWidth) {
            (viewWidth - width) / 2f
        } else {
            state.tx.coerceIn(viewWidth - width, 0f)
        }
        val ty = if (height <= viewHeight) {
            (viewHeight - height) / 2f
        } else {
            state.ty.coerceIn(viewHeight - height, 0f)
        }
        return ZoomState(scale, tx, ty)
    }

    /** [focusX], [focusY] 지점이 손가락 아래 그대로 있도록 배율을 [factor] 배 합니다. */
    fun scaleAround(
        state: ZoomState,
        factor: Float,
        focusX: Float,
        focusY: Float,
        viewWidth: Int,
        viewHeight: Int,
        imageWidth: Int,
        imageHeight: Int
    ): ZoomState {
        val current = if (state.scale <= 0f) MIN_SCALE else state.scale
        val target = (current * factor).coerceIn(MIN_SCALE, MAX_SCALE)
        val ratio = target / current
        val tx = focusX - (focusX - state.tx) * ratio
        val ty = focusY - (focusY - state.ty) * ratio
        return clamp(ZoomState(target, tx, ty), viewWidth, viewHeight, imageWidth, imageHeight)
    }

    fun pan(
        state: ZoomState,
        dx: Float,
        dy: Float,
        viewWidth: Int,
        viewHeight: Int,
        imageWidth: Int,
        imageHeight: Int
    ): ZoomState = clamp(
        state.copy(tx = state.tx + dx, ty = state.ty + dy),
        viewWidth,
        viewHeight,
        imageWidth,
        imageHeight
    )

    /** 화면 좌표 → 사진 픽셀 좌표 (사진 밖은 가장자리로 붙입니다). */
    fun viewToImage(
        state: ZoomState,
        viewWidth: Int,
        viewHeight: Int,
        imageWidth: Int,
        imageHeight: Int,
        x: Float,
        y: Float
    ): Vec2 {
        val total = fitScale(viewWidth, viewHeight, imageWidth, imageHeight) * state.scale
        if (total <= 0f) return Vec2(0f, 0f)
        return Vec2(
            ((x - state.tx) / total).coerceIn(0f, imageWidth.toFloat()),
            ((y - state.ty) / total).coerceIn(0f, imageHeight.toFloat())
        )
    }

    /** 사진 픽셀 좌표 → 화면 좌표 */
    fun imageToView(
        state: ZoomState,
        viewWidth: Int,
        viewHeight: Int,
        imageWidth: Int,
        imageHeight: Int,
        point: Vec2
    ): Vec2 {
        val total = fitScale(viewWidth, viewHeight, imageWidth, imageHeight) * state.scale
        return Vec2(point.x * total + state.tx, point.y * total + state.ty)
    }
}
