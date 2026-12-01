package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.FaceShape
import com.ryujini.jiniphoto.retouch.PortraitPipeline
import com.ryujini.jiniphoto.retouch.Pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 인물 보정 파이프라인 — 인물·배경 분리, 얼굴 잡티, 슬림 워핑이 실제로 적용되는지.
 */
class PortraitPipelineTest {

    private val width = 120
    private val height = 120

    private fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    private fun ch(pixel: Int, shift: Int) = (pixel shr shift) and 0xFF

    private fun checker(freq: Int): IntArray = IntArray(width * height) { index ->
        val x = index % width
        val y = index / width
        val bump = if ((x / freq + y / freq) % 2 == 0) 18 else -18
        argb(150 + bump, 120 + bump, 105 + bump)
    }

    @Test
    fun `인물은 선명하게 남고 배경만 흐려진다`() {
        // 배경은 좌우로 번갈아 색이 바뀌는 무늬(흐리면 평균에 가까워집니다).
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            if (x % 2 == 0) argb(240, 240, 240) else argb(0, 0, 0)
        }
        val person = ByteArray(width * height) { 0 }
        for (y in 40..80) for (x in 40..80) person[y * width + x] = 255.toByte()

        val pipeline = PortraitPipeline(bokehStrength = 0.8f, skinStrength = 0f, slimAmount = 0f)
        val result = pipeline.run(
            PortraitPipeline.Input(pixels, width, height, personAlpha = person)
        )

        val insidePerson = 60 * width + 60
        assertEquals("인물은 흐려지지 않습니다", pixels[insidePerson], result[insidePerson])

        val background = 10 * width + 10
        assertTrue(
            "배경은 흐려져야 합니다",
            result[background] != pixels[background]
        )
    }

    @Test
    fun `얼굴 잡티는 줄고 눈은 그대로다`() {
        val pixels = checker(1)
        val face = FaceShape(
            oval = listOf(Pt(20f, 20f), Pt(100f, 20f), Pt(100f, 100f), Pt(20f, 100f)),
            eyes = listOf(listOf(Pt(30f, 45f), Pt(50f, 45f), Pt(50f, 55f), Pt(30f, 55f)))
        )
        val pipeline = PortraitPipeline(bokehStrength = 0f, skinStrength = 0.9f, slimAmount = 0f)
        val result = pipeline.run(
            PortraitPipeline.Input(pixels, width, height, faces = listOf(face))
        )

        fun spread(values: IntArray): Int {
            var min = 255
            var max = 0
            for (y in 70..78) {
                for (x in 70..78) {
                    val red = ch(values[y * width + x], 16)
                    if (red < min) min = red
                    if (red > max) max = red
                }
            }
            return max - min
        }
        val before = spread(pixels)
        val after = spread(result)
        assertTrue("피부 결이 부드러워져야 합니다 ($before -> $after)", after < before)

        // 눈 영역(30~50, 45~55)은 손대지 않습니다.
        assertEquals("눈은 그대로", pixels[50 * width + 40], result[50 * width + 40])
    }

    @Test
    fun `피부가 조금 화사해진다`() {
        val pixels = IntArray(width * height) { argb(150, 120, 105) }
        val face = FaceShape(
            oval = listOf(Pt(20f, 20f), Pt(100f, 20f), Pt(100f, 100f), Pt(20f, 100f))
        )
        val pipeline = PortraitPipeline(bokehStrength = 0f, skinStrength = 1f, slimAmount = 0f)
        val result = pipeline.run(
            PortraitPipeline.Input(pixels, width, height, faces = listOf(face))
        )
        val before = ch(pixels[60 * width + 60], 16)
        val after = ch(result[60 * width + 60], 16)
        assertTrue("피부가 조금 밝아져야 합니다 ($before -> $after)", after > before)
    }

    @Test
    fun `포즈가 있으면 몸이 조금 슬림해진다`() {
        val pixels = IntArray(width * height) { argb(0, 0, 0) }
        for (y in 50..110) for (x in 50..70) pixels[y * width + x] = argb(250, 250, 250)

        val pose = ArrayList<Pt?>(33)
        for (i in 0 until 33) pose.add(null)
        pose[com.ryujini.jiniphoto.retouch.SlimWarp.LEFT_SHOULDER] = Pt(52f, 55f)
        pose[com.ryujini.jiniphoto.retouch.SlimWarp.RIGHT_SHOULDER] = Pt(68f, 55f)
        pose[com.ryujini.jiniphoto.retouch.SlimWarp.LEFT_HIP] = Pt(53f, 90f)
        pose[com.ryujini.jiniphoto.retouch.SlimWarp.RIGHT_HIP] = Pt(67f, 90f)

        val pipeline = PortraitPipeline(bokehStrength = 0f, skinStrength = 0f, slimAmount = 0.07f)
        val result = pipeline.run(
            PortraitPipeline.Input(pixels, width, height, pose = pose)
        )

        fun bodyMass(values: IntArray, y: Int): Double {
            var sum = 0.0
            for (x in 0 until width) sum += ch(values[y * width + x], 16) / 255.0
            return sum
        }

        val before = bodyMass(pixels, 72)
        val after = bodyMass(result, 72)
        assertTrue("허리 폭이 줄어야 합니다 ($before -> $after)", after < before)
    }

    @Test
    fun `인물 마스크가 없으면 배경 흐림을 건너뛴다`() {
        val pixels = checker(2)
        val pipeline = PortraitPipeline(bokehStrength = 0.9f, skinStrength = 0f, slimAmount = 0f)
        val result = pipeline.run(PortraitPipeline.Input(pixels, width, height, personAlpha = null))
        assertTrue("아무것도 바뀌지 않아야 합니다", pixels.contentEquals(result))
    }

    @Test
    fun `세 가지 보정을 한 번에 적용해도 사진 크기가 유지된다`() {
        val pixels = checker(1)
        val person = ByteArray(width * height) { 255.toByte() }
        val face = FaceShape(
            oval = listOf(Pt(20f, 20f), Pt(100f, 20f), Pt(100f, 100f), Pt(20f, 100f))
        )
        val pose = ArrayList<Pt?>(33)
        for (i in 0 until 33) pose.add(null)
        pose[com.ryujini.jiniphoto.retouch.SlimWarp.LEFT_SHOULDER] = Pt(40f, 30f)
        pose[com.ryujini.jiniphoto.retouch.SlimWarp.RIGHT_SHOULDER] = Pt(80f, 30f)
        pose[com.ryujini.jiniphoto.retouch.SlimWarp.LEFT_HIP] = Pt(45f, 100f)
        pose[com.ryujini.jiniphoto.retouch.SlimWarp.RIGHT_HIP] = Pt(75f, 100f)

        val result = PortraitPipeline().run(
            PortraitPipeline.Input(pixels, width, height, person, listOf(face), pose)
        )
        assertEquals("픽셀 수가 같아야 합니다", pixels.size, result.size)
        assertTrue("알파는 그대로", result.all { abs(ch(it, 24) - 255) <= 1 })
    }
}
