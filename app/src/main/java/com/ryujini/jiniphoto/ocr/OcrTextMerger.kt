package com.ryujini.jiniphoto.ocr

/**
 * 한국어 인식기와 라틴 문자 인식기의 결과를 합칩니다.
 * 한국어 인식기가 라틴 문자도 읽지만, 짧은 영문 위주 사진에서는 기본 인식기가 더 정확해서
 * 두 결과를 줄 단위로 합치고 중복 줄은 한 번만 남깁니다.
 */
object OcrTextMerger {

    fun merge(primary: String?, secondary: String?): String {
        val lines = ArrayList<String>()
        val seen = HashSet<String>()

        fun addAll(text: String?) {
            text?.lineSequence()?.forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty()) return@forEach
                val key = normalize(line)
                if (seen.add(key)) lines.add(line)
            }
        }

        addAll(primary)
        addAll(secondary)
        return lines.joinToString("\n")
    }

    private fun normalize(line: String): String =
        line.lowercase().replace(" ", "").replace("\t", "")
}
