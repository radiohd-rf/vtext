package ru.vtext.app.ocr

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Сверка Kotlin-порта с Python-версией Indra на одной и той же странице.
 *
 * Тест не входит в обычный прогон: ему нужны модели (~5 МБ) и эталон,
 * которые лежат в `ocr-lab/` (папка в .gitignore). Запуск:
 *
 *   ./gradlew :app:testDebugUnitTest --tests "ru.vtext.app.ocr.OcrParityTest"
 *
 * Пути можно переопределить: -Docr.fixture=… -Docr.models=…
 */
class OcrParityTest {

    // Тесты запускаются из каталога модуля (app/), models и эталон лежат
    // в корне репозитория.
    private val fixtureDir = File(System.getProperty("ocr.fixture") ?: "../ocr-lab/out/fixture")
    private val modelsDir = File(System.getProperty("ocr.models") ?: "../ocr-lab/out/models")

    @Test
    fun pageTextMatchesPython() {
        assumeTrue(
            "нет моделей или эталона — тест пропущен",
            File(modelsDir, "rec.onnx").isFile && File(fixtureDir, "page.png").isFile,
        )

        // Страница лежит сырыми байтами (1 байт = 1 пиксель), чтобы тесту
        // не нужны были ни Bitmap, ни java.awt.
        val meta = JSONObject(File(fixtureDir, "indra.json").readText())
        val width = meta.getInt("width")
        val height = meta.getInt("height")
        val bytes = File(fixtureDir, "page.gray").readBytes()
        require(bytes.size == width * height) {
            "ожидалось ${width * height} байт, есть ${bytes.size}"
        }
        val gray = GrayImage(width, height, IntArray(bytes.size) { bytes[it].toInt() and 0xFF })

        // Без раскладки: тест сверяет базовый порт с Python, а метки блоков
        // проверяет LayoutParityTest.
        val ocr = IndraOcr(modelsDir, threads = 8, useLayout = false)
        val page = try {
            ocr.recognizePage(gray)
        } finally {
            ocr.close()
        }
        val lines = page.lines

        val expected = JSONObject(File(fixtureDir, "indra.json").readText())
        val expectedText = expected.getString("text")
        val gotText = page.text

        val cer = cer(normalize(gotText), normalize(expectedText))
        println("строк Kotlin: ${lines.size}, символов: ${gotText.length}")
        println("строк Indra:  ${expected.toString().length}, символов: ${expectedText.length}")
        println("CER по тексту страницы: ${"%.1f".format(cer * 100)} %")
        println("--- первые 300 символов Kotlin ---")
        println(gotText.take(300))
        println("--- первые 300 символов Indra ---")
        println(expectedText.take(300))

        assertTrue("слишком много расхождений: CER ${cer * 100} %", cer < 0.15)
    }

    private fun normalize(text: String): String = text
        .lowercase()
        .replace("ё", "е")
        // Переносы внутри слова («ра- боту») склеиваем с обеих сторон: наш
        // пайплайн делает это сразу, Python оставляет дефис.
        .replace(Regex("([а-яa-z])-\\s*([а-яa-z])"), "$1$2")
        .replace(Regex("[^а-яa-z0-9 ]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun cer(a: String, b: String): Double {
        if (b.isEmpty()) return if (a.isEmpty()) 0.0 else 1.0
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length].toDouble() / b.length
    }
}
