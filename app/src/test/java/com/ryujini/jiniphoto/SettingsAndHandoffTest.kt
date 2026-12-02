package com.ryujini.jiniphoto

import android.content.Context
import com.ryujini.jiniphoto.engine.net.NetworkSettings
import com.ryujini.jiniphoto.retouch.RetouchPreset
import com.ryujini.jiniphoto.retouch.RetouchSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 공통 설정 — '외부 인터넷 연결 허용' 기본값, 보정 수치 전달(서비스 ↔ 화면).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsAndHandoffTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        NetworkSettings.clearCache()
        context.getSharedPreferences(NetworkSettings.FILE, Context.MODE_PRIVATE)
            .edit().clear().commit()
        NetworkSettings.clearCache()
    }

    @Test
    fun `외부 인터넷 연결은 기본으로 켜져 있다`() {
        assertTrue(NetworkSettings.isAllowed(context))
    }

    @Test
    fun `꺼 두면 다시 켜기 전까지 꺼진 채로 남는다`() {
        NetworkSettings.setAllowed(context, false)
        NetworkSettings.clearCache()
        assertTrue(!NetworkSettings.isAllowed(context))

        NetworkSettings.setAllowed(context, true)
        NetworkSettings.clearCache()
        assertTrue(NetworkSettings.isAllowed(context))
    }

    @Test
    fun `보정 수치는 서비스로 넘겼다가 그대로 돌아온다`() {
        val settings = RetouchPreset.ID_PHOTO.settings
        val restored = RetouchSettings.fromFloatArray(settings.toFloatArray())
        assertNotNull(restored)
        assertEquals(settings, restored)
    }

    @Test
    fun `상세 조절 수치도 잃지 않고 돌아온다`() {
        val settings = RetouchPreset.STUDIO_PORTRAIT.settings.copy(
            jawSlimStrength = 0.051f,
            cheekSlimStrength = 0.034f,
            chinLengthOffset = -0.012f,
            bodySlimStrength = 0.041f,
            fineMix = 0.9f,
            broadMix = 0.7f,
            skinTone = 0.05f,
            highFreqTextureGain = 1.31f
        )
        val restored = RetouchSettings.fromFloatArray(settings.toFloatArray())
        assertEquals(settings, restored)
    }

    @Test
    fun `잘못된 배열은 받지 않는다`() {
        assertEquals(null, RetouchSettings.fromFloatArray(null))
        assertEquals(null, RetouchSettings.fromFloatArray(floatArrayOf(1f, 2f)))
    }
}
