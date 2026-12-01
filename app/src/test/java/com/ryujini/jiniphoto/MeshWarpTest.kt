package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.retouch.BodySlim
import com.ryujini.jiniphoto.retouch.FaceWarp
import com.ryujini.jiniphoto.retouch.MeshWarp
import com.ryujini.jiniphoto.retouch.Pt
import com.ryujini.jiniphoto.retouch.QuinticFalloff
import com.ryujini.jiniphoto.retouch.RetouchPreset
import com.ryujini.jiniphoto.retouch.WarpControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 메시 워핑 계산 — 이동량, 격자 보간, 사진에 적용했을 때의 방향. */
class MeshWarpTest {

    private fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `이동량이 없으면 사진이 한 픽셀도 바뀌지 않는다`() {
        val width = 24
        val height = 18
        val pixels = IntArray(width * height) { index -> argb(index % 255, 40, 90) }
        val field = MeshWarp.buildField(width, height, 128, emptyList())
        val result = MeshWarp.apply(pixels, width, height, field)
        assertTrue(pixels.contentEquals(result))
    }

    @Test
    fun `기준점 가운데의 이동량은 요청한 값, 반경 밖은 0`() {
        val width = 100
        val height = 100
        val control = WarpControl(x = 50f, y = 50f, dx = 4f, dy = -2f, radius = 20f)
        val field = MeshWarp.buildField(width, height, 64, listOf(control))

        assertEquals(4f, field.dxAt(50f, 50f), 0.2f)
        assertEquals(-2f, field.dyAt(50f, 50f), 0.2f)
        assertEquals(0f, field.dxAt(5f, 5f), 0.001f)
        assertEquals(0f, field.dyAt(95f, 50f), 0.001f)
    }

    @Test
    fun `격자 사이는 부드럽게 이어진다`() {
        val field = MeshWarp.buildField(
            100, 100, 32,
            listOf(WarpControl(50f, 50f, 6f, 0f, 30f))
        )
        var previous = field.dxAt(20f, 50f)
        for (x in 21..80) {
            val value = field.dxAt(x.toFloat(), 50f)
            assertTrue("x=$x 에서 값이 튀면 안 됩니다", abs(value - previous) < 0.6f)
            previous = value
        }
        assertTrue("가운데가 가장 크게 당겨져야 합니다", field.dxAt(50f, 50f) > field.dxAt(40f, 50f))
        assertTrue("반경 끝은 0", abs(field.dxAt(50f - 30f, 50f)) < 0.3f)
    }

    @Test
    fun `당기면 무늬가 그 방향으로 움직인다`() {
        val width = 60
        val height = 40
        val pixels = IntArray(width * height) { argb(20, 20, 20) }
        // x=30 세로 흰 줄
        for (y in 0 until height) pixels[y * width + 30] = argb(255, 255, 255)
        val field = MeshWarp.buildField(
            width, height, 64,
            listOf(WarpControl(30f, 20f, 5f, 0f, 18f))
        )
        val result = MeshWarp.apply(pixels, width, height, field)
        // dx=+5 는 원본의 왼쪽(x-5=25)을 보므로, 화면의 흰 줄은 오른쪽(30+5 부근)으로 옮겨집니다.
        val row = 20 * width
        fun brightness(x: Int): Int = result[row + x] and 0xFF
        assertTrue("왼쪽이 더 밝아지면 안 됩니다", brightness(30) < 200)
        val moved = (24..36).maxOf { brightness(it) }
        assertTrue("오른쪽으로 옮겨진 줄이 보여야 합니다 ($moved)", moved > 150)
    }

    @Test
    fun `이동해도 투명도와 크기는 유지된다`() {
        val width = 30
        val height = 30
        val pixels = IntArray(width * height) { argb(10, 100, 200) }
        val field = MeshWarp.buildField(
            width, height, 32,
            listOf(WarpControl(15f, 15f, -3f, 3f, 12f))
        )
        val result = MeshWarp.apply(pixels, width, height, field)
        assertEquals(pixels.size, result.size)
        assertTrue(result.all { (it ushr 24) and 0xFF == 0xFF })
    }

    @Test
    fun `턱선 워핑은 얼굴 중심 쪽으로 당긴다`() {
        val mesh = TestFaceMesh.face(centerX = 200f, centerY = 200f, width = 100f, height = 120f)
        val controls = FaceWarp.controls(mesh, RetouchPreset.STUDIO_PORTRAIT.settings)
        assertTrue("턱선·광대·턱 길이 이동점이 있어야 합니다", controls.size >= 10)

        val rightSide = controls.filter { it.x > mesh.center.x + 10f }
        assertTrue(rightSide.isNotEmpty())
        assertTrue(
            "오른쪽 점은 왼쪽(중심)으로 당겨져야 합니다",
            rightSide.all { it.dx <= 0.001f }
        )
        val leftSide = controls.filter { it.x < mesh.center.x - 10f }
        assertTrue(leftSide.isNotEmpty())
        assertTrue(leftSide.all { it.dx >= -0.001f })

        val maxMove = controls.maxOf { abs(it.dx) }
        assertTrue("이동량은 얼굴 폭의 6%를 넘지 않아야 합니다 (${maxMove})", maxMove < mesh.width * 0.06f)
        assertTrue("이동 반경은 얼굴 폭 기준", controls.all { it.radius > 0f })
    }

    @Test
    fun `턱 길이 음수는 턱을 위로 당긴다`() {
        val mesh = TestFaceMesh.face()
        val shrink = FaceWarp.controls(
            mesh,
            RetouchPreset.STUDIO_PORTRAIT.settings.copy(chinLengthOffset = -0.01f)
        )
        val chinControls = shrink.filter { it.dy != 0f }
        assertTrue(chinControls.isNotEmpty())
        assertTrue("턱 끝은 위(-)로", chinControls.all { it.dy < 0f })

        val grow = FaceWarp.controls(
            mesh,
            RetouchPreset.STUDIO_PORTRAIT.settings.copy(chinLengthOffset = 0.01f)
        )
        assertTrue(grow.filter { it.dy != 0f }.all { it.dy > 0f })
    }

    @Test
    fun `피부만 깔끔은 얼굴 이동점을 만들지 않는다`() {
        val mesh = TestFaceMesh.face()
        val controls = FaceWarp.controls(mesh, RetouchPreset.SKIN_ONLY.settings)
        assertTrue(controls.isEmpty())
    }

    @Test
    fun `몸매 슬림은 실루엣 가장자리만 안쪽으로 당긴다`() {
        val width = 200
        val height = 220
        val mask = FloatArray(width * height)
        for (y in 40 until 180) {
            for (x in 60 until 140) mask[y * width + x] = 1f
        }
        val pose = MutableList<Pt?>(33) { null }
        pose[BodySlim.LEFT_SHOULDER] = Pt(80f, 40f)
        pose[BodySlim.RIGHT_SHOULDER] = Pt(120f, 40f)
        pose[BodySlim.LEFT_HIP] = Pt(80f, 100f)
        pose[BodySlim.RIGHT_HIP] = Pt(120f, 100f)
        pose[BodySlim.LEFT_KNEE] = Pt(80f, 180f)
        pose[BodySlim.RIGHT_KNEE] = Pt(120f, 180f)
        val controls = BodySlim.controls(mask, width, height, pose, 0.03f)
        assertTrue(controls.isNotEmpty())

        val left = controls.filter { it.x <= 62f }
        val right = controls.filter { it.x >= 138f }
        assertTrue("왼쪽 가장자리 이동점", left.isNotEmpty())
        assertTrue("오른쪽 가장자리 이동점", right.isNotEmpty())
        assertTrue("왼쪽은 안쪽(+)으로", left.all { it.dx > 0f })
        assertTrue("오른쪽은 안쪽(-)으로", right.all { it.dx < 0f })
        assertTrue(
            "이동량은 몸 반폭의 5%를 넘지 않아야 합니다",
            controls.all { abs(it.dx) <= 40f * 0.05f + 0.01f }
        )
        assertTrue("몸 안쪽 깊은 곳은 건드리지 않습니다", controls.none { it.x in 90f..110f })
    }

    @Test
    fun `포즈나 마스크가 없으면 몸매 보정을 건너뛴다`() {
        val mask = FloatArray(100 * 100) { 1f }
        assertTrue(BodySlim.controls(mask, 100, 100, emptyList(), 0.03f).isEmpty())
        assertTrue(BodySlim.controls(FloatArray(0), 100, 100, emptyList(), 0.03f).isEmpty())
    }

    @Test
    fun `5차 곡선 가중치는 반경 안에서 1 에서 0 으로 준다`() {
        assertEquals(1f, QuinticFalloff.falloff(0f), 1e-6f)
        assertTrue(QuinticFalloff.falloff(0.5f) > QuinticFalloff.falloff(0.8f))
    }
}
