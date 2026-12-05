package ru.vtext.app.ocr

/**
 * Порядок чтения без модели — рекурсивный XY-cut из `indra_ocr/order_post.py`.
 *
 * Страница режется по самому широкому пробелу: горизонтальный разрез (между
 * рядами) ставит верхнюю часть первой, вертикальный (между колонками) — левую.
 * Если пробелов нет, остаётся порядок сверху вниз. Модель `order.onnx` в Indra
 * улучшает этот порядок, но XY-cut уже правильно разбирает колонки, а лишних
 * моделей в приложении хочется меньше.
 */
object ReadingOrder {

    /** Индексы строк в порядке чтения. */
    fun xyCut(boxes: List<LineBox>): List<Int> {
        if (boxes.size <= 1) return boxes.indices.toList()
        return cut(boxes, boxes.indices.toList())
    }

    private fun cut(boxes: List<LineBox>, ids: List<Int>): List<Int> {
        if (ids.size <= 1) return ids
        val vertical = bestCut(boxes, ids, axisX = false)
        val horizontal = bestCut(boxes, ids, axisX = true)
        if (vertical.second < 0 && horizontal.second < 0) return topDown(boxes, ids)
        val chosen = if (vertical.first >= horizontal.first) vertical else horizontal
        val (_, k, order) = chosen
        // order уже содержит глобальные индексы строк.
        val left = order.subList(0, k)
        val right = order.subList(k, order.size)
        return cut(boxes, left) + cut(boxes, right)
    }

    /** (ширина пробела, позиция разреза, порядок по началу) — как `best_cut`. */
    private fun bestCut(
        boxes: List<LineBox>,
        ids: List<Int>,
        axisX: Boolean,
    ): Triple<Float, Int, List<Int>> {
        val sorted = ids.sortedBy { start(boxes[it], axisX) }
        var end = finish(boxes[sorted[0]], axisX)
        var bestGap = 0f
        var bestK = -1
        for (k in 1 until sorted.size) {
            val startValue = start(boxes[sorted[k]], axisX)
            val gap = startValue - end
            if (gap > bestGap) {
                bestGap = gap
                bestK = k
            }
            end = maxOf(end, finish(boxes[sorted[k]], axisX))
        }
        return Triple(bestGap, bestK, sorted)
    }

    /** Строки сверху вниз; строки одного ряда (центры ближе половины высоты) — слева направо. */
    private fun topDown(boxes: List<LineBox>, ids: List<Int>): List<Int> {
        val medianHeight = median(ids.map { boxes[it].height })
        val step = maxOf(medianHeight * 0.5f, 1e-3f)
        return ids.sortedWith(
            compareBy(
                { kotlin.math.round((boxes[it].y0 + boxes[it].y1) / 2f / step) },
                { boxes[it].x0 },
            ),
        )
    }

    private fun start(box: LineBox, axisX: Boolean): Float = if (axisX) box.x0 else box.y0

    private fun finish(box: LineBox, axisX: Boolean): Float = if (axisX) box.x1 else box.y1

    fun median(values: List<Float>): Float {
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

/**
 * Сборка абзацев из строк в порядке чтения. Пока простая эвристика: абзац
 * рвётся на большом вертикальном промежутке или когда предыдущая строка
 * заметно короче остальных и закончилась точкой/двоеточием.
 */
object ParagraphBuilder {

    fun build(lines: List<OcrLine>): List<String> {
        if (lines.isEmpty()) return emptyList()
        val heights = lines.map { it.box.height }
        val medianHeight = ReadingOrder.median(heights)
        val rightEdge = lines.maxOf { it.box.x1 }
        val paragraphs = ArrayList<StringBuilder>()
        var current = StringBuilder()
        lines.forEachIndexed { index, line ->
            val previous = lines.getOrNull(index - 1)
            val newParagraph = current.isEmpty() || previous == null || line.endParagraph(previous, medianHeight, rightEdge)
            if (newParagraph) {
                if (current.isNotEmpty()) paragraphs += current
                current = StringBuilder(line.text)
            } else {
                // Перенос внутри слова: «ра- боту» → «работу».
                val tail = current.lastOrNull()
                if (tail == '-' && line.text.firstOrNull()?.isLowerCase() == true) {
                    current.setLength(current.length - 1)
                    current.append(line.text)
                } else {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(line.text)
                }
            }
        }
        if (current.isNotEmpty()) paragraphs += current
        return paragraphs.map { it.toString().trim() }.filter { it.isNotEmpty() }
    }

    private fun OcrLine.endParagraph(
        previous: OcrLine,
        medianHeight: Float,
        rightEdge: Float,
    ): Boolean {
        val gap = box.y0 - previous.box.y1
        if (gap > medianHeight * 0.8f) return true
        val shortPrevious = (rightEdge - previous.box.x1) > medianHeight * 3f
        val endsSentence = previous.text.trimEnd().let { it.endsWith(".") || it.endsWith(":") || it.endsWith("!") || it.endsWith("?") }
        return shortPrevious && endsSentence
    }
}
