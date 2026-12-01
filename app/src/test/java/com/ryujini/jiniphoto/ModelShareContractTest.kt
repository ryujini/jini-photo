package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.modelshare.ModelShareContract
import com.ryujini.jiniphoto.modelshare.ModelShareSize
import com.ryujini.jiniphoto.modelshare.SharedModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 지니 앱 사이의 모델 공유 계약 검증. */
class ModelShareContractTest {

    @Test
    fun `네 지니 앱의 modelshare 창구를 모두 알고 있다`() {
        val authorities = ModelShareContract.AUTHORITIES
        assertTrue(authorities.contains("com.ryujini.cleanshieldbrowser.modelshare"))
        assertTrue(authorities.contains("com.ryujini.jinijanggi.modelshare"))
        assertTrue(authorities.contains("com.ryujini.jakolivesubtitle.modelshare"))
        assertTrue(authorities.contains("com.ryujini.jiniphoto.modelshare"))
        assertEquals("com.ryujini.permission.JINI_MODEL_SHARE", ModelShareContract.PERMISSION)
        assertTrue(authorities.all { ModelShareContract.isShareAuthority(it) })
        assertTrue(ModelShareContract.isShareAuthority("com.ryujini.jiniai.provider"))
        assertFalse(ModelShareContract.isShareAuthority("com.example.other"))
        assertFalse(ModelShareContract.isShareAuthority(null))
    }

    @Test
    fun `status 와 model 경로를 구분한다`() {
        val authority = "com.ryujini.jiniphoto.modelshare"
        assertEquals(
            ModelShareContract.Request.Status,
            ModelShareContract.parse(authority, listOf("status"))
        )
        assertEquals(
            ModelShareContract.Request.ModelFile(null),
            ModelShareContract.parse(authority, listOf("model"))
        )
        assertEquals(
            ModelShareContract.Request.ModelFile("gemma-4"),
            ModelShareContract.parse(authority, listOf("model"), "gemma-4")
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `계약에 없는 앱은 거부한다`() {
        ModelShareContract.parse("com.example.evil", listOf("status"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `계약에 없는 경로는 거부한다`() {
        ModelShareContract.parse("com.ryujini.jiniphoto.modelshare", listOf("files"))
    }

    @Test
    fun `지니브라우저 모양 - models 목록과 model 파일 이름 경로도 받는다`() {
        val authority = "com.ryujini.cleanshieldbrowser.modelshare"
        assertEquals(ModelShareContract.Request.Listing, ModelShareContract.parse(authority, listOf("models")))
        assertEquals(
            ModelShareContract.Request.ModelFile("gemma-4-E2B-it.litertlm"),
            ModelShareContract.parse(authority, listOf("model", "gemma-4-E2B-it.litertlm"))
        )
        assertEquals(ModelShareContract.Request.ModelFile(null), ModelShareContract.parse(authority, listOf("model")))
        assertEquals(
            "content://com.ryujini.cleanshieldbrowser.modelshare/models",
            ModelShareContract.modelsUri(authority)
        )
        assertEquals(
            "content://com.ryujini.cleanshieldbrowser.modelshare/model/gemma-4-E2B-it.litertlm",
            ModelShareContract.modelFileUri(authority, "gemma-4-E2B-it.litertlm")
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `status 아래 하위 경로는 거부한다`() {
        ModelShareContract.parse("com.ryujini.jiniphoto.modelshare", listOf("status", "extra"))
    }

    @Test
    fun `목록 한 줄(name, size, mime)을 모델로 읽는다`() {
        val columns = listOf("name", "size", "mime")
        val model = ModelShareContract.modelFromListingRow(
            "com.ryujini.cleanshieldbrowser.modelshare",
            columns,
            listOf("gemma-4-E2B-it.litertlm", 2_588_147_712L, "application/octet-stream")
        )
        assertEquals("gemma-4-E2B-it", model?.modelId)
        assertEquals("gemma-4-E2B-it.litertlm", model?.fileName)
        assertEquals(2_588_147_712L, model?.sizeBytes)
        assertEquals("지니브라우저", model?.appLabel)

        // 반쪽 파일·모델이 아닌 파일은 버린다
        assertNull(ModelShareContract.modelFromListingRow("a.modelshare", columns, listOf("small.bin", 1024L, "")))
        assertNull(ModelShareContract.modelFromListingRow("a.modelshare", columns, listOf("notes.txt", 9_000_000L, "")))
        assertNull(ModelShareContract.modelFromListingRow("a.modelshare", columns, listOf("", 9_000_000L, "")))
    }

    @Test
    fun `모델이 없는 앱은 ready=0 인 빈 줄을 준다`() {
        val row = ModelShareContract.emptyStatusRow("1.1.0")
        assertEquals(5, row.size)
        assertEquals("", row[0])
        assertEquals(0, row[3])
        assertEquals("1.1.0", row[4])
    }

    @Test
    fun `커서 한 줄을 모델로 읽고 준비되지 않은 줄은 버린다`() {
        val columns = ModelShareContract.COLUMNS.toList()
        val ready = ModelShareContract.modelFromRow(
            "com.ryujini.jinijanggi.modelshare",
            columns,
            listOf("gemma-4-e2b", "gemma-4-E2B-it.litertlm", 2_500_000_000L, 1, "1.2.0")
        )
        assertEquals(
            SharedModel(
                authority = "com.ryujini.jinijanggi.modelshare",
                modelId = "gemma-4-e2b",
                fileName = "gemma-4-E2B-it.litertlm",
                sizeBytes = 2_500_000_000L,
                ready = true,
                version = "1.2.0"
            ),
            ready
        )
        assertEquals("지니장기", ready?.appLabel)

        val notReady = ModelShareContract.modelFromRow(
            "com.ryujini.jiniphoto.modelshare",
            columns,
            listOf("", "", 0L, 0, "1.1.0")
        )
        assertNull(notReady)
    }

    @Test
    fun `저장 공간 표시`() {
        assertEquals("-", ModelShareSize.text(0))
        assertEquals("512 B", ModelShareSize.text(512))
        assertEquals("1.5 KB", ModelShareSize.text(1536))
        assertEquals("2.00 GB", ModelShareSize.text(2_147_483_648L))
    }
}
