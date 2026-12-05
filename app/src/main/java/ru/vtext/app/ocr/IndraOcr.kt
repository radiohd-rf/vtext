package ru.vtext.app.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import org.json.JSONObject

/** Строка, найденная и прочитанная OCR. */
data class OcrLine(val box: LineBox, val text: String)

/** Страница после OCR: строки в порядке чтения, метки блоков и абзацы. */
data class OcrPage(
    val lines: List<OcrLine>,
    val paragraphs: List<String>,
    /** Метка блока каждой строки (`Section-Header`, `Footnote`…) или null без модели. */
    val labels: List<String?> = emptyList(),
    /** Сноски и примечания со страницы — отдельно от текста. */
    val footnotes: List<String> = emptyList(),
) {
    val text: String get() = paragraphs.joinToString("\n\n")
}

/**
 * Минимальный локальный OCR на моделях Indra: детекция строк, распознавание,
 * порядок чтения и абзацы.
 *
 * Порт `det_post.page_to_input/decode`, `rec_preproc.crop_line/pad_batch` и
 * `order_post.order_xycut` из `indra_ocr`. Модель раскладки (`tsr_*`),
 * `order.onnx` и языковая модель пока не перенесены — это следующие шаги,
 * см. `docs/SPEC-ocr.md`.
 */
class IndraOcr(
    modelsDir: File,
    threads: Int = 4,
    /** Раскладка включается, только если рядом лежит `order.onnx`. */
    useLayout: Boolean = true,
) : Closeable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }
    private val det: OrtSession
    private val rec: OrtSession
    private val chars: List<String>
    /** Раскладка (`order.onnx`), если она лежит рядом с моделями. */
    private val layout: LayoutModel? = if (useLayout) LayoutModel(modelsDir, threads) else null

    init {
        require(modelsDir.isDirectory) { "нет папки с моделями: $modelsDir" }
        det = env.createSession(File(modelsDir, "det.onnx").absolutePath, options)
        rec = env.createSession(File(modelsDir, "rec.onnx").absolutePath, options)
        chars = readVocabulary(File(modelsDir, "meta.json"))
    }

    /** Страница целиком: строки в порядке чтения. */
    fun recognize(gray: GrayImage): List<OcrLine> {
        val lines = recognizeUnordered(gray)
        val order = ReadingOrder.xyCut(lines.map { it.box })
        return order.map { lines[it] }
    }

    /** Строки как их нашёл детектор — без сортировки (для раскладки). */
    private fun recognizeUnordered(gray: GrayImage): List<OcrLine> {
        val input = LineDetector.pageToInput(gray)
        val detBoxes = runDetector(input)
        if (detBoxes.isEmpty()) return emptyList()

        val scale = input.scale
        val pageBoxes = detBoxes.mapNotNull { box ->
            val x0 = box.x0 / scale
            val y0 = box.y0 / scale
            val x1 = box.x1 / scale
            val y1 = box.y1 / scale
            if (x1 - x0 < 2f || y1 - y0 < 2f) return@mapNotNull null
            LineBox(x0, y0, x1, y1, box.score)
        }

        val crops = pageBoxes.map { LineRecognizer.cropLine(gray, it) }
        val texts = recognizeLines(crops)
        return pageBoxes.mapIndexed { index, box -> OcrLine(box, texts[index]) }
    }

    /**
     * Страница целиком: строки в порядке чтения, без колонтитулов и сносок,
     * с метками блоков (если есть `order.onnx`) и абзацами для EPUB.
     */
    fun recognizePage(gray: GrayImage): OcrPage {
        val raw = recognizeUnordered(gray)
        val model = layout?.takeIf { it.isAvailable }
        val analysis = model?.analyze(gray, raw)
        val ordered = analysis?.order?.map { raw[it] } ?: run {
            val order = ReadingOrder.xyCut(raw.map { it.box })
            order.map { raw[it] }
        }
        val labels = analysis?.order?.map { analysis.labelOf(it) }
        val kept = ordered.indices.filter { index ->
            val label = labels?.getOrNull(index)
            label != "Page-Header" && label != "Page-Footer" && label != "Footnote"
        }
        val lines = kept.map { ordered[it] }
        val keptLabels = labels?.let { list -> kept.map { list[it] } }
        val footnotes = ordered.indices
            .filter { labels?.getOrNull(it) == "Footnote" }
            .map { ordered[it].text.trim() }
            .filter { it.isNotEmpty() }
        return OcrPage(
            lines = lines,
            paragraphs = ParagraphBuilder.build(lines),
            labels = keptLabels ?: emptyList(),
            footnotes = footnotes,
        )
    }

    private fun runDetector(input: LineDetector.Input): List<LineBox> {
        val shape = longArrayOf(1, 1, input.height.toLong(), input.width.toLong())
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(input.ink), shape)
        return tensor.use {
            det.run(mapOf("x" to it)).use { result ->
                val output = result.get(0) as OnnxTensor
                val outHeight = input.height / LineDetector.OUT_STRIDE
                val outWidth = input.width / LineDetector.OUT_STRIDE
                val flat = FloatArray(3 * outHeight * outWidth)
                output.floatBuffer.get(flat)
                LineDetector.decode(flat, outHeight, outWidth)
            }
        }
    }

    private fun recognizeLines(lines: List<LineRecognizer.Line>): List<String> {
        val texts = arrayOfNulls<String>(lines.size)
        if (lines.isEmpty()) return emptyList()
        val widths = lines.map { it.width }
        for (batch in LineRecognizer.widthBatches(widths)) {
            val batchLines = batch.map { lines[it] }
            val (data, lineWidths, width) = LineRecognizer.batchOf(batchLines)
            val height = batchLines.first().height
            val shape = longArrayOf(
                batchLines.size.toLong(),
                1,
                height.toLong(),
                width.toLong(),
            )
            val ids = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape)
            val widthsTensor = OnnxTensor.createTensor(
                env,
                LongBuffer.wrap(lineWidths),
                longArrayOf(batchLines.size.toLong()),
            )
            ids.use { x ->
                widthsTensor.use { w ->
                    rec.run(mapOf("x" to x, "widths" to w)).use { result ->
                        val idsRows = result.get("ids").orElseThrow().value as Array<LongArray>
                        val lengths = result.get("lengths").orElseThrow().value as LongArray
                        batch.forEachIndexed { i, lineIndex ->
                            texts[lineIndex] = LineRecognizer.decodeTokens(
                                idsRows[i],
                                lengths[i].toInt(),
                                chars,
                            )
                        }
                    }
                }
            }
        }
        return texts.map { it ?: "" }
    }

    override fun close() {
        layout?.close()
        det.close()
        rec.close()
        options.close()
    }

    private fun readVocabulary(meta: File): List<String> {
        val json = JSONObject(meta.readText())
        val vocab = JSONObject(json.getString("vocab"))
        val array = vocab.getJSONArray("chars")
        return List(array.length()) { array.getString(it) }
    }
}
