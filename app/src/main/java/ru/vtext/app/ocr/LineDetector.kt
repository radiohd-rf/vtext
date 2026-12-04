package ru.vtext.app.ocr

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Прямоугольник строки в координатах страницы. */
data class LineBox(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    val score: Float,
) {
    val height: Float get() = (y1 - y0).coerceAtLeast(1f)
}

/**
 * Детектор строк Indra (`det.onnx`): страница уменьшается до длинной стороны
 * 1024, дополняется до кратности 32 и превращается в «карту чернил» (0 —
 * бумага, 1 — краска). Выход модели — три канала: вероятность ядра строки и
 * расстояния до верхней/нижней границы. Декод — связные компоненты по порогу.
 *
 * Перевод `page_to_input` + `decode` из `indra_ocr/det_post.py`.
 */
object LineDetector {

    const val LONG_SIDE = 1024
    const val MULTIPLE = 32
    const val OUT_STRIDE = 2
    const val CORE_X_SHRINK = 0.15f
    const val THRESHOLD = 0.5f
    const val MIN_AREA = 2

    class Input(
        val ink: FloatArray,
        val height: Int,
        val width: Int,
        val validHeight: Int,
        val validWidth: Int,
        val scale: Float,
    )

    fun pageToInput(gray: GrayImage): Input {
        val scale = LONG_SIDE.toFloat() / max(gray.height, gray.width)
        val newHeight = max(1, (gray.height * scale).roundToInt())
        val newWidth = max(1, (gray.width * scale).roundToInt())
        val resized = gray.resize(newWidth, newHeight, area = scale < 1f)
        val height = GrayImage.ceilTo(newHeight, MULTIPLE)
        val width = GrayImage.ceilTo(newWidth, MULTIPLE)
        val ink = FloatArray(height * width)
        for (y in 0 until newHeight) {
            val row = y * width
            val src = y * newWidth
            for (x in 0 until newWidth) {
                ink[row + x] = 1f - resized.pixels[src + x] / 255f
            }
        }
        return Input(ink, height, width, newHeight, newWidth, scale)
    }

    /**
     * `decode` из det_post.py: связные компоненты маски и средние расстояния
     * до границ строки. Коробки — в пикселях входа детектора.
     */
    fun decode(out: FloatArray, height: Int, width: Int): List<LineBox> {
        val stride = OUT_STRIDE
        val core = FloatArray(height * width) { 0f }
        val top = FloatArray(height * width)
        val bottom = FloatArray(height * width)
        val score = FloatArray(height * width)
        val mask = BooleanArray(height * width)
        val plane = height * width
        for (i in 0 until plane) {
            val p = 1f / (1f + exp(-out[i]))
            core[i] = p
            mask[i] = p > THRESHOLD
            top[i] = out[plane + i]
            bottom[i] = out[2 * plane + i]
            score[i] = p
        }

        val labels = IntArray(plane)
        val stats = ArrayList<IntArray>() // left, top, width, height, area
        val queue = IntArray(plane)
        var nextLabel = 0
        for (start in 0 until plane) {
            if (!mask[start] || labels[start] != 0) continue
            nextLabel++
            var head = 0
            var tail = 0
            queue[tail++] = start
            labels[start] = nextLabel
            var left = Int.MAX_VALUE
            var right = Int.MIN_VALUE
            var topRow = Int.MAX_VALUE
            var bottomRow = Int.MIN_VALUE
            var area = 0
            while (head < tail) {
                val index = queue[head++]
                val y = index / width
                val x = index % width
                area++
                if (x < left) left = x
                if (x > right) right = x
                if (y < topRow) topRow = y
                if (y > bottomRow) bottomRow = y
                if (x > 0) {
                    val n = index - 1
                    if (mask[n] && labels[n] == 0) {
                        labels[n] = nextLabel
                        queue[tail++] = n
                    }
                }
                if (x + 1 < width) {
                    val n = index + 1
                    if (mask[n] && labels[n] == 0) {
                        labels[n] = nextLabel
                        queue[tail++] = n
                    }
                }
                if (y > 0) {
                    val n = index - width
                    if (mask[n] && labels[n] == 0) {
                        labels[n] = nextLabel
                        queue[tail++] = n
                    }
                }
                if (y + 1 < height) {
                    val n = index + width
                    if (mask[n] && labels[n] == 0) {
                        labels[n] = nextLabel
                        queue[tail++] = n
                    }
                }
            }
            stats += intArrayOf(left, topRow, right - left + 1, bottomRow - topRow + 1, area)
        }
        if (stats.isEmpty()) return emptyList()

        val count = stats.size
        val sumY0 = DoubleArray(count)
        val sumY1 = DoubleArray(count)
        val sumScore = DoubleArray(count)
        val counts = DoubleArray(count)
        for (index in 0 until plane) {
            val label = labels[index] - 1
            if (label < 0) continue
            val y = index / width
            val centre = (y + 0.5f) * stride
            sumY0[label] += centre - top[index]
            sumY1[label] += centre + bottom[index]
            sumScore[label] += score[index]
            counts[label] += 1.0
        }

        val boxes = ArrayList<LineBox>(count)
        for (i in 0 until count) {
            val s = stats[i]
            if (s[4] < MIN_AREA) continue
            val y0 = (sumY0[i] / max(counts[i], 1.0)).toFloat()
            val y1 = (sumY1[i] / max(counts[i], 1.0)).toFloat()
            val lineHeight = max(1f, y1 - y0)
            val extra = min(CORE_X_SHRINK * lineHeight, 0.5f * lineHeight)
            boxes += LineBox(
                x0 = s[0] * stride - extra,
                y0 = y0,
                x1 = (s[0] + s[2]) * stride + extra,
                y1 = y1,
                score = (sumScore[i] / max(counts[i], 1.0)).toFloat(),
            )
        }
        return boxes
    }
}
