package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.update.Releases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 인앱 업데이트 판단(릴리스 JSON·버전 비교) 검증. */
class ReleasesTest {

    private val sample = """
        {
          "tag_name": "v1.1.0",
          "name": "지니포토 v1.1.0",
          "html_url": "https://github.com/ryujini/jini-photo/releases/tag/v1.1.0",
          "body": "온디바이스 처리와 업데이트 확인을 넣었습니다.",
          "assets": [
            {
              "name": "jini-photo-v1.1.0.apk",
              "size": 9876543,
              "browser_download_url": "https://github.com/ryujini/jini-photo/releases/download/v1.1.0/jini-photo-v1.1.0.apk"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `최신 릴리스에서 버전과 APK 주소를 읽는다`() {
        val info = Releases.parse(sample)
        assertNotNull(info)
        assertEquals("v1.1.0", info!!.tag)
        assertEquals("1.1.0", info.version)
        assertEquals("jini-photo-v1.1.0.apk", info.apkName)
        assertEquals(9_876_543L, info.apkSize)
        assertEquals(
            "https://github.com/ryujini/jini-photo/releases/download/v1.1.0/jini-photo-v1.1.0.apk",
            info.apkUrl
        )
    }

    @Test
    fun `APK 가 없는 릴리스는 주소가 비어 있다`() {
        val info = Releases.parse("""{"tag_name":"v1.2.0","assets":[]}""")
        assertNotNull(info)
        assertNull(info!!.apkUrl)
        assertEquals("1.2.0", info.version)
    }

    @Test
    fun `형식이 아닌 응답은 null`() {
        assertNull(Releases.parse("not json"))
        assertNull(Releases.parse("""{"message":"Not Found"}"""))
    }

    @Test
    fun `버전 비교`() {
        assertTrue(Releases.compare("1.1.0", "1.0.0") > 0)
        assertTrue(Releases.compare("v1.10.0", "1.9.9") > 0)
        assertTrue(Releases.compare("1.1", "1.1.0") == 0)
        assertTrue(Releases.compare("1.0.0", "1.0.1") < 0)
        assertTrue(Releases.isNewer("v2.0.0", "1.9.9"))
        assertFalse(Releases.isNewer("1.1.0", "1.1.0"))
        assertFalse(Releases.isNewer(null, "1.1.0"))
    }

    @Test
    fun `설정 화면 안내 문구`() {
        val info = Releases.parse(sample)
        assertTrue(Releases.statusText(info, "1.0.0").contains("v1.1.0"))
        assertTrue(Releases.statusText(info, "1.1.0").contains("최신"))
        assertTrue(Releases.statusText(null, "1.1.0", "HTTP 500").contains("HTTP 500"))
    }
}
