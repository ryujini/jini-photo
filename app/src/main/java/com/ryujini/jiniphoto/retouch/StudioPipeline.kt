package com.ryujini.jiniphoto.retouch

/**
 * 스튜디오 인물 보정 파이프라인 — 안드로이드에 기대지 않는 순수 계산입니다.
 *
 * 순서
 *   1) 5차 스무스스텝 메시 워핑 : 얼굴(턱선·광대·턱 길이) + 몸매(포즈·마스크)
 *      · 얼굴 핵심(눈·코·입)은 보호 마스크로 거의 움직이지 않게 하고, 표본화도 더 선명하게 합니다.
 *      · 워핑 뒤 원본의 고주파(눈썹·입술 결)를 되살려 얼굴이 흐려지지 않게 합니다.
 *   2) 2단 주파수 분리 피부 보정 : 얼굴 피부 마스크 안쪽만
 *   3) 증명·여권일 때만 : 규격 크롭 · 얼굴 정렬 · 배경 정리 ([IdPhotoComposer])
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

    /** 결과 사진. 증명·여권 규격 크롭을 하면 크기가 원본과 달라집니다. */
    data class Result(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        val cropped: Boolean = false
    )

    fun run(input: Input): Result {
        val width = input.width
        val height = input.height
        if (width <= 0 || height <= 0) {
            return Result(input.pixels.copyOf(), width, height)
        }
        val settings = input.settings.sanitized()
        var pixels = input.pixels.copyOf()

        val protection = if (input.faces.isEmpty()) {
            null
        } else {
            FaceDetailGuard.protectMask(width, height, input.faces)
        }

        val controls = warpControls(input, settings)
        if (controls.isNotEmpty()) {
            val field = MeshWarp.buildField(
                width,
                height,
                gridSize(settings, input.quality),
                controls,
                protection
            )
            val warped = MeshWarp.apply(pixels, width, height, field, protection)
            pixels = if (protection != null) {
                FaceDetailGuard.restoreDetail(warped, pixels, width, height, protection, field)
            } else {
                warped
            }
        }

        if (input.faces.isNotEmpty()) {
            val mask = MeshSkinMask.build(width, height, input.faces, settings.maskFeatherRatio)
            if (mask.any { it > 0.002f }) {
                pixels = SkinRetouch.apply(pixels, width, height, mask, settings)
            }
        }

        if (settings.idPhoto) {
            val composed = IdPhotoComposer.compose(
                pixels = pixels,
                width = width,
                height = height,
                faces = input.faces,
                settings = settings,
                personMask = input.personMask
            )
            if (composed.cropped) {
                return Result(composed.pixels, composed.width, composed.height, cropped = true)
            }
        }

        return Result(pixels, width, height)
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
