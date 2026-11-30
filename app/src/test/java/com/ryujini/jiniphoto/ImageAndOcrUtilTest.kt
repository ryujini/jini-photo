package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.image.Scaling
import com.ryujini.jiniphoto.ocr.OcrTextMerger
import org.junit.Assert.assertEquals
import org.junit.Test

/** 사진 크기 계산과 글자 인식 결과 합치기. */
class ImageAndOcrUtilTest {

    @Test
    fun `큰 사진은 표본을 줄여 읽는다`() {
        assertEquals(2, Scaling.sampleSizeFor(4000, 3000, 2048))
        assertEquals(1, Scaling.sampleSizeFor(2048, 1536, 2048))
        assertEquals(4, Scaling.sampleSizeFor(8192, 4096, 2048))
        assertEquals(1, Scaling.sampleSizeFor(0, 0, 2048))
    }

    @Test
    fun `API 로 보낼 때 긴 변을 제한한다`() {
        assertEquals(1536 to 1152, Scaling.targetSize(4000, 3000, 1536))
        assertEquals(800 to 600, Scaling.targetSize(800, 600, 1536))
        assertEquals(1 to 1, Scaling.targetSize(0, 0, 1536))
    }

    @Test
    fun `한국어 결과를 먼저 두고 다른 인식기의 줄을 보탠다`() {
        val merged = OcrTextMerger.merge("안녕하세요\nOpenAI", "OpenAI\nHello")
        assertEquals("안녕하세요\nOpenAI\nHello", merged)
    }

    @Test
    fun `빈 결과와 공백 줄은 버린다`() {
        assertEquals("", OcrTextMerger.merge(null, null))
        assertEquals("가", OcrTextMerger.merge("  \n가\n", ""))
    }

    @Test
    fun `공백만 다른 같은 줄은 한 번만 남긴다`() {
        val merged = OcrTextMerger.merge("TOTAL 100", "total 100\nSubtotal")
        assertEquals("TOTAL 100\nSubtotal", merged)
    }
}
