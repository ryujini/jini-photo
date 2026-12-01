package com.ryujini.jiniphoto.update

import android.content.Context

/** '나중에'를 누른 버전은 다시 묻지 않도록 기억합니다. */
object UpdatePrefs {

    private const val FILE = "updates"
    private const val KEY_DISMISSED = "dismissed_version"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun dismissedVersion(context: Context): String? = prefs(context).getString(KEY_DISMISSED, null)

    fun dismiss(context: Context, version: String) {
        prefs(context).edit().putString(KEY_DISMISSED, version).apply()
    }

    /** 설정에서 '업데이트 확인'을 직접 누르면 다시 물어봅니다. */
    fun clearDismissed(context: Context) {
        prefs(context).edit().remove(KEY_DISMISSED).apply()
    }
}
