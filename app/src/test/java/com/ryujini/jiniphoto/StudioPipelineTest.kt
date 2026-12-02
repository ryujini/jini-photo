package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.RetouchPreset
import com.ryujini.jiniphoto.retouch.RetouchQuality
import com.ryujini.jiniphoto.retouch.RetouchSettings
import com.ryujini.jiniphoto.retouch.StudioPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 파이프라인 전체 — 얼굴이 없으면 그대로, 피부만 깔끔은 윤곽을 건드리지 않음, 품질별 격자. */
class StudioPipelineTest {

    private fun noise(width: Int, height: Int, seed: Int = 1): IntArray {
        val random = Random(seed)
        return IntArray(width * height) {
            val r = 180 + random.nextInt(-25, 26)
            val g = 150 + random.nextInt(-25, 26)
            val b = 130 + random.nextInt(-25, 26)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun run(
        pixels: IntArray,
        width: Int,
        height: Int,
        settings: RetouchSettings,
        quality: RetouchQuality = RetouchQuality.HQ,
        faces: List<com.ryujini.jiniphoto.retouch.FaceMesh> = emptyList(),
        pose: List<com.ryujini.jiniphoto.retouch.Pt?> = emptyList(),
        personMask: FloatArray? = null
    ): IntArray = StudioPipeline().run(
        StudioPipeline.Input(
            pixels = pixels,
            width = width,
            height = height,
            faces = faces,
            pose = pose,
            personMask = personMask,
            settings = settings,
            quality = quality
        )
    ).pixels

    @Test
    fun `얼굴을 못 찾으면 사진이 그대로 남는다`() {
        val width = 40
        val height = 40
        val pixels = noise(width, height)
        val result = run(pixels, width, height, RetouchPreset.STUDIO_PORTRAIT.settings)
        assertTrue(pixels.contentEquals(result))
    }

    @Test
    fun `피부만 깔끔 프리셋은 잡티만 정리하고 윤곽은 그대로`() {
        val width = 120
        val height = 160
        val pixels = noise(width, height, seed = 9)
        val face = TestFaceMesh.face(centerX = 60f, centerY = 70f, width = 80f, height = 100f)
        val result = run(
            pixels, width, height, RetouchPreset.SKIN_ONLY.settings,
            faces = listOf(face)
        )
        assertNotEquals("피부는 달라져야 합니다", pixels[45 * width + 60], result[45 * width + 60])
        assertEquals("얼굴 밖은 그대로", pixels[5 * width + 5], result[5 * width + 5])
    }

    @Test
    fun `윤곽 보정이 없는 프리셋은 메시 워핑을 쓰지 않는다`() {
        val face = TestFaceMesh.face()
        val pipeline = StudioPipeline()
        val controls = pipeline.warpControls(
            StudioPipeline.Input(
                pixels = IntArray(10),
                width = 10,
                height = 10,
                faces = listOf(face),
                settings = RetouchPreset.SKIN_ONLY.settings
            ),
            RetouchPreset.SKIN_ONLY.settings
        )
        assertTrue(controls.isEmpty())
    }

    @Test
    fun `품질별 메시 격자 크기`() {
        val pipeline = StudioPipeline()
        val studio = RetouchPreset.STUDIO_PORTRAIT.settings
        val idPhoto = RetouchPreset.ID_PHOTO.settings
        assertEquals(160, pipeline.gridSize(studio, RetouchQuality.HQ))
        assertEquals(128, pipeline.gridSize(idPhoto, RetouchQuality.HQ))
        assertEquals("빠른 보정은 격자를 96 으로 낮춥니다", 96, pipeline.gridSize(studio, RetouchQuality.FAST))
        assertEquals(96, pipeline.gridSize(idPhoto, RetouchQuality.FAST))
    }

    @Test
    fun `빠른 보정은 몸매 슬림을 쓰지 않고 고퀄리티만 포즈를 쓴다`() {
        assertTrue(RetouchQuality.HQ.usePose)
        assertTrue(RetouchQuality.HQ.poseSegmentation)
        assertEquals(3, RetouchQuality.HQ.numFaces)
        assertEquals(0.75f, RetouchQuality.HQ.minConfidence, 0.0001f)
        assertEquals(1600, RetouchQuality.HQ.workMaxDim)

        assertTrue(!RetouchQuality.FAST.usePose)
        assertTrue(!RetouchQuality.FAST.poseSegmentation)
        assertEquals(1, RetouchQuality.FAST.numFaces)
        assertEquals(1280, RetouchQuality.FAST.workMaxDim)
    }

    @Test
    fun `몸매 마스크가 있으면 몸매 워핑 이동점이 생긴다`() {
        val width = 160
        val height = 200
        val mask = FloatArray(width * height)
        for (y in 30 until 170) {
            for (x in 50 until 110) mask[y * width + x] = 1f
        }
        val pose = MutableList<com.ryujini.jiniphoto.retouch.Pt?>(33) { null }
        pose[11] = com.ryujini.jiniphoto.retouch.Pt(60f, 35f)
        pose[12] = com.ryujini.jiniphoto.retouch.Pt(100f, 35f)
        pose[23] = com.ryujini.jiniphoto.retouch.Pt(60f, 100f)
        pose[24] = com.ryujini.jiniphoto.retouch.Pt(100f, 100f)
        pose[25] = com.ryujini.jiniphoto.retouch.Pt(60f, 165f)
        pose[26] = com.ryujini.jiniphoto.retouch.Pt(100f, 165f)

        val pipeline = StudioPipeline()
        val settings = RetouchPreset.FULL_BODY.settings
        val controls = pipeline.warpControls(
            StudioPipeline.Input(
                pixels = IntArray(width * height),
                width = width,
                height = height,
                pose = pose,
                personMask = mask,
                settings = settings
            ),
            settings
        )
        assertTrue("몸매 이동점이 있어야 합니다", controls.isNotEmpty())
        assertTrue(controls.any { it.dx > 0f } && controls.any { it.dx < 0f })
    }
}
