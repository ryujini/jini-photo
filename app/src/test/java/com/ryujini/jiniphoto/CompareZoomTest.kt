package com.ryujini.jiniphoto

import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import com.ryujini.jiniphoto.image.ZoomState
import com.ryujini.jiniphoto.view.ZoomImageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * '원본 비교' — 확대·이동해 둔 상태 그대로 원본과 보정본이 바뀌어야 합니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CompareZoomTest {

    private fun ready(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.applyLoadedPhoto(Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888))
        activity.findViewById<View>(R.id.modeCardRetouch).performClick()
        val root = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, 1080, 1920)
        return activity
    }

    private fun touch(view: View, action: Int) {
        val event = MotionEvent.obtain(0L, 0L, action, 10f, 10f, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    @Test
    fun `확대한 채로 원본 비교를 눌러도 배율과 위치가 그대로`() {
        val activity = ready()
        val photoView = activity.findViewById<ZoomImageView>(R.id.photoView)
        photoView.restoreZoom(ZoomState(2.5f, -120f, -160f))
        val before = photoView.zoomState
        assertEquals(2.5f, before.scale, 0.001f)

        val compare = activity.findViewById<View>(R.id.btnCompare)
        touch(compare, MotionEvent.ACTION_DOWN)

        assertEquals("확대 배율이 초기화되면 안 됩니다", before.scale, photoView.zoomState.scale, 0.001f)
        assertEquals(before.tx, photoView.zoomState.tx, 1f)
        assertEquals(before.ty, photoView.zoomState.ty, 1f)
        assertEquals(
            "원본",
            activity.findViewById<TextView>(R.id.statusChip).text.toString()
        )

        touch(compare, MotionEvent.ACTION_UP)

        assertEquals("보정본으로 돌아와도 그대로", before.scale, photoView.zoomState.scale, 0.001f)
        assertEquals(before.tx, photoView.zoomState.tx, 1f)
        assertEquals(before.ty, photoView.zoomState.ty, 1f)
    }

    @Test
    fun `원본 비교는 원본 사진을 보여 준다`() {
        val activity = ready()
        val photoView = activity.findViewById<ZoomImageView>(R.id.photoView)
        val edited = Bitmap.createBitmap(500, 400, Bitmap.Config.ARGB_8888)
        activity.applyEditedImage(edited, "보정")

        val compare = activity.findViewById<View>(R.id.btnCompare)
        touch(compare, MotionEvent.ACTION_DOWN)
        val shown = (photoView.drawable as android.graphics.drawable.BitmapDrawable).bitmap
        assertSame("누르는 동안에는 원본", activity.session.base, shown)
        touch(compare, MotionEvent.ACTION_UP)
        val back = (photoView.drawable as android.graphics.drawable.BitmapDrawable).bitmap
        assertSame("떼면 보정본", edited, back)
    }
}
