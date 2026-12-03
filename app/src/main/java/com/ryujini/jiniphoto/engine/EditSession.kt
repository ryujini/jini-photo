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

    /** 지금 화면의 사진이 '실시간 미리보기'인지(아직 고해상도 결과가 아님). */
    var previewing: Boolean = false
        private set

    /** 미리보기를 시작하기 전 화면 사진(되돌리기 기록에 넣을 사진). */
    private var beforePreview: T? = null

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
        previewing = false
        beforePreview = null
    }

    /**
     * 상세 조절 슬라이더의 실시간 미리보기.
     *
     * 화면에는 바로 올리지만 **되돌리기 목록에는 쌓지 않습니다.** 슬라이더를 움직일 때마다
     * 기록이 쌓이면 되돌리기가 쓸모없어지기 때문입니다. 이어서 진짜 결과를 [applyEdit] 로
     * 올리면 그때도 미리보기는 기록에 넣지 않고 원래 편집 전 사진만 남깁니다.
     */
    fun preview(image: T) {
        if (current === image) return
        if (!previewing) beforePreview = current
        current = image
        edited = current !== base
        dirty = current !== saved
        previewing = true
    }

    /** 편집 결과를 적용합니다. 이전 화면은 되돌리기 목록에 쌓입니다. */
    fun applyEdit(image: T) {
        // 미리보기 도중이면 '미리보기 전 화면'을 기록에 넣어, 되돌리기가 원래 사진으로 가게 합니다.
        val previous = if (previewing) beforePreview ?: saved ?: base else current
        if (previous != null) {
            history.addLast(previous)
            while (history.size > maxHistory) history.removeFirst()
        }
        current = image
        previewing = false
        beforePreview = null
        edited = true
        dirty = current !== saved
    }

    /** 되돌리기. 되돌릴 것이 없으면 null. */
    fun undo(): T? {
        if (previewing) {
            // 미리보기 중에는 기록에 쌓지 않았으므로 마지막으로 확정된 사진으로 돌아갑니다.
            previewing = false
            val previous = beforePreview ?: history.removeLastOrNull() ?: saved ?: base ?: return null
            beforePreview = null
            current = previous
            edited = current !== base
            dirty = current !== saved
            return previous
        }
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
        previewing = false
        beforePreview = null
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
        previewing = false
        beforePreview = null
        return true
    }

    fun clear() {
        base = null
        saved = null
        current = null
        history.clear()
        edited = false
        dirty = false
        previewing = false
        beforePreview = null
    }
}
