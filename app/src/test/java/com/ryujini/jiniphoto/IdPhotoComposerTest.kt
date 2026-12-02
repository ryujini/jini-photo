package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.IdPhotoComposer
import com.ryujini.jiniphoto.retouch.IdPhotoSpec
import com.ryujini.jiniphoto.retouch.RetouchPreset
import com.ryujini.jiniphoto.retouch.RetouchSettings
import com.ryujini.jiniphoto.retouch.withSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 증명·여권 사진 만들기 — 규격 비율, 머리 위치, 얼굴 수평 정렬, 배경 정리.
 */
class IdPhotoComposerTest {

    private fun flat(width: Int, height: Int, color: Int = 0xFF505050.toInt()): IntArray =
        IntArray(width * height) { color }

    private fun mark(pixels: IntArray, width: Int, x: Int, y: Int, color: Int) {
        for (dy in -1..1) {
            for (dx in -1..1) {
                val px = x + dx
                val py = y + dy
                if (px < 0 || py < 0) continue
                if (py * width + px >= pixels.size) continue
                pixels[py * width + px] = color
            }
        }
    }

    private val idPhoto: RetouchSettings = RetouchPreset.ID_PHOTO.settings.withSpec(IdPhotoSpec.ID_CARD)

    @Test
    fun `증명사진은 3대4 비율로 잘린다`() {
        val width = 400
        val height = 300
        val pixels = flat(width, height)
        val face = TestFaceMesh.face(centerX = 200f, centerY = 150f, width = 100f, height = 120f)
        val result = IdPhotoComposer.compose(pixels, width, height, listOf(face), idPhoto)

        assertTrue("규격 크롭이 되어야 합니다", result.cropped)
        val ratio = result.width.toFloat() / result.height
        assertEquals("가로/세로 = 0.75", 0.75f, ratio, 0.01f)
    }

    @Test
    fun `여권사진은 3점5대4점5 비율로 잘린다`() {
        val width = 400
        val height = 300
        val pixels = flat(width, height)
        val face = TestFaceMesh.face(centerX = 200f, centerY = 150f, width = 100f, height = 120f)
        val settings = RetouchPreset.ID_PHOTO.settings.withSpec(IdPhotoSpec.PASSPORT)
        val result = IdPhotoComposer.compose(pixels, width, height, listOf(face), settings)

        assertTrue(result.cropped)
        assertEquals(35f / 45f, result.width.toFloat() / result.height, 0.01f)
        // 여권은 머리가 사진 높이의 약 74% 를 차지합니다.
        assertEquals(0.74f, settings.idPhotoHeadRatio, 0.001f)
    }

    @Test
    fun `얼굴은 가로 가운데, 정수리는 위 여백에 놓인다`() {
        val width = 400
        val height = 300
        val pixels = flat(width, height)
        val face = TestFaceMesh.face(centerX = 160f, centerY = 150f, width = 100f, height = 120f)
        // 두 눈 가운데에 눈에 띄는 점을 찍습니다.
        val eye = IdPhotoComposer.eyeCenter(face)!!
        mark(pixels, width, eye.x.toInt(), eye.y.toInt(), 0xFFFF0000.toInt())

        val result = IdPhotoComposer.compose(pixels, width, height, listOf(face), idPhoto)
        assertTrue(result.cropped)

        var redX = -1
        var redY = -1
        var sumX = 0
        var sumY = 0
        var count = 0
        for (y in 0 until result.height) {
            for (x in 0 until result.width) {
                val color = result.pixels[y * result.width + x]
                if ((color shr 16) and 0xFF > 200 && (color and 0xFF) < 90) {
                    sumX += x
                    sumY += y
                    count++
                }
            }
        }
        if (count > 0) {
            redX = sumX / count
            redY = sumY / count
        }
        assertTrue("표시한 눈 위치가 결과에 있어야 합니다", redX >= 0)
        assertTrue(
            "얼굴은 가로 가운데 (${result.width / 2} vs $redX)",
            kotlin.math.abs(result.width / 2 - redX) <= 2
        )

        // 이마(10)와 턱(152)으로 머리 길이를 잡고, 위 여백 + 머리 길이의 위치를 확인합니다.
        val chin = face.chin!!
        val headHeight = (chin.y - (chin.y - face.height * 1.28f))
        val expectedTop = idPhoto.idPhotoTopMargin * result.height
        val expectedEyeY = expectedTop + (eye.y - chin.y + headHeight)
        assertEquals("정수리 위 여백 기준", expectedEyeY, redY.toFloat(), 3f)
    }

    @Test
    fun `기울어진 얼굴은 수평으로 맞춰진다`() {
        val width = 400
        val height = 300
        val pixels = flat(width, height)
        val base = TestFaceMesh.face(centerX = 200f, centerY = 150f, width = 100f, height = 120f)

        // 얼굴을 12도 돌린 메시를 만듭니다.
        val degrees = 12.0
        val rad = Math.toRadians(degrees)
        val rotated = com.ryujini.jiniphoto.retouch.FaceMesh(
            base.points.map { point ->
                val dx = point.x - 200f
                val dy = point.y - 150f
                com.ryujini.jiniphoto.retouch.Pt(
                    (200f + dx * cos(rad).toFloat() - dy * sin(rad).toFloat()),
                    (150f + dx * sin(rad).toFloat() + dy * cos(rad).toFloat())
                )
            }
        )
        val leftEye = rotated.at(33)!!
        val rightEye = rotated.at(263)!!
        mark(pixels, width, leftEye.x.toInt(), leftEye.y.toInt(), 0xFFFF0000.toInt())
        mark(pixels, width, rightEye.x.toInt(), rightEye.y.toInt(), 0xFF00FF00.toInt())

        val result = IdPhotoComposer.compose(pixels, width, height, listOf(rotated), idPhoto)
        assertTrue(result.cropped)

        var redSum = 0
        var redCount = 0
        var greenSum = 0
        var greenCount = 0
        for (y in 0 until result.height) {
            for (x in 0 until result.width) {
                val color = result.pixels[y * result.width + x]
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF
                if (r > 200 && g < 90 && b < 90) {
                    redSum += y
                    redCount++
                }
                if (g > 200 && r < 90 && b < 90) {
                    greenSum += y
                    greenCount++
                }
            }
        }
        assertTrue("두 눈 표시가 결과에 있어야 합니다", redCount > 0 && greenCount > 0)
        val redY = redSum / redCount
        val greenY = greenSum / greenCount
        assertTrue(
            "돌린 얼굴이 수평으로 맞춰져 두 눈 높이가 비슷해야 합니다 ($redY / $greenY)",
            abs(redY - greenY) <= 4
        )
    }

    @Test
    fun `인물 마스크가 있으면 배경이 밝게 정리된다`() {
        val width = 400
        val height = 300
        val pixels = flat(width, height, 0xFF303030.toInt())
        val mask = FloatArray(width * height)
        // 얼굴 주변만 인물로 표시
        for (y in 60 until 240) {
            for (x in 150 until 250) mask[y * width + x] = 1f
        }
        val face = TestFaceMesh.face(centerX = 200f, centerY = 150f, width = 100f, height = 120f)
        val result = IdPhotoComposer.compose(pixels, width, height, listOf(face), idPhoto, mask)
        assertTrue(result.cropped)

        val corner = result.pixels[0] and 0xFF
        val inside = result.pixels[(result.height / 2) * result.width + result.width / 2] and 0xFF
        assertTrue("배경은 밝아져야 합니다 ($corner)", corner > 200)
        assertTrue("인물은 어둡게 남아야 합니다 ($inside)", inside < 120)
    }

    @Test
    fun `마스크가 없으면 배경은 건드리지 않고 크롭만 한다`() {
        val width = 400
        val height = 300
        val pixels = flat(width, height, 0xFF303030.toInt())
        val face = TestFaceMesh.face(centerX = 200f, centerY = 150f, width = 100f, height = 120f)
        val result = IdPhotoComposer.compose(pixels, width, height, listOf(face), idPhoto, null)

        assertTrue(result.cropped)
        assertEquals(0xFF303030.toInt(), result.pixels[0])
    }

    @Test
    fun `증명 여권 프리셋은 규격 크롭을 켜 둔다`() {
        assertTrue(RetouchPreset.ID_PHOTO.settings.idPhoto)
        assertEquals(IdPhotoSpec.ID_CARD.aspect, RetouchPreset.ID_PHOTO.settings.idPhotoAspect, 0.0001f)
        assertTrue("다른 프리셋은 크롭하지 않습니다", !RetouchPreset.STUDIO_PORTRAIT.settings.idPhoto)
    }

    @Test
    fun `얼굴을 못 찾으면 자르지 않는다`() {
        val width = 100
        val height = 100
        val pixels = flat(width, height)
        val result = IdPhotoComposer.compose(pixels, width, height, emptyList(), idPhoto)
        assertTrue(!result.cropped)
        assertEquals(width, result.width)
        assertEquals(height, result.height)
    }
}
