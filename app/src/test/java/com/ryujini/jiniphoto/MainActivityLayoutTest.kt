package com.ryujini.jiniphoto

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import androidx.appcompat.widget.SwitchCompat
import androidx.appcompat.app.AlertDialog
import com.ryujini.jiniphoto.engine.net.NetworkSettings
import com.ryujini.jiniphoto.retouch.RetouchPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * 화면 구성(Robolectric) — 상세 조절이 사진을 줄이지 않는지, 설정의 인터넷 토글, 증명사진 규격 선택.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityLayoutTest {

    private fun launch(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun photo(): Bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)

    private fun ready(): MainActivity = launch().apply {
        applyLoadedPhoto(photo())
        findViewById<View>(R.id.modeCardRetouch).performClick()
    }

    /** 화면 크기를 정해 실제로 배치합니다(Robolectric 은 자동 재배치를 하지 않습니다). */
    private fun layout(activity: MainActivity): View {
        val root = activity.window.decorView
        val width = 1080
        val height = 1920
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, width, height)
        return root
    }

    @Before
    fun resetNetwork() {
        NetworkSettings.clearCache()
        NetworkSettings.setAllowed(RuntimeEnvironmentHolder.context, true)
    }

    @Test
    fun `상세 조절을 열어도 사진 영역은 작아지지 않는다`() {
        val activity = ready()
        layout(activity)
        val photoView = activity.findViewById<View>(R.id.photoView)
        val before = photoView.height
        assertTrue("사진이 보여야 합니다 ($before)", before > 0)

        activity.findViewById<View>(R.id.btnPresetDetail).performClick()
        layout(activity)

        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.detailSheet).visibility)
        assertEquals("슬라이더를 펼쳐도 사진 높이는 그대로", before, photoView.height)
    }

    @Test
    fun `상세 조절 시트는 사진과 같은 세로 줄에 들어가지 않는다`() {
        val activity = ready()
        layout(activity)
        val sheet = activity.findViewById<View>(R.id.detailSheet)
        val column = activity.findViewById<ViewGroup>(R.id.photoContainer).parent

        var parent: ViewParent? = sheet.parent
        var insideColumn = false
        while (parent != null) {
            if (parent === column) insideColumn = true
            parent = parent.parent
        }
        assertTrue("시트가 사진과 같은 세로 줄 안에 있으면 사진이 작아집니다", !insideColumn)
    }

    @Test
    fun `증명 여권을 고르면 규격 선택이 나타난다`() {
        val activity = ready()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.idSpecRow).visibility)

        activity.findViewById<View>(R.id.btnPresetIdPhoto).performClick()

        assertEquals(RetouchPreset.ID_PHOTO, activity.selectedPreset)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.idSpecRow).visibility)

        activity.findViewById<View>(R.id.btnSpecPassport).performClick()
        assertTrue("여권 규격으로 바뀌어야 합니다", activity.retouchSettings.idPhotoAspect > 0.77f)
    }

    @Test
    fun `설정에서 외부 인터넷 연결을 끄면 업데이트 확인이 잠긴다`() {
        val activity = launch()
        NetworkSettings.setAllowed(activity, true)
        activity.findViewById<View>(R.id.btnSettings).performClick()

        val dialog = ShadowDialog.getLatestDialog() as? AlertDialog
        assertNotNull("설정 창이 열려야 합니다", dialog)
        val switch = dialog!!.findViewById<SwitchCompat>(R.id.switchNetwork)!!
        assertTrue("기본값은 켜짐", switch.isChecked)

        switch.isChecked = false

        assertTrue("꺼 두면 다시 켜기 전까지 꺼진 채로", !NetworkSettings.isAllowed(activity))
        assertEquals(false, dialog.findViewById<View>(R.id.btnCheckUpdate)!!.isEnabled)

        switch.isChecked = true
        assertTrue(NetworkSettings.isAllowed(activity))
        assertEquals(true, dialog.findViewById<View>(R.id.btnCheckUpdate)!!.isEnabled)
    }
}

/** Robolectric 애플리케이션 컨텍스트를 @Before 에서 쓰기 위한 작은 도우미. */
private object RuntimeEnvironmentHolder {
    val context: android.content.Context
        get() = org.robolectric.RuntimeEnvironment.getApplication()
}
