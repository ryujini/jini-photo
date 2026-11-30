package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.data.ApiKeyResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 앱 키 → 빌드 기본 키 순서의 대체 규칙. */
class ApiKeyResolverTest {

    @Test
    fun `앱에 저장한 키가 있으면 그 키를 쓴다`() {
        assertEquals("AIzaSaved", ApiKeyResolver.resolve("AIzaSaved", "AIzaBuild"))
    }

    @Test
    fun `저장한 키가 비어 있으면 빌드 기본 키로 넘어간다`() {
        assertEquals("AIzaBuild", ApiKeyResolver.resolve("", "AIzaBuild"))
        assertEquals("AIzaBuild", ApiKeyResolver.resolve(null, "AIzaBuild"))
        assertEquals("AIzaBuild", ApiKeyResolver.resolve("   ", "AIzaBuild"))
    }

    @Test
    fun `둘 다 없으면 null`() {
        assertNull(ApiKeyResolver.resolve(null, null))
        assertNull(ApiKeyResolver.resolve("", "   "))
        assertNull(ApiKeyResolver.resolve(" \n", ""))
    }

    @Test
    fun `앞뒤 공백과 줄바꿈은 잘라낸다`() {
        assertEquals("AIzaSaved", ApiKeyResolver.resolve("  AIzaSaved \n", null))
        assertEquals("AIzaBuild", ApiKeyResolver.resolve(null, "\n AIzaBuild\t"))
    }

    @Test
    fun `어디서 온 키인지 구분한다`() {
        assertEquals(ApiKeyResolver.Source.SAVED, ApiKeyResolver.source("AIzaSaved", "AIzaBuild"))
        assertEquals(ApiKeyResolver.Source.BUILD, ApiKeyResolver.source(" ", "AIzaBuild"))
        assertEquals(ApiKeyResolver.Source.NONE, ApiKeyResolver.source(null, ""))
    }

    @Test
    fun `화면 표시용으로 끝 네 자리만 남긴다`() {
        val masked = ApiKeyResolver.mask("AIzaSyABCD1234WXYZ")
        assertTrue(masked.endsWith("WXYZ"))
        assertTrue(masked.startsWith("••••"))
        assertEquals("", ApiKeyResolver.mask(null))
    }
}
