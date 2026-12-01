package com.ryujini.jiniphoto

import android.graphics.Bitmap
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import com.ryujini.jiniphoto.retouch.DetailSlider
import com.ryujini.jiniphoto.retouch.RetouchPreset
import com.ryujini.jiniphoto.retouch.RetouchQuality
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
 * 스튜디오 인물 보정 화면(Robolectric).
 *
 * - 캐리커처 · AI 지우개는 UI 에서 완전히 사라졌다.
 * - 프리셋 5종 + 상세 조절 · 빠른/고퀄리티 전환이 실제 화면에서 동작한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RetouchPanelUiTest {

    private fun launch(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun photo(): Bitmap = Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888)

    private fun ready(): MainActivity = launch().apply {
        applyLoadedPhoto(photo())
        findViewById<View>(R.id.modeCardRetouch).performClick()
    }

    @Test
    fun `보정 탭을 누르면 프리셋 패널이 보인다`() {
        val activity = ready()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.retouchPanel).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.btnPresetIdPhoto).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.btnPresetDetail).visibility)
    }

    @Test
    fun `캐리커처와 AI 지우개는 화면과 문자열에서 사라졌다`() {
        val activity = launch()
        val packageName = activity.packageName
        for (name in listOf("mode_caricature", "mode_eraser", "eraser_apply", "lama_label")) {
            assertEquals(
                "$name 문자열이 남아 있으면 안 됩니다",
                0,
                activity.resources.getIdentifier(name, "string", packageName)
            )
        }
        for (name in listOf("modeCardCaricature", "modeCardEraser", "eraserPanel")) {
            assertEquals(
                "$name 뷰가 남아 있으면 안 됩니다",
                0,
                activity.resources.getIdentifier(name, "id", packageName)
            )
        }
        val labels = listOf(
            R.id.modeCardRetouch, R.id.modeCardOcr
        ).size
        assertEquals("모드 탭은 인물 보정 · 글자 추출 두 개", 2, labels)
    }

    @Test
    fun `프리셋을 고르면 그 수치가 그대로 적용된다`() {
        val activity = ready()
        activity.findViewById<View>(R.id.btnPresetFullBody).performClick()

        assertEquals(RetouchPreset.FULL_BODY, activity.selectedPreset)
        assertEquals(RetouchPreset.FULL_BODY.settings, activity.retouchSettings)
        assertTrue(!activity.detailOpen)
    }

    @Test
    fun `피부만 깔끔을 고르면 윤곽 수치가 0`() {
        val activity = ready()
        activity.findViewById<View>(R.id.btnPresetSkin).performClick()

        assertEquals(RetouchPreset.SKIN_ONLY, activity.selectedPreset)
        assertEquals(0f, activity.retouchSettings.jawSlimStrength, 0f)
        assertEquals(0f, activity.retouchSettings.bodySlimStrength, 0f)
    }

    @Test
    fun `빠른 보정과 고퀄리티를 오갈 수 있다`() {
        val activity = ready()
        assertEquals(RetouchQuality.HQ, activity.retouchQuality)

        activity.findViewById<View>(R.id.btnQualityFast).performClick()
        assertEquals(RetouchQuality.FAST, activity.retouchQuality)
        assertTrue(
            activity.findViewById<TextView>(R.id.retouchHint).text.contains("몸매")
        )

        activity.findViewById<View>(R.id.btnQualityHq).performClick()
        assertEquals(RetouchQuality.HQ, activity.retouchQuality)
    }

    @Test
    fun `상세 조절을 누르면 슬라이더 일곱 개가 나온다`() {
        val activity = ready()
        activity.findViewById<View>(R.id.btnPresetDetail).performClick()

        assertTrue(activity.detailOpen)
        assertNull("상세 조절 중에는 프리셋이 선택되지 않습니다", activity.selectedPreset)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.detailScroll).visibility)
        val sliders = listOf(
            R.id.seekJaw, R.id.seekCheek, R.id.seekChin, R.id.seekBody,
            R.id.seekBlemish, R.id.seekTone, R.id.seekTexture
        )
        for (id in sliders) {
            assertNotNull(activity.findViewById<SeekBar>(id))
            assertEquals(View.VISIBLE, activity.findViewById<SeekBar>(id).visibility)
        }
        assertEquals(
            DetailSlider.jawProgress(RetouchPreset.DETAIL_BASE.jawSlimStrength),
            activity.findViewById<SeekBar>(R.id.seekJaw).progress
        )
    }

    @Test
    fun `슬라이더를 움직이면 보정 수치가 바뀐다`() {
        val activity = ready()
        activity.findViewById<View>(R.id.btnPresetDetail).performClick()

        val jaw = activity.findViewById<SeekBar>(R.id.seekJaw)
        jaw.progress = 1000
        assertEquals(0.06f, activity.retouchSettings.jawSlimStrength, 0.0005f)

        val chin = activity.findViewById<SeekBar>(R.id.seekChin)
        chin.progress = 0
        assertTrue("턱 길이 왼쪽 끝은 짧게", activity.retouchSettings.chinLengthOffset < 0f)

        val texture = activity.findViewById<SeekBar>(R.id.seekTexture)
        texture.progress = 1000
        assertEquals(1.35f, activity.retouchSettings.highFreqTextureGain, 0.001f)
    }

    @Test
    fun `다른 탭으로 옮기면 보정 패널이 닫힌다`() {
        val activity = ready()
        activity.findViewById<View>(R.id.modeCardOcr).performClick()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.retouchPanel).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.ocrPanel).visibility)
    }
}
