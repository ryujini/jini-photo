package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.engine.EditSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 요구사항 v1.1.1-2 — 저장하지 않은 편집은 탭을 옮길 때 버리고 원본으로 돌아갑니다.
 * 저장을 마친 사진은 그대로 남습니다.
 */
class EditSessionTest {

    @Test
    fun `처음 불러온 사진은 원본과 저장본이 같고 저장할 것이 없다`() {
        val session = EditSession<String>()
        session.load("원본")
        assertSame("원본", session.base)
        assertSame("원본", session.saved)
        assertSame("원본", session.current)
        assertFalse(session.dirty)
        assertFalse(session.canUndo)
    }

    @Test
    fun `편집하면 저장하지 않은 상태가 된다`() {
        val session = EditSession<String>()
        session.load("원본")
        session.applyEdit("만화")
        assertEquals("만화", session.current)
        assertEquals("원본", session.base)
        assertTrue(session.dirty)
        assertTrue(session.canUndo)
    }

    @Test
    fun `저장하지 않고 탭을 옮기면 원본으로 되돌아간다`() {
        val session = EditSession<String>()
        session.load("원본")
        session.applyEdit("만화")

        assertTrue("되돌렸다고 알려야 합니다", session.discardUnsaved())
        assertEquals("원본", session.current)
        assertFalse(session.dirty)
        assertFalse(session.canUndo)
    }

    @Test
    fun `저장한 뒤에는 탭을 옮겨도 저장한 사진이 남는다`() {
        val session = EditSession<String>()
        session.load("원본")
        session.applyEdit("만화")
        session.markSaved()

        assertFalse(session.dirty)
        assertFalse("저장한 뒤에는 버릴 것이 없습니다", session.discardUnsaved())
        assertEquals("만화", session.current)
    }

    @Test
    fun `저장한 위에 또 편집하고 탭을 옮기면 저장한 사진으로 돌아간다`() {
        val session = EditSession<String>()
        session.load("원본")
        session.applyEdit("만화")
        session.markSaved()
        session.applyEdit("만화+보정")

        assertTrue(session.discardUnsaved())
        assertEquals("저장한 만화로 돌아갑니다", "만화", session.current)
        assertEquals("원본 비교는 계속 갤러리 원본입니다", "원본", session.base)
    }

    @Test
    fun `편집이 없으면 탭을 옮겨도 아무것도 하지 않는다`() {
        val session = EditSession<String>()
        session.load("원본")
        assertFalse(session.discardUnsaved())
        assertEquals("원본", session.current)
    }

    @Test
    fun `되돌리기는 네 단계까지 기억한다`() {
        val session = EditSession<String>()
        session.load("0")
        session.applyEdit("1")
        session.applyEdit("2")
        session.applyEdit("3")
        session.applyEdit("4")
        session.applyEdit("5")

        assertEquals(4, session.historySize)
        assertEquals("4", session.undo())
        assertEquals("3", session.undo())
        assertEquals("2", session.undo())
        assertEquals("1", session.undo())
        assertNull("더 되돌릴 수 없습니다", session.undo())
        assertEquals("가장 오래된 편집 상태에서 멈춥니다", "1", session.current)
        assertTrue("저장본(원본)과 다르므로 아직 저장할 것이 있습니다", session.dirty)
    }

    @Test
    fun `사진을 새로 불러오면 이전 편집과 되돌리기가 사라진다`() {
        val session = EditSession<String>()
        session.load("원본")
        session.applyEdit("만화")
        session.load("새 사진")

        assertEquals("새 사진", session.base)
        assertEquals("새 사진", session.current)
        assertFalse(session.dirty)
        assertFalse(session.canUndo)
    }

    @Test
    fun `실시간 미리보기는 되돌리기 기록을 쌓지 않는다`() {
        val session = EditSession<String>()
        session.load("원본")
        session.preview("미리보기1")
        session.preview("미리보기2")
        session.preview("미리보기3")

        assertEquals("미리보기3", session.current)
        assertTrue(session.previewing)
        assertTrue("저장하지 않은 편집으로 봅니다", session.dirty)
        assertFalse("슬라이더를 움직였다고 되돌리기 기록이 쌓이면 안 됩니다", session.canUndo)
    }

    @Test
    fun `미리보기 뒤에 진짜 결과를 올리면 되돌리기는 원본으로 돌아간다`() {
        val session = EditSession<String>()
        session.load("원본")
        session.preview("미리보기")
        session.applyEdit("고해상도 결과")

        assertEquals("고해상도 결과", session.current)
        assertFalse(session.previewing)
        assertEquals(1, session.historySize)
        assertEquals("원본", session.undo())
    }

    @Test
    fun `미리보기 도중 되돌리면 마지막으로 저장된 사진으로 돌아간다`() {
        val session = EditSession<String>()
        session.load("원본")
        session.preview("미리보기")

        assertEquals("원본", session.undo())
        assertEquals("원본", session.current)
        assertFalse(session.dirty)
        assertFalse(session.previewing)
    }
}
