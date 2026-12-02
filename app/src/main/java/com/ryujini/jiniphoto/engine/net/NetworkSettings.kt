package com.ryujini.jiniphoto.engine.net

import android.content.Context

/**
 * 설정의 '외부 인터넷 연결 허용' 스위치. **기본값은 켜짐(ON)** 입니다.
 *
 * 꺼 두면 앱은 폰 안에서 도는 기능(사진 보정·글자 추출·저장)만 하고,
 * 업데이트 확인·APK 내려받기·외부 API 호출처럼 인터넷을 쓰는 일은 하나도 하지 않습니다.
 *
 * 프로세스 안에서 여러 곳(화면·서비스)이 같은 값을 보므로 한 번 읽은 값을 기억해 두고,
 * 바꿀 때 바로 갱신합니다.
 */
object NetworkSettings {

    const val FILE = "network"
    const val KEY_ALLOW = "allow_external_network"

    @Volatile
    private var cached: Boolean? = null

    /** 외부 인터넷 연결이 허용되어 있는지. (기본 켜짐) */
    fun isAllowed(context: Context): Boolean {
        cached?.let { return it }
        val value = context.applicationContext
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(KEY_ALLOW, true)
        cached = value
        return value
    }

    fun setAllowed(context: Context, allowed: Boolean) {
        cached = allowed
        context.applicationContext
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALLOW, allowed)
            .apply()
    }

    /** 테스트에서 기억해 둔 값을 지웁니다. */
    fun clearCache() {
        cached = null
    }
}
