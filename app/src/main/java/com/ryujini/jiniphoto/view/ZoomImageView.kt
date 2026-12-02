package com.ryujini.jiniphoto.view

import android.content.Context
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView
import com.ryujini.jiniphoto.image.ZoomMath
import com.ryujini.jiniphoto.image.ZoomState
import com.ryujini.jiniphoto.mask.ImageMapper
import com.ryujini.jiniphoto.mask.Vec2

/**
 * 사진 보기 화면 — **두 손가락 핀치로 확대·축소, 드래그로 이동**.
 *
 * - 확대 범위 1배(꼭 맞춤) ~ 6배, 두 번 톡 누르면 2.5배/원래대로.
 * - 사진이 화면보다 작을 때는 가운데에 두고, 클 때만 가장자리까지 밀립니다.
 * - [toImage] 로 화면 좌표를 사진 픽셀 좌표로 바꿔 줍니다. 글자 추출의 '영역 지정'이
 *   확대한 상태에서도 정확한 이유입니다.
 */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs), ImageMapper {

    /** 한 손가락 드래그로 사진을 옮길지. (영역 지정 중에는 끕니다) */
    var panEnabled: Boolean = true

    private var state = ZoomState()
    private var dragging = false
    private var lastX = 0f
    private var lastY = 0f

    private val matrix = Matrix()

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (imageWidth() <= 0 || imageHeight() <= 0) return false
                state = ZoomMath.scaleAround(
                    state = state,
                    factor = detector.scaleFactor,
                    focusX = detector.focusX,
                    focusY = detector.focusY,
                    viewWidth = width,
                    viewHeight = height,
                    imageWidth = imageWidth(),
                    imageHeight = imageHeight()
                )
                applyMatrix()
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (imageWidth() <= 0 || imageHeight() <= 0) return false
                val target = if (state.scale > 1.2f) 1f else 2.5f
                state = ZoomMath.scaleAround(
                    state = state,
                    factor = target / state.scale,
                    focusX = e.x,
                    focusY = e.y,
                    viewWidth = width,
                    viewHeight = height,
                    imageWidth = imageWidth(),
                    imageHeight = imageHeight()
                )
                applyMatrix()
                return true
            }
        }
    )

    init {
        // 매트릭스를 직접 다루므로 scaleType 은 MATRIX 로 둡니다(레이아웃이 우리 값을 덮어쓰지 않게).
        scaleType = ScaleType.MATRIX
    }

    /** 확대 배율(1 = 꼭 맞춤). */
    val zoomScale: Float get() = state.scale

    fun resetZoom() {
        state = ZoomMath.fit(width, height, imageWidth(), imageHeight())
        applyMatrix()
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        resetZoom()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        resetZoom()
    }

    private fun applyMatrix() {
        val width = imageWidth()
        val height = imageHeight()
        if (width <= 0 || height <= 0 || this.width <= 0 || this.height <= 0) {
            matrix.reset()
            imageMatrix = matrix
            return
        }
        val base = ZoomMath.fitScale(this.width, this.height, width, height)
        val total = base * state.scale
        matrix.reset()
        matrix.setScale(total, total)
        matrix.postTranslate(state.tx, state.ty)
        imageMatrix = matrix
    }

    private fun imageWidth(): Int = drawable?.intrinsicWidth ?: 0

    private fun imageHeight(): Int = drawable?.intrinsicHeight ?: 0

    override fun toImage(x: Float, y: Float): Vec2 = ZoomMath.viewToImage(
        state = state,
        viewWidth = width,
        viewHeight = height,
        imageWidth = imageWidth(),
        imageHeight = imageHeight(),
        x = x,
        y = y
    )

    override fun toView(point: Vec2): Vec2 = ZoomMath.imageToView(
        state = state,
        viewWidth = width,
        viewHeight = height,
        imageWidth = imageWidth(),
        imageHeight = imageHeight(),
        point = point
    )

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        var handled = scaleDetector.onTouchEvent(event)
        handled = gestureDetector.onTouchEvent(event) || handled

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                dragging = panEnabled && state.scale > 1.01f
                if (dragging) handled = true
            }

            MotionEvent.ACTION_MOVE -> {
                if (dragging && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    state = ZoomMath.pan(
                        state = state,
                        dx = event.x - lastX,
                        dy = event.y - lastY,
                        viewWidth = width,
                        viewHeight = height,
                        imageWidth = imageWidth(),
                        imageHeight = imageHeight()
                    )
                    lastX = event.x
                    lastY = event.y
                    applyMatrix()
                    handled = true
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                dragging = false
                handled = true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                if (panEnabled) performClick()
            }
        }
        if (handled) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return handled
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
