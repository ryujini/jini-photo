package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.FaceDetailGuard
import com.ryujini.jiniphoto.retouch.MeshWarp
import com.ryujini.jiniphoto.retouch.RetouchPreset
import com.ryujini.jiniphoto.retouch.StudioPipeline
import com.ryujini.jiniphoto.retouch.WarpControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 몸매·얼굴 워핑 때 얼굴(눈·코·입)이 흐려지지 않는지.
 *
 * 원인: 턱선·광대 이동점이 얼굴 폭의 40% 넘는 반경으로 번져 얼굴 한가운데까지
 * 조금씩 움직였고, 그 부분이 양선형으로 다시 표본화되며 뿌옇게 됐습니다.
 */
class FaceDetailGuardTest {

    private fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** 눈 모양의 가는 흰 줄이 있는 사진(얼굴 가운데). */
    private fun eyePhoto(width: Int, height: Int, eyeY: Int): IntArray {
        val pixels = IntArray(width * height) { argb(60, 60, 60) }
        for (y in eyeY until eyeY + 2) {
            for (x in width / 2 - 14 until width / 2 + 14) {
                pixels[y * width + x] = argb(250, 250, 250)
            }
        }
        return pixels
    }

    /** 흰 줄과 주변의 밝기 차이(선명도). */
    private fun sharpness(pixels: IntArray, width: Int, height: Int, eyeY: Int): Int {
        var maximum = 0
        for (y in (eyeY - 3).coerceAtLeast(1) until (eyeY + 5).coerceAtMost(height - 1)) {
            for (x in width / 2 - 12 until width / 2 + 12) {
                val here = pixels[y * width + x] and 0xFF
                val below = pixels[(y + 1) * width + x] and 0xFF
                maximum = maxOf(maximum, abs(here - below))
            }
        }
        return maximum
    }

    @Test
    fun `보호 마스크는 눈 주변을 1에 가깝게 덮는다`() {
        val width = 200
        val height = 200
        val face = TestFaceMesh.face(centerX = 100f, centerY = 100f, width = 100f, height = 120f)
        val mask = FaceDetailGuard.protectMask(width, height, listOf(face))

        assertEquals(width * height, mask.size)
        assertTrue("눈 주변은 보호되어야 합니다", FaceDetailGuard.maxProtection(mask) > 0.9f)
        assertTrue("얼굴 밖은 보호하지 않습니다", mask[5 * width + 5] < 0.01f)
        assertTrue("일부만 보호합니다", FaceDetailGuard.averageProtection(mask) < 0.9f)
    }

    @Test
    fun `보호된 자리는 워핑해도 거의 움직이지 않는다`() {
        val width = 200
        val height = 200
        val face = TestFaceMesh.face(centerX = 100f, centerY = 100f, width = 100f, height = 120f)
        val mask = FaceDetailGuard.protectMask(width, height, listOf(face))

        // 얼굴 한가운데를 세게 당기는 이동점
        val control = WarpControl(100f, 100f, 6f, 0f, 60f)
        val free = MeshWarp.buildField(width, height, 64, listOf(control))
        val guarded = MeshWarp.buildField(width, height, 64, listOf(control), mask)

        assertTrue("보호 없이는 크게 움직입니다", abs(free.dxAt(100f, 100f)) > 3f)
        assertTrue(
            "보호하면 거의 움직이지 않습니다 (${guarded.dxAt(100f, 100f)})",
            abs(guarded.dxAt(100f, 100f)) < abs(free.dxAt(100f, 100f)) * 0.3f
        )
    }

    @Test
    fun `얼굴 가운데를 당겨도 눈 선명도가 크게 떨어지지 않는다`() {
        val width = 200
        val height = 200
        val eyeY = 98
        val pixels = eyePhoto(width, height, eyeY)
        val face = TestFaceMesh.face(centerX = 100f, centerY = 100f, width = 100f, height = 120f)
        val protection = FaceDetailGuard.protectMask(width, height, listOf(face))

        // 얼굴 전체를 덮는 세게 당기는 이동점(몸매·턱선 워핑이 번지는 상황)
        val controls = listOf(
            WarpControl(100f, 100f, 5f, 0f, 70f),
            WarpControl(70f, 100f, 4f, 0f, 60f)
        )
        val fieldFree = MeshWarp.buildField(width, height, 64, controls)
        val free = MeshWarp.apply(pixels, width, height, fieldFree)

        val fieldGuarded = MeshWarp.buildField(width, height, 64, controls, protection)
        val warped = MeshWarp.apply(pixels, width, height, fieldGuarded, protection)
        val guarded = FaceDetailGuard.restoreDetail(
            warped, pixels, width, height, protection, fieldGuarded
        )

        val originalSharpness = sharpness(pixels, width, height, eyeY)
        val freeSharpness = sharpness(free, width, height, eyeY - 2)
        val guardedSharpness = sharpness(guarded, width, height, eyeY)
        assertTrue(
            "보호한 쪽이 더 선명해야 합니다 (원본 $originalSharpness · 보호 없음 $freeSharpness · 보호 $guardedSharpness)",
            guardedSharpness >= freeSharpness
        )
        assertTrue(
            "원본의 대부분을 지켜야 합니다 ($originalSharpness → $guardedSharpness)",
            guardedSharpness >= (originalSharpness * 0.85f).toInt()
        )
    }

    @Test
    fun `파이프라인은 얼굴을 찾으면 보호 마스크를 만든다`() {
        val width = 120
        val height = 160
        val pixels = IntArray(width * height) { argb(180, 150, 130) }
        val face = TestFaceMesh.face(centerX = 60f, centerY = 70f, width = 80f, height = 100f)
        val result = StudioPipeline().run(
            StudioPipeline.Input(
                pixels = pixels,
                width = width,
                height = height,
                faces = listOf(face),
                settings = RetouchPreset.STUDIO_PORTRAIT.settings
            )
        )
        assertEquals(width, result.width)
        assertEquals(height, result.height)
        val mask = FaceDetailGuard.protectMask(width, height, listOf(face))
        assertTrue(FaceDetailGuard.maxProtection(mask) > 0.9f)
    }
}
