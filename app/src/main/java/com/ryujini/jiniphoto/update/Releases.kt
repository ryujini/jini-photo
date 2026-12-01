package com.ryujini.jiniphoto.update

import com.google.gson.JsonParser

/**
 * GitHub 릴리스 정보와 버전 비교(순수 함수).
 * 인앱 업데이트는 `releases/latest` 의 JSON 만 읽어 판단하므로 JVM 테스트로 고정합니다.
 */
object Releases {

    const val API_LATEST = "https://api.github.com/repos/ryujini/jini-photo/releases/latest"

    data class Info(
        val tag: String,
        val version: String,
        val name: String,
        val notes: String,
        val pageUrl: String?,
        val apkUrl: String?,
        val apkName: String?,
        val apkSize: Long,
    )

    /** `v1.1.0` / `1.1.0` / 릴리스 이름 모두에서 숫자 버전만 뽑습니다. */
    fun versionOf(raw: String?): String {
        val text = raw?.trim().orEmpty()
        val match = Regex("""v?(\d+(?:\.\d+){0,3})""").find(text) ?: return ""
        return match.groupValues[1]
    }

    /** a 가 b 보다 새로우면 양수, 같으면 0, 이전이면 음수. */
    fun compare(a: String?, b: String?): Int {
        val left = versionOf(a).split('.').map { it.toIntOrNull() ?: 0 }
        val right = versionOf(b).split('.').map { it.toIntOrNull() ?: 0 }
        val size = maxOf(left.size, right.size)
        for (i in 0 until size) {
            val x = left.getOrElse(i) { 0 }
            val y = right.getOrElse(i) { 0 }
            if (x != y) return x - y
        }
        return 0
    }

    fun isNewer(candidate: String?, current: String?): Boolean = compare(candidate, current) > 0

    /** `releases/latest` 응답 JSON → 릴리스 정보. 형식이 아니면 null. */
    fun parse(json: String): Info? {
        return try {
            val root = JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject ?: return null
            val tag = root.get("tag_name")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
            val name = root.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: tag
            val body = root.get("body")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val pageUrl = root.get("html_url")?.takeIf { it.isJsonPrimitive }?.asString

            var apkUrl: String? = null
            var apkName: String? = null
            var apkSize = 0L
            root.get("assets")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { element ->
                if (apkUrl != null || !element.isJsonObject) return@forEach
                val asset = element.asJsonObject
                val assetName = asset.get("name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (!assetName.endsWith(".apk", ignoreCase = true)) return@forEach
                apkUrl = asset.get("browser_download_url")?.takeIf { it.isJsonPrimitive }?.asString
                apkName = assetName
                apkSize = asset.get("size")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
            }

            Info(
                tag = tag,
                version = versionOf(tag),
                name = name,
                notes = body,
                pageUrl = pageUrl,
                apkUrl = apkUrl,
                apkName = apkName,
                apkSize = apkSize,
            )
        } catch (e: Exception) {
            null
        }
    }

    /** 설정 화면에 보여 줄 한 줄. */
    fun statusText(info: Info?, currentVersion: String, error: String? = null): String = when {
        error != null -> "업데이트를 확인하지 못했어요: $error"
        info == null -> "릴리스 정보를 읽지 못했어요. 잠시 뒤 다시 시도해 주세요."
        isNewer(info.version, currentVersion) ->
            "새 버전 v${info.version} 이 있어요. (지금 v$currentVersion)"
        else -> "최신 버전을 쓰고 있어요. (v$currentVersion)"
    }
}
