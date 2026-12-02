package com.ryujini.jiniphoto.mask

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.ryujini.jiniphoto.R
import kotlin.math.max
import kotlin.math.min

/**
 * 사진 위에 끌어서 사각형을 그리는 overlay. (글자 추출의 '영역 지정' 용)
 *
 * **좌표는 사진 픽셀 기준으로 저장합니다.** 화면 좌표 → 사진 좌표는 [mapper]
 * ([com.ryujini.jiniphoto.view.ZoomImageView]) 가 확대·이동까지 반영해 계산합니다.
 * 그래서 확대한 상태에서 끌어도, 확대한 뒤에 다시 그려도 사각형과 실제 잘리는 영역이 일치합니다.
 *
 * 두 손가락이 닿으면 사진 확대·이동으로 넘겨 줍니다([gestureTarget]).
 */
class MaskOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Mode { NONE, REGION }

    interface Listener {
        fun onRegionChanged(rect: RectF?)
    }

    var mode: Mode = Mode.NONE
        set(value) {
            if (field != value) {
                field = value
                draggingRegion = false
            }
            invalidate()
        }

    var listener: Listener? = null

    /** 화면 좌표 ↔ 사진 좌표 변환(확대·이동 반영). */
    var mapper: ImageMapper? = null

    /** 두 손가락 확대·이동을 넘겨 줄 대상(사진 보기 화면). */
    var gestureTarget: View? = null

    /** 지정한 영역 — **사진 픽셀 좌표**입니다. */
    var regionImage: RectF? = null
        private set

    private var draggingRegion = false
    private var regionStart = Vec2(0f, 0f)
    private var forwardingMultiTouch = false

    private val accentColor = ContextCompat.getColor(context, R.color.accent)

    private val regionFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = (accentColor and 0x00FFFFFF) or (0x2E shl 24)
    }

    private val regionBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.6f)
        color = accentColor
        pathEffect = DashPathEffect(floatArrayOf(dp(8f), dp(5f)), 0f)
    }

    init {
        setWillNotDraw(false)
        isClickable = true
    }

    fun clearRegion() {
        regionImage = null
        invalidate()
        listener?.onRegionChanged(null)
    }

    fun reset() {
        regionImage = null
        draggingRegion = false
        forwardingMultiTouch = false
        mode = Mode.NONE
        invalidate()
        listener?.onRegionChanged(null)
    }

    fun hasRegion(): Boolean = regionImage != null

    /** 사진 픽셀 좌표의 영역(없으면 null). */
    fun regionPixels(): IntArray? {
        val rect = regionImage ?: return null
        val left = rect.left.toInt()
        val top = rect.top.toInt()
        val right = max(left + 1, rect.right.toInt())
        val bottom = max(top + 1, rect.bottom.toInt())
        return intArrayOf(left, top, right, bottom)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val rect = regionImage ?: return
        val mapper = mapper ?: return
        val topLeft = mapper.toView(Vec2(rect.left, rect.top))
        val bottomRight = mapper.toView(Vec2(rect.right, rect.bottom))
        val draw = RectF(
            min(topLeft.x, bottomRight.x),
            min(topLeft.y, bottomRight.y),
            max(topLeft.x, bottomRight.x),
            max(topLeft.y, bottomRight.y)
        )
        canvas.drawRect(draw, regionFillPaint)
        canvas.drawRect(draw, regionBorderPaint)
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (mode == Mode.NONE) return false

        // 두 손가락은 사진 확대·이동으로 넘깁니다(영역은 사진 좌표라 그대로 유지됩니다).
        if (event.pointerCount >= 2 || forwardingMultiTouch) {
            draggingRegion = false
            val target = gestureTarget
            forwardingMultiTouch = event.pointerCount >= 2
            target?.onTouchEvent(event)
            invalidate()
            return true
        }

        handleRegion(event)
        return true
    }

    private fun handleRegion(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val point = toImage(event.x, event.y) ?: return
                draggingRegion = true
                regionStart = point
                regionImage = RectF(point.x, point.y, point.x, point.y)
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                if (!draggingRegion) return
                val point = toImage(event.x, event.y) ?: return
                regionImage = RectF(
                    min(regionStart.x, point.x),
                    min(regionStart.y, point.y),
                    max(regionStart.x, point.x),
                    max(regionStart.y, point.y)
                )
                invalidate()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                draggingRegion = false
                parent?.requestDisallowInterceptTouchEvent(false)
                val rect = regionImage
                if (rect == null || !MaskGeometry.isMeaningfulRegion(
                        floatArrayOf(rect.left, rect.top, rect.right, rect.bottom)
                    )
                ) {
                    regionImage = null
                    listener?.onRegionChanged(null)
                } else {
                    listener?.onRegionChanged(rect)
                }
                invalidate()
            }
        }
    }

    /**
     * 화면 좌표 → 사진 좌표. 변환기([mapper])가 아직 크기를 모르면(레이아웃 전)
     * overlay 자신의 크기를 사진 크기로 보고 계산합니다. 그래도 실패하면 null.
     */
    private fun toImage(x: Float, y: Float): Vec2? {
        mapper?.let { return it.toImage(x, y) }
        return null
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
