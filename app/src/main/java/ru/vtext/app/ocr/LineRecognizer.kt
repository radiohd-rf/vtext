package ru.vtext.app.ocr

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Кроп строки и пачки для распознавателя Indra (`rec.onnx`).
 *
 * Правило кропа из `indra_ocr/rec_preproc.py`: расширить бокс на 30 % высоты
 * по бокам и на 160 % сверху/снизу (окно 3), вырезать, сжать по высоте до
 * 32 × окно = 96 px, получив «карту чернил» (1 — краска).
 */
object LineRecognizer {

    const val LINE_HEIGHT = 32
    const val PAD_Y = 0.2f
    const val PAD_X = 0.3f
    const val WIDTH_MULTIPLE = 8
    const val MIN_BATCH_WIDTH = 32
    const val MAX_WIDTH = 4096
    const val BATCH_SIZE = 64
    val WINDOW = 3

    class Line(val ink: FloatArray, val width: Int, val height: Int)

    fun cropLine(gray: GrayImage, box: LineBox, dark: Boolean? = null): Line {
        val window = WINDOW
        val padY = (window * (1 + 2 * PAD_Y) - 1) / 2
        val height = LINE_HEIGHT * window
        val h = max(1f, box.y1 - box.y0)
        val x0 = box.x0 - PAD_X * h
        val x1 = box.x1 + PAD_X * h
        val y0 = box.y0 - padY * h
        val y1 = box.y1 + padY * h

        val ix0 = kotlin.math.floor(x0).toInt()
        val iy0 = kotlin.math.floor(y0).toInt()
        val ix1 = kotlin.math.ceil(x1).toInt()
        val iy1 = kotlin.math.ceil(y1).toInt()
        val cropWidth = max(1, ix1 - ix0)
        val cropHeight = max(1, iy1 - iy0)

        val isDark = dark ?: isDarkLine(gray, box)
        val background = if (isDark) 0 else 255
        val crop = IntArray(cropWidth * cropHeight) { background }
        for (y in 0 until cropHeight) {
            val sy = iy0 + y
            if (sy < 0 || sy >= gray.height) continue
            for (x in 0 until cropWidth) {
                val sx = ix0 + x
                if (sx < 0 || sx >= gray.width) continue
                crop[y * cropWidth + x] = gray.pixels[sy * gray.width + sx]
            }
        }

        val outWidth = max(
            WIDTH_MULTIPLE,
            min(MAX_WIDTH, (cropWidth.toFloat() * height / cropHeight).roundToInt()),
        )
        val resized = GrayImage(cropWidth, cropHeight, crop).resize(
            outWidth,
            height,
            area = cropHeight > height,
        )
        val ink = FloatArray(outWidth * height)
        for (i in ink.indices) {
            val value = resized.pixels[i] / 255f
            ink[i] = if (isDark) value else 1f - value
        }
        return Line(ink, outWidth, height)
    }

    /** `is_dark_line`: светлый текст на тёмном фоне (баннер, шапка таблицы). */
    fun isDarkLine(gray: GrayImage, box: LineBox): Boolean {
        val x0 = max(0, kotlin.math.floor(box.x0).toInt())
        val x1 = min(gray.width - 1, box.x1.toInt())
        val y0 = max(0, kotlin.math.floor(box.y0).toInt())
        val y1 = min(gray.height - 1, box.y1.toInt())
        if (x1 < x0 || y1 < y0) return false
        val histogram = IntArray(256)
        var total = 0
        for (y in y0..y1) {
            val row = y * gray.width
            for (x in x0..x1) {
                histogram[gray.pixels[row + x]]++
                total++
            }
        }
        if (total == 0) return false
        val low = percentile(histogram, total, 0.02)
        val median = percentile(histogram, total, 0.5)
        val high = percentile(histogram, total, 0.98)
        return high - median > 2 * (median - low) + 8
    }

    fun batchOf(lines: List<Line>): Triple<FloatArray, LongArray, Int> {
        val height = lines.first().height
        val maxWidth = max(lines.maxOf { it.width }, MIN_BATCH_WIDTH)
        val width = ((maxWidth + WIDTH_MULTIPLE - 1) / WIDTH_MULTIPLE) * WIDTH_MULTIPLE
        val data = FloatArray(lines.size * height * width)
        val widths = LongArray(lines.size)
        lines.forEachIndexed { i, line ->
            val base = i * height * width
            for (y in 0 until height) {
                System.arraycopy(line.ink, y * line.width, data, base + y * width, line.width)
            }
            widths[i] = line.width.toLong()
        }
        return Triple(data, widths, width)
    }

    /** `width_batches`: группируем строки близкой ширины, чтобы меньше паддить. */
    fun widthBatches(widths: List<Int>): List<List<Int>> {
        val order = widths.indices.sortedBy { widths[it] }
        val batches = ArrayList<MutableList<Int>>()
        for (i in order) {
            val last = batches.lastOrNull()
            val canJoin = last != null &&
                last.size < BATCH_SIZE &&
                max(widths[i], 64) <= 1.3f * max(widths[last.first()], 64) &&
                (last.size + 1) * max(widths[i], 64) <= 64 * 640
            if (canJoin) last!!.add(i) else batches.add(mutableListOf(i))
        }
        return batches
    }

    /** CTC: повторы и blank (id 0) убираются, остальное — символы словаря. */
    fun decodeTokens(ids: LongArray, length: Int, chars: List<String>): String {
        val builder = StringBuilder(length)
        var previous = -1L
        for (i in 0 until min(length, ids.size)) {
            val id = ids[i]
            if (id != previous && id != 0L) {
                val index = id.toInt() - 1
                if (index in chars.indices) builder.append(chars[index])
            }
            previous = id
        }
        return builder.toString()
    }

    private fun percentile(histogram: IntArray, total: Int, q: Double): Double {
        val position = q * (total - 1)
        val index = kotlin.math.floor(position).toInt()
        val fraction = position - index
        var cumulative = 0
        var low = 0.0
        var high = 0.0
        var lowFound = false
        var highFound = false
        val targetHigh = min(index + 1, total - 1)
        for (value in histogram.indices) {
            cumulative += histogram[value]
            if (!lowFound && cumulative > index) {
                low = value.toDouble()
                lowFound = true
            }
            if (!highFound && cumulative > targetHigh) {
                high = value.toDouble()
                highFound = true
            }
            if (lowFound && highFound) break
        }
        val delta = high - low
        return if (fraction >= 0.5) high - delta * (1 - fraction) else low + delta * fraction
    }
}
