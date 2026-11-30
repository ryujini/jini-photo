package com.ryujini.jiniphoto.data

import android.content.Context
import android.content.SharedPreferences

/**
 * 앱 안에서 입력한 Gemini API 키와 선택한 이미지 모델을 보관합니다.
 * 키는 기기 안의 SharedPreferences 에만 저장되고 밖으로 나가지 않습니다.
 */
class ApiKeyStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var savedKey: String?
        get() = prefs.getString(KEY_API, null)
        set(value) {
            val trimmed = value?.trim()
            if (trimmed.isNullOrEmpty()) {
                prefs.edit().remove(KEY_API).apply()
            } else {
                prefs.edit().putString(KEY_API, trimmed).apply()
            }
        }

    var model: String
        get() = prefs.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL
        set(value) {
            prefs.edit().putString(KEY_MODEL, value.trim()).apply()
        }

    fun clearKey() {
        prefs.edit().remove(KEY_API).apply()
    }

    companion object {
        private const val PREFS_NAME = "jiniphoto_settings"
        private const val KEY_API = "gemini_api_key"
        private const val KEY_MODEL = "gemini_image_model"
        const val DEFAULT_MODEL = "gemini-nano-banana-2.1"
    }
}
