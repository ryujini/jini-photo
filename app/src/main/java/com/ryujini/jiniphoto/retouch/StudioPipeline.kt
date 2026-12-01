package com.ryujini.jiniphoto.retouch

/**
 * 스튜디오 인물 보정 파이프라인 — 안드로이드에 기대지 않는 순수 계산입니다.
 *
 * 순서
 *   1) 5차 스무스스텝 메시 워핑 : 얼굴(턱선·광대·턱 길이) + 몸매(포즈·마스크)
 *   2) 2단 주파수 분리 피부 보정 : 얼굴 피부 마스크 안쪽만
 *
 * 얼굴을 못 찾으면 아무것도 바꾸지 않고, 몸매 마스크가 없으면 워핑 단계를 건너뜁니다.
 */
class StudioPipeline {

    data class Input(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        val faces: List<FaceMesh> = emptyList(),
        val pose: List<Pt?> = emptyList(),
        val personMask: FloatArray? = null,
        val settings: RetouchSettings,
        val quality: RetouchQuality = RetouchQuality.HQ
    )

    fun run(input: Input): IntArray {
        val width = input.width
        val height = input.height
        if (width <= 0 || height <= 0) return input.pixels.copyOf()
        val settings = input.settings.sanitized()
        var pixels = input.pixels.copyOf()

        val controls = warpControls(input, settings)
        if (controls.isNotEmpty()) {
            val field = MeshWarp.buildField(width, height, gridSize(settings, input.quality), controls)
            pixels = MeshWarp.apply(pixels, width, height, field)
        }

        if (input.faces.isNotEmpty()) {
            val mask = MeshSkinMask.build(width, height, input.faces, settings.maskFeatherRatio)
            if (mask.any { it > 0.002f }) {
                pixels = SkinRetouch.apply(pixels, width, height, mask, settings)
            }
        }
        return pixels
    }

    /** 이번 처리에 쓸 메시 격자 크기(프리셋 값과 품질 상한 중 작은 쪽). */
    fun gridSize(settings: RetouchSettings, quality: RetouchQuality): Int =
        minOf(settings.meshGridSize, quality.meshGridCap).coerceAtLeast(16)

    fun warpControls(input: Input, settings: RetouchSettings): List<WarpControl> {
        val controls = ArrayList<WarpControl>(64)
        for (face in input.faces) {
            if (!face.isUsable()) continue
            controls.addAll(FaceWarp.controls(face, settings))
        }
        val personMask = input.personMask
        if (personMask != null && settings.bodySlimStrength > 0f && input.pose.isNotEmpty()) {
            controls.addAll(
                BodySlim.controls(
                    personMask = personMask,
                    width = input.width,
                    height = input.height,
                    pose = input.pose,
                    strength = settings.bodySlimStrength
                )
            )
        }
        return controls
    }
}
