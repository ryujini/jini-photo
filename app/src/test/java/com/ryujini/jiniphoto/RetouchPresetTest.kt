package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.DetailSlider
import com.ryujini.jiniphoto.retouch.RetouchPreset
import com.ryujini.jiniphoto.retouch.RetouchSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 프리셋 수치가 요구사항 그대로인지, 상세 조절 슬라이더가 그 수치로 되돌아오는지. */
class RetouchPresetTest {

    private fun assertClose(expected: Float, actual: Float, tolerance: Float = 1e-6f) {
        assertEquals(expected, actual, tolerance)
    }

    @Test
    fun `증명 여권 프리셋은 정해진 수치 그대로`() {
        val s = RetouchPreset.ID_PHOTO.settings
        assertEquals("증명·여권", RetouchPreset.ID_PHOTO.title)
        assertEquals(128, s.meshGridSize)
        assertClose(0.016f, s.jawSlimStrength)
        assertClose(0.012f, s.cheekSlimStrength)
        assertClose(-0.004f, s.chinLengthOffset)
        assertClose(0.42f, s.warpRadiusRatio)
        assertClose(0.012f, s.bodySlimStrength)
        assertClose(0.005f, s.fineBlurRadiusRatio)
        assertClose(0.055f, s.broadBlurRadiusRatio)
        assertClose(0.42f, s.fineMix)
        assertClose(0.32f, s.broadMix)
        assertClose(1.05f, s.highFreqTextureGain)
        assertClose(0.015f, s.maskFeatherRatio)
    }

    @Test
    fun `스튜디오 화보 프리셋은 정해진 수치 그대로`() {
        val s = RetouchPreset.STUDIO_PORTRAIT.settings
        assertEquals("스튜디오 화보", RetouchPreset.STUDIO_PORTRAIT.title)
        assertEquals(160, s.meshGridSize)
        assertClose(0.028f, s.jawSlimStrength)
        assertClose(0.022f, s.cheekSlimStrength)
        assertClose(-0.008f, s.chinLengthOffset)
        assertClose(0.48f, s.warpRadiusRatio)
        assertClose(0.024f, s.bodySlimStrength)
        assertClose(0.006f, s.fineBlurRadiusRatio)
        assertClose(0.070f, s.broadBlurRadiusRatio)
        assertClose(0.62f, s.fineMix)
        assertClose(0.47f, s.broadMix)
        assertClose(1.10f, s.highFreqTextureGain)
        assertClose(0.020f, s.maskFeatherRatio)
    }

    @Test
    fun `전신 스냅 프리셋은 정해진 수치 그대로`() {
        val s = RetouchPreset.FULL_BODY.settings
        assertEquals("전신 스냅", RetouchPreset.FULL_BODY.title)
        assertEquals(160, s.meshGridSize)
        assertClose(0.018f, s.jawSlimStrength)
        assertClose(0.014f, s.cheekSlimStrength)
        assertClose(-0.003f, s.chinLengthOffset)
        assertClose(0.36f, s.warpRadiusRatio)
        assertClose(0.030f, s.bodySlimStrength)
        assertClose(0.005f, s.fineBlurRadiusRatio)
        assertClose(0.060f, s.broadBlurRadiusRatio)
        assertClose(0.50f, s.fineMix)
        assertClose(0.38f, s.broadMix)
        assertClose(1.05f, s.highFreqTextureGain)
        assertClose(0.018f, s.maskFeatherRatio)
    }

    @Test
    fun `피부만 깔끔은 윤곽을 전혀 건드리지 않는다`() {
        val s = RetouchPreset.SKIN_ONLY.settings
        assertTrue(s.warpsNothing)
        assertClose(0f, s.jawSlimStrength)
        assertClose(0f, s.cheekSlimStrength)
        assertClose(0f, s.chinLengthOffset)
        assertClose(0f, s.bodySlimStrength)
        assertTrue("피부 정돈은 남아 있어야 합니다", s.fineMix > 0f && s.broadMix > 0f)
    }

    @Test
    fun `뷰티 셀카는 스튜디오보다 윤곽과 잡티 정리가 강하다`() {
        val beauty = RetouchPreset.BEAUTY_SELFIE.settings
        val studio = RetouchPreset.STUDIO_PORTRAIT.settings
        assertTrue(beauty.jawSlimStrength > studio.jawSlimStrength)
        assertTrue(beauty.cheekSlimStrength > studio.cheekSlimStrength)
        assertTrue(beauty.fineMix > studio.fineMix)
        assertTrue(beauty.broadMix > studio.broadMix)
        assertTrue(beauty.highFreqTextureGain > studio.highFreqTextureGain)
        // v1.1.5: 어떤 프리셋도 피부를 블러로 덮지 않습니다 (잡티 세기 0.8 이하, 피부결 100% 이상).
        for (preset in RetouchPreset.ordered) {
            assertTrue("${preset.title}: 잡티 세기가 과하면 흐려집니다", preset.settings.fineMix <= 0.8f)
            assertTrue(
                "${preset.title}: 피부결은 100% 이상 살아 있어야 합니다",
                preset.settings.highFreqTextureGain >= 1.0f
            )
        }
    }

    @Test
    fun `프리셋은 안내한 순서대로 다섯 개`() {
        assertEquals(
            listOf("증명·여권", "스튜디오 화보", "전신 스냅", "뷰티 셀카", "피부만 깔끔"),
            RetouchPreset.ordered.map { it.title }
        )
        assertEquals(RetouchPreset.STUDIO_PORTRAIT.settings, RetouchPreset.DETAIL_BASE)
    }

    @Test
    fun `상세 조절 슬라이더는 프리셋 수치로 되돌아온다`() {
        val original = RetouchPreset.STUDIO_PORTRAIT.settings
        val rebuilt = DetailSlider.apply(
            base = RetouchSettings(),
            jawProgress = DetailSlider.jawProgress(original.jawSlimStrength),
            cheekProgress = DetailSlider.cheekProgress(original.cheekSlimStrength),
            chinProgress = DetailSlider.chinProgress(original.chinLengthOffset),
            bodyProgress = DetailSlider.bodyProgress(original.bodySlimStrength),
            blemishProgress = DetailSlider.blemishProgress(
                DetailSlider.blemish(original.fineMix, original.broadMix)
            ),
            toneProgress = DetailSlider.toneProgress(original.skinTone),
            textureProgress = DetailSlider.textureProgress(original.highFreqTextureGain)
        )
        assertEquals(original.jawSlimStrength, rebuilt.jawSlimStrength, 0.0002f)
        assertEquals(original.cheekSlimStrength, rebuilt.cheekSlimStrength, 0.0002f)
        assertEquals(original.chinLengthOffset, rebuilt.chinLengthOffset, 0.0002f)
        assertEquals(original.bodySlimStrength, rebuilt.bodySlimStrength, 0.0002f)
        assertEquals(original.highFreqTextureGain, rebuilt.highFreqTextureGain, 0.002f)
        assertEquals(original.fineMix, rebuilt.fineMix, 0.002f)
        // 잡티 슬라이더는 하나라 1차 블러 기준으로 되돌리므로 2차는 조금 어긋납니다.
        assertEquals(original.broadMix, rebuilt.broadMix, 0.01f)
    }

    @Test
    fun `턱 길이 슬라이더 가운데는 보정 없음이고 아래는 길게 위는 짧게`() {
        assertEquals(0f, DetailSlider.chin(500), 0.0001f)
        assertTrue(DetailSlider.chin(1000) > 0f)
        assertTrue(DetailSlider.chin(0) < 0f)
        assertEquals(0.06f, DetailSlider.jaw(DetailSlider.MAX), 0.0001f)
        assertEquals(1.35f, DetailSlider.texture(DetailSlider.MAX), 0.0001f)
    }
}
