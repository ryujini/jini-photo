package com.ryujini.jiniphoto

import android.os.Looper
import com.ryujini.jiniphoto.update.UpdateDownloadUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 내려받기 진행 상태가 화면으로 제대로 전달되는지. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateDownloadUiTest {

    @Before
    fun reset() {
        UpdateDownloadUi.idle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `진행률과 완료를 알린다`() {
        // 다른 테스트의 화면이 남아 있을 수 있으므로 이 버전의 상태만 모읍니다.
        val seen = mutableListOf<UpdateDownloadUi.State>()
        val listener: (UpdateDownloadUi.State) -> Unit = { state ->
            if (state.version == "9.9.9") seen.add(state)
        }

        UpdateDownloadUi.addListener(listener)
        try {
            UpdateDownloadUi.downloading("9.9.9", 50L, 200L, autoInstall = false)
            shadowOf(Looper.getMainLooper()).idle()
            UpdateDownloadUi.ready("9.9.9", 200L, autoInstall = false)
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            UpdateDownloadUi.removeListener(listener)
        }

        val downloading = seen.firstOrNull { it.phase == UpdateDownloadUi.Phase.DOWNLOADING }
        val ready = seen.firstOrNull { it.phase == UpdateDownloadUi.Phase.READY }
        assertNotNull(downloading)
        assertNotNull(ready)
        assertEquals(25, downloading!!.percent)
        assertFalse(downloading.autoInstall)
        assertTrue(downloading.isDownloading)
        assertEquals(100, ready!!.percent)
    }

    @Test
    fun `듣는 화면이 없으면 상태만 남는다`() {
        UpdateDownloadUi.downloading("9.9.9", 10L, 100L, autoInstall = true)

        assertTrue(UpdateDownloadUi.state.isDownloading)
        assertEquals(10, UpdateDownloadUi.state.percent)
        assertTrue(UpdateDownloadUi.state.autoInstall)
    }
}
