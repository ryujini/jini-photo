package com.ryujini.jiniphoto

import android.graphics.Bitmap
import android.view.View
import com.ryujini.jiniphoto.image.ZoomState
import com.ryujini.jiniphoto.view.ZoomImageView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 확대·이동한 상태에서 사진만 바꿔도(원본 비교·실시간 미리보기) 배율과 위치가 유지되는지.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZoomImageViewTest {

    private fun photo(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    private fun view(imageWidth: Int = 800, imageHeight: Int = 600): ZoomImageView {
        val view = ZoomImageView(RuntimeEnvironment.getApplication())
        view.setImageBitmap(photo(imageWidth, imageHeight))
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 1080, 1400)
        return view
    }

    @Test
    fun `사진만 바꾸면 확대 배율과 위치가 그대로 남는다`() {
        val view = view()
        view.restoreZoom(ZoomState(2.5f, -180f, -240f))
        val before = view.zoomState
        assertEquals(2.5f, before.scale, 0.001f)

        view.setImageBitmapKeepingZoom(photo(1200, 1600))

        assertEquals("배율이 초기화되면 안 됩니다", before.scale, view.zoomState.scale, 0.001f)
        assertEquals("옮겨 둔 위치가 유지되어야 합니다", before.tx, view.zoomState.tx, 1f)
        assertEquals(before.ty, view.zoomState.ty, 1f)
    }

    @Test
    fun `새 사진을 그냥 올리면 예전처럼 처음 크기로 돌아간다`() {
        val view = view()
        view.restoreZoom(ZoomState(3f, -300f, -300f))
        view.setImageBitmap(photo(400, 300))
        assertEquals(1f, view.zoomState.scale, 0.001f)
    }

    @Test
    fun `화면 밖으로 나간 위치는 안쪽으로 당겨 온다`() {
        val view = view()
        view.restoreZoom(ZoomState(6f, 5000f, 5000f))
        val state = view.zoomState
        assertEquals(6f, state.scale, 0.001f)
        assertEquals("오른쪽으로 넘치지 않게", 0f, state.tx, 0.5f)
        assertEquals("아래로 넘치지 않게", 0f, state.ty, 0.5f)
    }
}
