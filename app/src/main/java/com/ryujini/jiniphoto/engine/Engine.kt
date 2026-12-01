package com.ryujini.jiniphoto.engine

import android.content.Context
import android.content.SharedPreferences

/**
 * 사진을 어디에서 처리할지 고르는 값.
 *
 * - [ON_DEVICE] : 폰 안에서 바로(기본값 · 인터넷/키 필요 없음 · 무료)
 * - [GEMINI]    : Google Gemini 이미지 모델(키 필요 · 더 자연스러운 결과)
 */
enum class Engine(val id: String, val label: String) {
    ON_DEVICE("on_device", "온디바이스 · 폰 자체 처리"),
    GEMINI("gemini", "Google Gemini API");

    companion object {
        val DEFAULT: Engine = ON_DEVICE

        /** 저장된 값이 없거나 알 수 없는 값이면 기본값(온디바이스)으로 돌아갑니다. */
        fun fromId(id: String?): Engine {
            val value = id?.trim()?.lowercase()
            return entries.firstOrNull { it.id == value } ?: DEFAULT
        }
    }
}

/** 선택한 처리 방식을 기기에 저장합니다. */
class EngineStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var engine: Engine
        get() = Engine.fromId(prefs.getString(KEY_ENGINE, null))
        set(value) {
            prefs.edit().putString(KEY_ENGINE, value.id).apply()
        }

    companion object {
        private const val PREFS_NAME = "jiniphoto_settings"
        private const val KEY_ENGINE = "process_engine"
    }
}
