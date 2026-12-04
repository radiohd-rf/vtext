package ru.vtext.app.ocr

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Страница в оттенках серого (0 — чёрный, 255 — бумага) и минимальный набор
 * операций, которые нужны пайплайну OCR: масштабирование и кроп.
 * Python-версия использует OpenCV, здесь те же операции сделаны руками —
 * поэтому их надо держать пиксель в пиксель с `cv2.resize`.
 */
class GrayImage(val width: Int, val height: Int, val pixels: IntArray) {

    fun copyAt(x: Int, y: Int): Int =
        if (x < 0 || y < 0 || x >= width || y >= height) 255 else pixels[y * width + x]

    /** Уменьшение усреднением по области — аналог `cv2.INTER_AREA`. */
    fun resizeArea(newWidth: Int, newHeight: Int): GrayImage {
        if (newWidth == width && newHeight == height) return this
        val out = IntArray(newWidth * newHeight)
        val xRatio = width.toFloat() / newWidth
        val yRatio = height.toFloat() / newHeight
        for (y in 0 until newHeight) {
            val y0 = (y * yRatio).toInt()
            val y1 = max(y0 + 1, ((y + 1) * yRatio).toInt())
            for (x in 0 until newWidth) {
                val x0 = (x * xRatio).toInt()
                val x1 = max(x0 + 1, ((x + 1) * xRatio).toInt())
                var sum = 0
                var count = 0
                for (sy in y0 until minOf(y1, height)) {
                    val row = sy * width
                    for (sx in x0 until minOf(x1, width)) {
                        sum += pixels[row + sx]
                        count++
                    }
                }
                out[y * newWidth + x] = if (count > 0) sum / count else 255
            }
        }
        return GrayImage(newWidth, newHeight, out)
    }

    /** Билинейное масштабирование — аналог `cv2.INTER_LINEAR`. */
    fun resizeLinear(newWidth: Int, newHeight: Int): GrayImage {
        if (newWidth == width && newHeight == height) return this
        val out = IntArray(newWidth * newHeight)
        val scaleX = width.toFloat() / newWidth
        val scaleY = height.toFloat() / newHeight
        for (y in 0 until newHeight) {
            val sy = (y + 0.5f) * scaleY - 0.5f
            val y0 = floor(sy).toInt().coerceIn(0, height - 1)
            val y1 = (y0 + 1).coerceAtMost(height - 1)
            val wy = (sy - y0).coerceIn(0f, 1f)
            for (x in 0 until newWidth) {
                val sx = (x + 0.5f) * scaleX - 0.5f
                val x0 = floor(sx).toInt().coerceIn(0, width - 1)
                val x1 = (x0 + 1).coerceAtMost(width - 1)
                val wx = (sx - x0).coerceIn(0f, 1f)
                val top = pixels[y0 * width + x0] * (1 - wx) + pixels[y0 * width + x1] * wx
                val bottom = pixels[y1 * width + x0] * (1 - wx) + pixels[y1 * width + x1] * wx
                out[y * newWidth + x] = (top * (1 - wy) + bottom * wy).roundToInt()
            }
        }
        return GrayImage(newWidth, newHeight, out)
    }

    fun resize(newWidth: Int, newHeight: Int, area: Boolean): GrayImage =
        if (area) resizeArea(newWidth, newHeight) else resizeLinear(newWidth, newHeight)

    /** Кроп с полями: вне страницы — бумага (255). */
    fun crop(x0: Int, y0: Int, x1: Int, y1: Int): GrayImage {
        val w = max(1, x1 - x0)
        val h = max(1, y1 - y0)
        val out = IntArray(w * h) { 255 }
        for (y in 0 until h) {
            val sy = y0 + y
            if (sy < 0 || sy >= height) continue
            for (x in 0 until w) {
                val sx = x0 + x
                if (sx < 0 || sx >= width) continue
                out[y * w + x] = pixels[sy * width + sx]
            }
        }
        return GrayImage(w, h, out)
    }

    companion object {
        fun fromBitmap(bitmap: Bitmap): GrayImage {
            val w = bitmap.width
            val h = bitmap.height
            val argb = IntArray(w * h)
            bitmap.getPixels(argb, 0, w, 0, 0, w, h)
            val gray = IntArray(w * h)
            for (i in argb.indices) {
                val c = argb[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                // Те же веса, что у cv2.COLOR_BGR2GRAY (BT.601, целочисленно).
                gray[i] = ((r * 4899 + g * 9617 + b * 1868 + 8192) shr 14).coerceIn(0, 255)
            }
            return GrayImage(w, h, gray)
        }

        fun ceilTo(value: Int, multiple: Int): Int =
            if (value % multiple == 0) value else (value / multiple + 1) * multiple

        fun roundTo(value: Float): Int = value.roundToInt()

        fun floorInt(value: Float): Int = floor(value).toInt()

        fun ceilInt(value: Float): Int = ceil(value).toInt()
    }
}
