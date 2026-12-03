package com.ryujini.jiniphoto.retouch

/**
 * 상세 조절 슬라이더의 실시간 반영 시간표.
 *
 * 슬라이더를 움직이는 동안 너무 자주 계산하지 않고([DEBOUNCE_MS] 뒤 한 번),
 * 손을 뗜 뒤에는 고해상도로 다시 계산합니다([SETTLE_MS]).
 * 화면 코드와 테스트가 같은 숫자를 쓰도록 한곳에 둡니다.
 */
object PreviewTiming {
    /** 슬라이더 값이 바뀐 뒤 빠른 미리보기를 시작할 때까지. (120~180ms: 끄는 동안 끊기지 않게) */
    const val DEBOUNCE_MS = 150L

    /** 손을 뗀 것으로 보고 고해상도 결과를 만들기 시작할 때까지. */
    const val SETTLE_MS = 700L
}
