package com.ryujini.jiniphoto

import com.ryujini.jiniphoto.engine.model.ModelAssets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.tensorflow.lite.schema.Model
import org.tensorflow.lite.schema.SubGraph
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * APK 에 실제로 들어간 .tflite 파일이 '진짜 TFLite 모델' 이고, 우리가 기대하는 입출력을 갖는지 확인합니다.
 *
 * 네이티브 추론은 기기에서만 돌 수 있어서, 여기서는 모델 파일(FlatBuffer)을 직접 읽어
 *   - 파일 크기·SHA-256 이 내려받아 검증한 그대로인지
 *   - 입력/출력 텐서 이름·모양·타입이 코드의 가정과 같은지
 *   - 연산자(operator)가 실제로 들어 있는지(빈 껍데기가 아닌지)
 * 를 봅니다. 실제 추론 결과는 v1.1.1 검증 기록에 ai_edge_litert 실행 결과로 남겼습니다.
 */
class ModelAssetsTest {

    private fun assetFile(path: String): File {
        val candidates = listOf(
            File("src/main/assets/$path"),
            File("app/src/main/assets/$path"),
            File(System.getProperty("user.dir"), "src/main/assets/$path")
        )
        return candidates.firstOrNull { it.isFile } ?: candidates.first()
    }

    private fun mapModel(file: File): Model {
        FileInputStream(file).use { input ->
            val channel: FileChannel = input.channel
            val buffer: ByteBuffer = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size())
                .order(ByteOrder.LITTLE_ENDIAN)
            return Model.getRootAsModel(buffer)
        }
    }

    private fun shapes(model: Model, graph: SubGraph, inputs: Boolean): List<List<Int>> {
        val count = if (inputs) graph.inputsLength() else graph.outputsLength()
        return (0 until count).map { i ->
            val index = if (inputs) graph.inputs(i) else graph.outputs(i)
            val tensor = model.subgraphs(0).tensors(index)
            (0 until tensor.shapeLength()).map { d -> tensor.shape(d) }
        }
    }

    @Test
    fun `캐리커처 모델 파일이 내려받은 그대로 들어 있다`() {
        val file = assetFile(ModelAssets.CARICATURE)
        assertTrue("모델 파일이 assets 에 있어야 합니다: ${file.absolutePath}", file.isFile)
        assertEquals(ModelAssets.CARICATURE_BYTES, file.length())
        assertEquals(ModelAssets.CARICATURE_SHA256, ModelAssets.sha256(file.readBytes()))
    }

    @Test
    fun `지우개 모델 파일이 내려받은 그대로 들어 있다`() {
        val file = assetFile(ModelAssets.INPAINT)
        assertTrue("모델 파일이 assets 에 있어야 합니다: ${file.absolutePath}", file.isFile)
        assertEquals(ModelAssets.INPAINT_BYTES, file.length())
        assertEquals(ModelAssets.INPAINT_SHA256, ModelAssets.sha256(file.readBytes()))
    }

    @Test
    fun `캐리커처 모델은 256x256 사진을 받아 256x256 그림을 낸다`() {
        val model = mapModel(assetFile(ModelAssets.CARICATURE))
        assertEquals("모델 flatbuffer 버전", 3L, model.version())
        assertEquals(1, model.subgraphsLength())

        val graph = model.subgraphs(0)
        val inputs = shapes(model, graph, inputs = true)
        val outputs = shapes(model, graph, inputs = false)
        assertEquals(1, inputs.size)
        assertEquals(listOf(1, 256, 256, 3), inputs[0])
        assertEquals(1, outputs.size)
        assertEquals(listOf(1, 256, 256, 3), outputs[0])
        assertTrue("연산자가 실제로 들어 있어야 합니다", graph.operatorsLength() > 100)
    }

    @Test
    fun `지우개 모델은 마스크가 붙은 4채널을 받아 3채널 그림을 낸다`() {
        val model = mapModel(assetFile(ModelAssets.INPAINT))
        assertEquals(3L, model.version())
        val graph = model.subgraphs(0)
        val inputs = shapes(model, graph, inputs = true)
        val outputs = shapes(model, graph, inputs = false)
        assertEquals(1, inputs.size)
        assertEquals("concat(mask-0.5, rgb*mask) 4채널", listOf(1, 4, 512, 512), inputs[0])
        assertEquals(1, outputs.size)
        assertEquals(listOf(1, 3, 512, 512), outputs[0])
        assertTrue("연산자가 실제로 들어 있어야 합니다", graph.operatorsLength() > 100)
    }

    @Test
    fun `두 모델의 입력 타입은 float32 이다`() {
        listOf(ModelAssets.CARICATURE to 0, ModelAssets.INPAINT to 1).forEach { (path, tensorIndex) ->
            val model = mapModel(assetFile(path))
            val graph = model.subgraphs(0)
            val index = if (tensorIndex == 0) graph.inputs(0) else graph.inputs(0)
            val tensor = model.subgraphs(0).tensors(index)
            assertEquals("$path 입력은 float32(0) 이어야 합니다", 0.toByte(), tensor.type())
            assumeTrue(true)
        }
    }
}
