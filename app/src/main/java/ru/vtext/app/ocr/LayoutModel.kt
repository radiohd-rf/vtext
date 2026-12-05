package ru.vtext.app.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Раскладка страницы моделью `order.onnx` (Indra): она даёт попарные логиты
 * порядка, класс блока для каждой строки и «одна ли это группа».
 *
 * Мы используем её ради двух вещей: настоящих глав (`Section-Header`) и того,
 * что колонтитулы (`Page-Header`/`Page-Footer`) и сноски (`Footnote`) можно
 * выбрасывать по метке, а не по частоте повторов.
 *
 * Порт `order_post.line_features`, `line_thumbs`, `_cluster`,
 * `decode_blocks_order` и `layout_post.split_blocks/join_lines`.
 */
class LayoutModel(modelsDir: File, threads: Int = 4) : Closeable {

    class Result(
        /** Индексы строк в порядке чтения (по блокам). */
        val order: List<Int>,
        /** Класс блока для каждой строки: индекс в [LABELS]. */
        val labels: IntArray,
        /** Группы строк, каждая — блок в порядке чтения. */
        val blocks: List<List<Int>>,
    ) {
        fun labelOf(line: Int): String = LABELS.getOrElse(labels[line]) { "Text" }
        fun isFurniture(line: Int): Boolean {
            val label = labelOf(line)
            return label == "Page-Header" || label == "Page-Footer"
        }
        fun isFootnote(line: Int): Boolean = labelOf(line) == "Footnote"
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }
    private val session: OrtSession? = runCatching {
        File(modelsDir, "order.onnx").takeIf { it.isFile }?.let {
            env.createSession(it.absolutePath, options)
        }
    }.getOrNull()

    val isAvailable: Boolean get() = session != null

    fun analyze(gray: GrayImage, lines: List<OcrLine>): Result {
        val fallback = Result(
            order = ReadingOrder.xyCut(lines.map { it.box }),
            labels = IntArray(lines.size),
            blocks = lines.indices.map { listOf(it) },
        )
        val model = session ?: return fallback
        if (lines.size < 2) return fallback

        val texts = lines.map { it.text }
        val feats = features(lines, gray.width.toFloat(), gray.height.toFloat(), texts)
        val thumbs = Thumbnails.build(gray, lines)
        val n = lines.size

        val featsTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(feats),
            longArrayOf(1, n.toLong(), FEATURES),
        )
        // Маска: все строки страницы валидны.
        val mask = OnnxTensor.createTensor(
            env,
            java.nio.ByteBuffer.allocateDirect(n).also { buffer ->
                buffer.put(ByteArray(n) { 1 })
                buffer.flip()
            },
            longArrayOf(1, n.toLong()),
            ai.onnxruntime.OnnxJavaType.BOOL,
        )
        val thumbsTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(thumbs),
            longArrayOf(1, n.toLong(), 1, THUMB_H.toLong(), THUMB_W.toLong()),
        )
        val hasImg = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(FloatArray(n) { 1f }),
            longArrayOf(1, n.toLong()),
        )

        return featsTensor.use { f ->
            mask.use { m ->
                thumbsTensor.use { t ->
                    hasImg.use { h ->
                        model.run(mapOf("feats" to f, "mask" to m, "thumbs" to t, "has_img" to h))
                            .use { result ->
                                val a = (result.get("a").orElseThrow().value as Array<Array<FloatArray>>)[0]
                                val cls = (result.get("cls").orElseThrow().value as Array<Array<FloatArray>>)[0]
                                val same =
                                    (result.get("same").orElseThrow().value as Array<Array<FloatArray>>)[0]
                                val labels = classify(cls)
                                val blocks = cluster(same)
                                Result(decode(a, same, lines, labels), labels, blocks)
                            }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Признаки строки (order_post.line_features)
    // ------------------------------------------------------------------

    private fun features(
        lines: List<OcrLine>,
        pageWidth: Float,
        pageHeight: Float,
        texts: List<String>,
    ): FloatArray {
        val n = lines.size
        val out = FloatArray(n * 16)
        val heights = lines.map { it.box.height }
        val medianHeight = median(heights)
        lines.forEachIndexed { i, line ->
            val box = line.box
            val width = max(box.x1 - box.x0, 1e-3f)
            val height = max(box.y1 - box.y0, 1e-3f)
            val base = i * 16
            out[base + 0] = box.x0 / pageWidth
            out[base + 1] = box.y0 / pageHeight
            out[base + 2] = box.x1 / pageWidth
            out[base + 3] = box.y1 / pageHeight
            out[base + 4] = (box.x0 + box.x1) / (2 * pageWidth)
            out[base + 5] = (box.y0 + box.y1) / (2 * pageHeight)
            out[base + 6] = width / pageWidth
            out[base + 7] = ln(height / medianHeight)
            out[base + 8] = ln(width / height) / 4f
            out[base + 9] = medianHeight / pageHeight * 20f

            val text = texts[i].trim()
            if (text.isNotEmpty()) {
                out[base + 10] = ln(1f + displayLength(text)) / 5f
                out[base + 11] = text.count { it.isDigit() }.toFloat() / text.length
                out[base + 12] = if (isBulletStart(text)) 1f else 0f
                out[base + 13] = if (text.endsWith("-")) 1f else 0f
                out[base + 14] = if (endsSentence(text)) 1f else 0f
                out[base + 15] = if (text.first().isUpperCase()) 1f else 0f
            }
        }
        return out
    }

    /** `math.log1p(display_len)`: CJK считается за два знака. */
    private fun displayLength(text: String): Int = text.length

    private fun isBulletStart(text: String): Boolean {
        val first = text.first()
        if (first in "•·—–-*«\"'(") return true
        val head = text.take(3).trimEnd('.', ')')
        return head.isNotEmpty() && head.all { it.isDigit() } && text.length > 3
    }

    private fun endsSentence(text: String): Boolean {
        val last = text.lastOrNull() ?: return false
        return last in ".!?…"
    }

    // ------------------------------------------------------------------
    // Классы блоков и кластеризация (order_post._cluster)
    // ------------------------------------------------------------------

    private fun classify(cls: Array<FloatArray>): IntArray =
        IntArray(cls.size) { row -> cls[row].indices.maxByOrNull { cls[row][it] } ?: 0 }

    private fun cluster(same: Array<FloatArray>): List<List<Int>> {
        val n = same.size
        if (n == 0) return emptyList()
        val mean = Array(n) { i -> FloatArray(n) { j -> if (i == j) 0f else same[i][j] } }
        val members = MutableList(n) { mutableListOf(it) }
        val alive = BooleanArray(n) { true }
        val size = IntArray(n) { 1 }
        var groups = n
        while (groups > 1) {
            var bestI = -1
            var bestJ = -1
            var bestV = Float.NEGATIVE_INFINITY
            for (i in 0 until n) {
                if (!alive[i]) continue
                for (j in i + 1 until n) {
                    if (!alive[j]) continue
                    val v = mean[i][j]
                    if (v > bestV) {
                        bestV = v
                        bestI = i
                        bestJ = j
                    }
                }
            }
            if (bestI < 0 || bestV <= 0f) break
            // Слияние: средние по объединению, объём взвешивает.
            val a = members[bestI]
            val b = members[bestJ]
            val merged = (a + b).sorted()
            val total = size[bestI] + size[bestJ]
            for (k in 0 until n) {
                if (!alive[k] || k == bestI || k == bestJ) continue
                val value = (mean[bestI][k] * size[bestI] + mean[bestJ][k] * size[bestJ]) / total
                mean[bestI][k] = value
                mean[k][bestI] = value
            }
            members[bestI] = merged.toMutableList()
            size[bestI] = total
            alive[bestJ] = false
            groups--
        }
        return members.filterIndexed { index, _ -> alive[index] }
            .sortedBy { it.min() }
    }

    // ------------------------------------------------------------------
    // Порядок: блоки по среднему логиту, внутри блока — XY-cut
    // ------------------------------------------------------------------

    private fun decode(
        a: Array<FloatArray>,
        same: Array<FloatArray>,
        lines: List<OcrLine>,
        labels: IntArray,
    ): List<Int> {
        val blocks = cluster(same)
        if (blocks.size <= 1) return blocks.firstOrNull() ?: lines.indices.toList()

        // Порядок блоков: средний логит «блок P раньше Q».
        val scores = Array(blocks.size) { FloatArray(blocks.size) }
        for (p in blocks.indices) {
            for (q in blocks.indices) {
                if (p == q) continue
                var sum = 0f
                var count = 0
                for (i in blocks[p]) {
                    for (j in blocks[q]) {
                        sum += a[i][j]
                        count++
                    }
                }
                scores[p][q] = if (count > 0) sum / count else 0f
            }
        }
        val blockOrder = blocks.indices.sortedWith(
            compareByDescending { p -> blocks.indices.sumOf { q -> scores[p][q].toDouble() } },
        )

        val output = ArrayList<Int>(lines.size)
        for (p in blockOrder) {
            val members = blocks[p]
            if (members.size == 1) {
                output += members
                continue
            }
            val boxes = members.map { lines[it].box }
            val grid = GRID_LABELS.contains(LABELS.getOrElse(labels[members.first()]) { "Text" })
            val local = if (grid) {
                ReadingOrder.xyCut(boxes)
            } else {
                ReadingOrder.xyCut(boxes)
            }
            local.forEach { output += members[it] }
        }
        return output
    }

    override fun close() {
        session?.close()
        options.close()
    }

    companion object {
        val LABELS = listOf(
            "Text", "Section-Header", "Page-Header", "Page-Footer", "List-Group",
            "Table", "Caption", "Footnote", "Table-Of-Contents", "Form",
        )
        private val GRID_LABELS = setOf("Table", "Form", "Table-Of-Contents")
        private const val THUMB_H = 12
        private const val THUMB_W = 48
        private const val THUMB_CTX = 0.25f
        private const val FEATURES = 16L

        private fun median(values: List<Float>): Float {
            if (values.isEmpty()) return 0f
            val sorted = values.sorted()
            val middle = sorted.size / 2
            return if (sorted.size % 2 == 0) {
                (sorted[middle - 1] + sorted[middle]) / 2f
            } else {
                sorted[middle]
            }
        }
    }
}

/** Миниатюры строк 12×48 для модели порядка (`line_thumbs`). */
object Thumbnails {

    fun build(gray: GrayImage, lines: List<OcrLine>, height: Int = 12, width: Int = 48): FloatArray {
        val out = FloatArray(lines.size * height * width)
        lines.forEachIndexed { index, line ->
            val box = line.box
            val h = max(2f, box.y1 - box.y0)
            val top = (box.y0 - 0.25f * h).toInt().coerceIn(0, gray.height)
            val bottom = (box.y1 + 0.25f * h).toInt().coerceIn(0, gray.height)
            val left = box.x0.toInt().coerceIn(0, gray.width)
            val right = box.x1.toInt().coerceIn(0, gray.width)
            if (bottom - top < 2 || right - left < 1) return@forEachIndexed
            val crop = gray.crop(left, top, right, bottom)
            val targetWidth = max(1, min(width, (crop.width.toFloat() * height / crop.height).roundToInt()))
            val resized = crop.resize(targetWidth, height, area = true)
            val base = index * height * width
            for (y in 0 until height) {
                for (x in 0 until targetWidth) {
                    out[base + y * width + x] = (255f - resized.pixels[y * targetWidth + x]) / 255f
                }
            }
        }
        return out
    }
}
