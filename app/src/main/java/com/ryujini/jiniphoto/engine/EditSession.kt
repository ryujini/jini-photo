package com.ryujini.jiniphoto.engine

/**
 * 사진 한 장을 편집하는 동안의 상태를 담습니다.
 *
 * - [base]    : 갤러리에서 불러온 그대로의 원본 (원본 비교용, 편집해도 바뀌지 않습니다)
 * - [saved]   : 마지막으로 갤러리에 저장한 사진 (아직 저장한 적이 없으면 원본)
 * - [current] : 지금 화면에 보이는 사진 (편집이 반영된 사진)
 * - [dirty]   : 저장하지 않은 편집이 남아 있는지
 *
 * 요구사항 v1.1.1-2: 저장 버튼을 누르지 않고 다른 탭으로 옮기면 편집을 버리고 원본으로 돌아갑니다.
 * 저장을 마친 뒤에는 저장한 결과가 그대로 남습니다(그 위에 새로 편집한 것만 버립니다).
 *
 * 사진 종류에 기대지 않도록 제네릭으로 두어, 안드로이드 Bitmap 없이도 단위 테스트할 수 있습니다.
 */
class EditSession<T>(private val maxHistory: Int = 4) {

    var base: T? = null
        private set

    var saved: T? = null
        private set

    var current: T? = null
        private set

    /** 저장하지 않은 편집이 있는지. */
    var dirty: Boolean = false
        private set

    /** 편집이 적용된 사진인지(원본 비교·되돌리기 안내에 씁니다). */
    var edited: Boolean = false
        private set

    private val history = ArrayDeque<T>()

    val canUndo: Boolean get() = history.isNotEmpty()
    val historySize: Int get() = history.size

    /** 갤러리에서 새 사진을 불러옵니다. 이전 사진의 편집·되돌리기는 모두 버립니다. */
    fun load(image: T) {
        base = image
        saved = image
        current = image
        history.clear()
        edited = false
        dirty = false
    }

    /** 편집 결과를 적용합니다. 이전 화면은 되돌리기 목록에 쌓입니다. */
    fun applyEdit(image: T) {
        val previous = current
        if (previous != null) {
            history.addLast(previous)
            while (history.size > maxHistory) history.removeFirst()
        }
        current = image
        edited = true
        dirty = current !== saved
    }

    /** 되돌리기. 되돌릴 것이 없으면 null. */
    fun undo(): T? {
        val previous = history.removeLastOrNull() ?: return null
        current = previous
        dirty = current !== saved
        edited = current !== base
        return previous
    }

    /** 갤러리에 저장을 마쳤습니다. 지금 사진이 새로운 '저장된 상태'가 됩니다. */
    fun markSaved() {
        current?.let { saved = it }
        dirty = false
        edited = current !== base
    }

    /**
     * 저장하지 않은 편집을 버리고 마지막으로 저장한 사진(없으면 원본)으로 돌아갑니다.
     * 실제로 되돌렸으면 true (화면을 다시 그려야 합니다).
     */
    fun discardUnsaved(): Boolean {
        if (!dirty) return false
        current = saved ?: base
        history.clear()
        edited = current !== base
        dirty = false
        return true
    }

    fun clear() {
        base = null
        saved = null
        current = null
        history.clear()
        edited = false
        dirty = false
    }
}
