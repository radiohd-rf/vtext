package ru.vtext.app.ocr

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Сверка порта `order.onnx` с Python: блоки страницы должны получить те же
 * метки (`Page-Header`, `Text`, `Footnote`, `Page-Footer`).
 *
 * Нужны модели и эталон в `ocr-lab/` (папка в .gitignore), иначе тест
 * пропускается.
 */
class LayoutParityTest {

    private val fixtureDir = File(System.getProperty("ocr.fixture") ?: "../ocr-lab/out/layout")
    private val modelsDir = File(System.getProperty("ocr.models") ?: "../ocr-lab/out/models")

    @Test
    fun blocksMatchPythonLabels() {
        val grayFile = File(fixtureDir, "page.gray")
        assumeTrue(
            "нет order.onnx или эталона — тест пропущен",
            File(modelsDir, "order.onnx").isFile && grayFile.isFile,
        )
        val data = JSONObject(File(fixtureDir, "layout.json").readText())
        val width = data.getInt("width")
        val height = data.getInt("height")
        val bytes = grayFile.readBytes()
        val gray = GrayImage(width, height, IntArray(bytes.size) { bytes[it].toInt() and 0xFF })

        val linesJson = data.getJSONArray("lines")
        val lines = (0 until linesJson.length()).map { index ->
            val item = linesJson.getJSONObject(index)
            val box = item.getJSONArray("box")
            OcrLine(
                box = LineBox(
                    box.getDouble(0).toFloat(),
                    box.getDouble(1).toFloat(),
                    box.getDouble(2).toFloat(),
                    box.getDouble(3).toFloat(),
                    1f,
                ),
                text = item.getString("text"),
            )
        }

        val model = LayoutModel(modelsDir, threads = 8)
        assertTrue("order.onnx не загрузился", model.isAvailable)
        val result = try {
            model.analyze(gray, lines)
        } finally {
            model.close()
        }

        val blocks = data.getJSONArray("blocks")
        var matched = 0
        for (index in 0 until blocks.length()) {
            val block = blocks.getJSONObject(index)
            val bbox = block.getJSONArray("bbox")
            val x0 = bbox.getDouble(0).toFloat()
            val y0 = bbox.getDouble(1).toFloat()
            val x1 = bbox.getDouble(2).toFloat()
            val y1 = bbox.getDouble(3).toFloat()
            val inside = lines.indices.filter { i ->
                val centreY = (lines[i].box.y0 + lines[i].box.y1) / 2f
                val centreX = (lines[i].box.x0 + lines[i].box.x1) / 2f
                centreX in x0..x1 && centreY in y0..y1
            }
            if (inside.isEmpty()) continue
            val votes = inside.groupingBy { result.labelOf(it) }.eachCount()
            val guess = votes.maxByOrNull { it.value }?.key ?: "Text"
            val expected = block.getString("label")
            println("блок $index: Python=$expected, Kotlin=$guess (строк ${inside.size})")
            if (guess == expected) matched++
        }
        println("совпало блоков: $matched из ${blocks.length()}, строк ${lines.size}, групп ${result.blocks.size}")
        assertTrue("метки блоков расходятся: $matched из ${blocks.length()}", matched >= 4)
    }
}
