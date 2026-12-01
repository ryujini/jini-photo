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

/**
 * 사진 위에 끌어서 사각형을 그리는 overlay. (글자 추출의 '영역 지정' 용)
 *
 * 좌표는 모두 view 기준으로 저장하고, 사진 픽셀로 바꿀 때 [MaskGeometry] 를 씁니다.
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

    var regionRect: RectF? = null
        private set

    private var draggingRegion = false
    private var regionStart = Vec2(0f, 0f)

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
        regionRect = null
        invalidate()
        listener?.onRegionChanged(null)
    }

    fun reset() {
        regionRect = null
        draggingRegion = false
        mode = Mode.NONE
        invalidate()
        listener?.onRegionChanged(null)
    }

    fun hasRegion(): Boolean = regionRect != null

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        regionRect?.let { r ->
            canvas.drawRect(r, regionFillPaint)
            canvas.drawRect(r, regionBorderPaint)
        }
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (mode == Mode.NONE) return false
        handleRegion(event)
        return true
    }

    private fun handleRegion(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                draggingRegion = true
                regionStart = Vec2(event.x, event.y)
                regionRect = RectF(event.x, event.y, event.x, event.y)
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                if (!draggingRegion) return
                regionRect = RectF(
                    minOf(regionStart.x, event.x),
                    minOf(regionStart.y, event.y),
                    maxOf(regionStart.x, event.x),
                    maxOf(regionStart.y, event.y)
                )
                invalidate()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                draggingRegion = false
                parent?.requestDisallowInterceptTouchEvent(false)
                val rect = regionRect
                if (rect == null || !MaskGeometry.isMeaningfulRegion(
                        floatArrayOf(rect.left, rect.top, rect.right, rect.bottom)
                    )
                ) {
                    regionRect = null
                    listener?.onRegionChanged(null)
                } else {
                    listener?.onRegionChanged(rect)
                }
                invalidate()
            }
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
