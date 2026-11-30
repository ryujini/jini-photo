package com.ryujini.jiniphoto.mask

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.ryujini.jiniphoto.R

/**
 * 사진 위에 손가락으로 그리는 overlay.
 *
 * - BRUSH  : 지우개용. 문지른 자리를 마젠타색으로 보여 줍니다.
 * - REGION : 영역 선택용. 끌어서 사각형을 만듭니다(OCR 영역).
 *
 * 좌표는 모두 view 기준으로 저장하고, 사진 픽셀로 바꿀 때 [MaskGeometry] 를 씁니다.
 */
class MaskOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Mode { NONE, BRUSH, REGION }

    interface Listener {
        fun onMaskChanged(hasContent: Boolean)
        fun onRegionChanged(rect: RectF?)
    }

    var mode: Mode = Mode.NONE
        set(value) {
            if (field != value) {
                field = value
                activeStroke = null
                draggingRegion = false
            }
            invalidate()
        }

    var listener: Listener? = null

    var brushRadiusPx: Float = dp(24f)
        set(value) {
            field = value.coerceAtLeast(dp(4f))
            invalidate()
        }

    val strokes = ArrayList<MaskStroke>()

    var regionRect: RectF? = null
        private set

    private var activeStroke: MaskStroke? = null
    private var draggingRegion = false
    private var regionStart = Vec2(0f, 0f)

    private val maskColor = ContextCompat.getColor(context, R.color.mask)
    private val accentColor = ContextCompat.getColor(context, R.color.accent)

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = (maskColor and 0x00FFFFFF) or (0x99 shl 24)
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = (maskColor and 0x00FFFFFF) or (0x99 shl 24)
    }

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

    private val path = Path()

    init {
        setWillNotDraw(false)
        isClickable = true
    }

    fun clearMask() {
        strokes.clear()
        activeStroke = null
        invalidate()
        listener?.onMaskChanged(false)
    }

    fun undoStroke(): Boolean {
        if (strokes.isEmpty()) return false
        strokes.removeAt(strokes.size - 1)
        invalidate()
        listener?.onMaskChanged(hasMask())
        return true
    }

    fun hasMask(): Boolean = strokes.any { !it.isEmpty }

    fun clearRegion() {
        regionRect = null
        invalidate()
        listener?.onRegionChanged(null)
    }

    fun reset() {
        strokes.clear()
        activeStroke = null
        regionRect = null
        mode = Mode.NONE
        invalidate()
        listener?.onMaskChanged(false)
        listener?.onRegionChanged(null)
    }

    fun hasRegion(): Boolean = regionRect != null

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        strokes.forEach { stroke ->
            if (stroke.points.isEmpty()) return@forEach
            val radius = stroke.radius
            if (stroke.points.size == 1) {
                val p = stroke.points[0]
                canvas.drawCircle(p.x, p.y, radius, dotPaint)
            } else {
                path.reset()
                val first = stroke.points[0]
                path.moveTo(first.x, first.y)
                for (i in 1 until stroke.points.size) {
                    val p = stroke.points[i]
                    path.lineTo(p.x, p.y)
                }
                strokePaint.strokeWidth = radius * 2f
                canvas.drawPath(path, strokePaint)
            }
        }

        regionRect?.let { r ->
            canvas.drawRect(r, regionFillPaint)
            canvas.drawRect(r, regionBorderPaint)
        }
    }

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (mode == Mode.NONE) return false

        when (mode) {
            Mode.BRUSH -> handleBrush(event)
            Mode.REGION -> handleRegion(event)
            Mode.NONE -> Unit
        }
        return true
    }

    private fun handleBrush(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val stroke = MaskStroke(brushRadiusPx)
                stroke.add(Vec2(event.x, event.y))
                activeStroke = stroke
                strokes.add(stroke)
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                val stroke = activeStroke ?: return
                for (i in 0 until event.historySize) {
                    stroke.add(Vec2(event.getHistoricalX(i), event.getHistoricalY(i)))
                }
                stroke.add(Vec2(event.x, event.y))
                invalidate()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeStroke?.add(Vec2(event.x, event.y))
                activeStroke = null
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                listener?.onMaskChanged(hasMask())
            }
        }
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
