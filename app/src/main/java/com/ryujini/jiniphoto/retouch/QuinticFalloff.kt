package com.ryujini.jiniphoto.retouch

/**
 * 5차 스무스스텝(quintic smoothstep) 곡선.
 *
 * 보정 세기나 이동량을 영역 가장자리에서 0으로 데려갈 때 씁니다.
 * 1차·2차 도함수가 양 끝에서 모두 0이라, 경계에 '선'이나 '계단'이 생기지 않고
 * 사진 전체가 한 장의 메시(mesh)처럼 매끄럽게 휘어집니다.
 *
 *   smoothStep(t) = 6t^5 - 15t^4 + 10t^3
 *   falloff(t)    = 1 - smoothStep(t)
 */
object QuinticFalloff {

    /** 0 → 0, 1 → 1 로 부드럽게 올라가는 5차 곡선. */
    fun smoothStep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * x * (x * (x * 6f - 15f) + 10f)
    }

    /** 0 → 1, 1 → 0 으로 부드럽게 사라지는 5차 곡선. */
    fun falloff(t: Float): Float = 1f - smoothStep(t)
}
