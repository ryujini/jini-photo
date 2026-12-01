package com.ryujini.jiniphoto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * APK 안에 들어 있는 모델 — 얼굴 메시와 포즈만 남고, 캐리커처·지우개 모델은 빠졌는지.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BuiltInModelsTest {

    private fun assets(): List<String> {
        val context = RuntimeEnvironment.getApplication()
        return (context.assets.list("models") ?: emptyArray()).toList().sorted()
    }

    @Test
    fun `내장 모델은 얼굴과 포즈 두 개뿐`() {
        assertEquals(
            listOf("face_landmarker.task", "pose_landmarker_heavy.task"),
            assets()
        )
    }

    @Test
    fun `캐리커처와 지우개 모델 파일은 없다`() {
        val names = assets()
        assertTrue(names.none { it.contains("animegan") })
        assertTrue(names.none { it.contains("migan") })
        assertTrue(names.none { it.contains("lama") })
        assertTrue(names.none { it.endsWith(".tflite") })
    }

    @Test
    fun `모델 파일이 실제로 열리고 충분히 크다`() {
        val context = RuntimeEnvironment.getApplication()
        for (name in assets()) {
            val bytes = context.assets.open("models/$name").use { it.readBytes() }
            assertTrue("$name 은 1MB 이상이어야 합니다 (${bytes.size})", bytes.size > 1_000_000)
            // MediaPipe .task 는 zip 컨테이너입니다(PK). 앞에 2바이트 머리글이 붙기도 합니다.
            val zipStart = bytes.copyOfRange(0, 8).indexOfFirst { it == 'P'.code.toByte() }
            assertTrue("$name zip 헤더를 찾지 못했습니다", zipStart >= 0)
            assertEquals("$name zip 헤더", 'K'.code.toByte(), bytes[zipStart + 1])
        }
    }
}
