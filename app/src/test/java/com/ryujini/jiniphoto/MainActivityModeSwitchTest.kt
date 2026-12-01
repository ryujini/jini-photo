package com.ryujini.jiniphoto

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewParent
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 요구사항 v1.1.1-2 를 실제 화면에서 확인합니다(Robolectric).
 *
 * - 저장하지 않은 채 다른 모드 탭을 누르면 화면이 원본으로 돌아간다.
 * - 저장을 마친 뒤에는 탭을 옮겨도 저장한 사진이 남는다.
 * - 저장 버튼은 가로 스크롤 밖에 고정되어 늘 보이고, 저장할 것이 있으면 색이 채워진다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityModeSwitchTest {

    private fun launch(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun bitmap(color: Int, width: Int = 24, height: Int = 16): Bitmap =
        Bitmap.createBitmap(IntArray(width * height) { color }, width, height, Bitmap.Config.ARGB_8888)

    private fun screenBitmap(activity: MainActivity): Bitmap? =
        (activity.findViewById<ImageView>(R.id.photoView).drawable as? BitmapDrawable)?.bitmap

    private fun tap(activity: MainActivity, id: Int) {
        activity.findViewById<View>(id).performClick()
    }

    @Test
    fun `저장하지 않은 편집은 다른 탭을 누르면 원본으로 돌아간다`() {
        val activity = launch()
        val original = bitmap(0xFF102030.toInt())
        activity.applyLoadedPhoto(original)

        val edited = bitmap(0xFFAA0000.toInt())
        activity.applyEditedImage(edited)
        assertSame("편집 결과가 화면에 있어야 합니다", edited, screenBitmap(activity))
        assertTrue(activity.session.dirty)

        tap(activity, R.id.modeCardEraser)

        assertSame("탭을 옮기면 원본으로 복원", original, screenBitmap(activity))
        assertSame(original, activity.session.current)
        assertFalse(activity.session.dirty)
        assertFalse("버린 편집은 되돌릴 수 없습니다", activity.session.canUndo)
    }

    @Test
    fun `저장한 사진은 다른 탭으로 옮겨도 그대로 남는다`() {
        val activity = launch()
        val original = bitmap(0xFF102030.toInt())
        activity.applyLoadedPhoto(original)

        val edited = bitmap(0xFF00AA00.toInt())
        activity.applyEditedImage(edited)
        activity.onImageSaved()

        tap(activity, R.id.modeCardOcr)

        assertSame("저장한 편집은 유지", edited, screenBitmap(activity))
        assertSame("저장하면 그 사진이 새 기준", edited, activity.session.current)
        assertFalse(activity.session.dirty)
    }

    @Test
    fun `같은 탭을 다시 눌러도 편집이 사라지지 않는다`() {
        val activity = launch()
        activity.applyLoadedPhoto(bitmap(0xFF101010.toInt()))
        val edited = bitmap(0xFF202020.toInt())
        activity.applyEditedImage(edited)

        tap(activity, R.id.modeCardEraser)
        // 이미 ERASER 탭이므로, 같은 탭을 다시 눌러도 버리지 않습니다.
        val before = activity.session.current
        tap(activity, R.id.modeCardEraser)
        assertSame(before, activity.session.current)
    }

    @Test
    fun `저장 버튼은 스크롤 밖에 고정되어 늘 보인다`() {
        val activity = launch()
        val save = activity.findViewById<TextView>(R.id.btnSave)

        assertEquals(View.VISIBLE, save.visibility)
        var parent: ViewParent? = save.parent
        var insideScroll = false
        while (parent != null) {
            if (parent is HorizontalScrollView) insideScroll = true
            parent = parent.parent
        }
        assertFalse("가로 스크롤 안에 있으면 밀려서 안 보일 수 있습니다", insideScroll)
        assertTrue("버튼 글자에 저장이 보여야 합니다", save.text.contains("저장"))
    }

    @Test
    fun `저장할 편집이 생기면 저장 버튼이 색으로 강조된다`() {
        val activity = launch()
        activity.applyLoadedPhoto(bitmap(0xFF333333.toInt()))
        val before = activity.findViewById<TextView>(R.id.btnSave).background

        activity.applyEditedImage(bitmap(0xFF444444.toInt()))
        val after = activity.findViewById<TextView>(R.id.btnSave).background

        assertNotSame("저장할 것이 있으면 버튼 모양이 바뀌어야 합니다", before, after)
        assertTrue(activity.findViewById<TextView>(R.id.btnSave).text.contains("저장"))
        assertEquals(
            "저장하지 않은 편집 안내가 보여야 합니다",
            View.VISIBLE,
            activity.findViewById<View>(R.id.statusChip).visibility
        )
    }
}
