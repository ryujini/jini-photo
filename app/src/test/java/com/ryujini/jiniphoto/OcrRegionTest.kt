package com.ryujini.jiniphoto

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.ryujini.jiniphoto.mask.MaskOverlayView
import com.ryujini.jiniphoto.view.ZoomImageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 글자 추출의 '사진 위 영역 지정' (Robolectric).
 *
 * 예전 문제
 *  - 영역 overlay 는 '영역 지정' 버튼을 눌러야만 켜졌고, 그 전에는 사진 위를 끌어도
 *    터치가 사진으로 빠져(overlay 가 mode NONE 이면 false 반환) 아무 일도 일어나지 않았습니다.
 *  - 좌표도 fitCenter 만 가정해, 확대·이동을 넣으면 어긋날 구조였습니다.
 *
 * 지금
 *  - 글자 추출 탭을 열면 바로 영역을 그릴 수 있고,
 *  - 영역은 사진 픽셀 좌표로 저장되며 화면↔사진 변환은 확대 상태를 반영합니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OcrRegionTest {

    private fun launch(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun photo(): Bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)

    private fun drag(view: View, fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val start = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, fromX, fromY, 0))
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 20, MotionEvent.ACTION_MOVE, toX, toY, 0))
        view.dispatchTouchEvent(MotionEvent.obtain(start, start + 40, MotionEvent.ACTION_UP, toX, toY, 0))
    }

    @Test
    fun `영역 지정이 꺼져 있으면 사진 위를 끌어도 영역이 생기지 않는다`() {
        val activity = launch()
        activity.applyLoadedPhoto(photo())
        val mask = activity.findViewById<MaskOverlayView>(R.id.maskView)

        drag(mask, 100f, 60f, 180f, 120f)
        assertNull("overlay 가 꺼져 있으면 예전처럼 아무 일도 없습니다", mask.regionPixels())
    }

    @Test
    fun `글자 추출 탭을 열면 바로 영역을 그릴 수 있다`() {
        val activity = launch()
        activity.applyLoadedPhoto(photo())
        activity.findViewById<View>(R.id.modeCardOcr).performClick()

        val mask = activity.findViewById<MaskOverlayView>(R.id.maskView)
        val photoView = activity.findViewById<ZoomImageView>(R.id.photoView)
        assertEquals(View.VISIBLE, mask.visibility)
        assertEquals(MaskOverlayView.Mode.REGION, mask.mode)

        // 화면 가운데는 사진 가운데를 가리켜야 합니다(확대하지 않은 상태).
        val centerX = photoView.width / 2f
        val centerY = photoView.height / 2f
        val center = photoView.toImage(centerX, centerY)
        assertTrue("화면 가운데 = 사진 가운데 (${center.x}, ${center.y})", kotlin.math.abs(center.x - 200f) <= 1.5f)
        assertTrue("화면 가운데 = 사진 가운데 (${center.x}, ${center.y})", kotlin.math.abs(center.y - 150f) <= 1.5f)

        drag(mask, centerX, centerY, centerX + 50f, centerY + 25f)

        val rect = mask.regionPixels()
        assertNotNull("사진 위를 끌면 영역이 지정되어야 합니다", rect)
        assertTrue("끌기 시작점 = 사진 가운데 (${rect!![0]})", kotlin.math.abs(rect[0] - 200) <= 2)
        assertTrue("끌기 시작점 = 사진 가운데 (${rect[1]})", kotlin.math.abs(rect[1] - 150) <= 2)
        assertTrue("끄는 만큼 넓어져야 합니다", rect[2] > rect[0] + 60 && rect[3] > rect[1] + 20)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.btnOcrRegionApply).visibility)
    }

    @Test
    fun `영역은 사진 픽셀 좌표로 바뀌어 저장된다`() {
        val activity = launch()
        activity.applyLoadedPhoto(photo())
        activity.findViewById<View>(R.id.modeCardOcr).performClick()
        val mask = activity.findViewById<MaskOverlayView>(R.id.maskView)

        // 화면 좌표 → 사진 좌표 변환은 확대·이동을 반영한 mapper 가 합니다.
        val photoView = activity.findViewById<ZoomImageView>(R.id.photoView)
        val expectedLeft = photoView.toImage(142f, 77f)
        val expectedRight = photoView.toImage(193f, 97f)
        drag(mask, 142f, 77f, 193f, 97f)

        val rect = mask.regionPixels()!!
        assertTrue(kotlin.math.abs(expectedLeft.x.toInt() - rect[0]) <= 1)
        assertTrue(kotlin.math.abs(expectedLeft.y.toInt() - rect[1]) <= 1)
        assertTrue(kotlin.math.abs(expectedRight.x.toInt() - rect[2]) <= 1)
        assertTrue(kotlin.math.abs(expectedRight.y.toInt() - rect[3]) <= 1)
    }

    @Test
    fun `너무 작은 손가락 떨림은 영역으로 치지 않는다`() {
        val activity = launch()
        activity.applyLoadedPhoto(photo())
        activity.findViewById<View>(R.id.modeCardOcr).performClick()
        val mask = activity.findViewById<MaskOverlayView>(R.id.maskView)

        drag(mask, 142f, 77f, 144f, 78f)
        assertNull(mask.regionPixels())
        assertEquals(View.GONE, activity.findViewById<View>(R.id.btnOcrRegionApply).visibility)
    }

    @Test
    fun `영역 지정 중에는 한 손가락 이동이 사진을 밀지 않는다`() {
        val activity = launch()
        activity.applyLoadedPhoto(photo())
        activity.findViewById<View>(R.id.modeCardOcr).performClick()
        assertEquals(false, activity.findViewById<ZoomImageView>(R.id.photoView).panEnabled)

        activity.findViewById<View>(R.id.btnOcrRegion).performClick()
        assertEquals(true, activity.findViewById<ZoomImageView>(R.id.photoView).panEnabled)
        assertNull(activity.findViewById<MaskOverlayView>(R.id.maskView).regionPixels())
    }
}
