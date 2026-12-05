package ru.vtext.app.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Проба скорости Indra OCR на устройстве: гоняет настоящие `det.onnx` и
 * `rec.onnx` на «пустых» тензорах нужной формы. Время от значений не зависит,
 * поэтому так можно понять, укладываемся ли мы по скорости до порта пайплайна.
 */
object OcrProbe {

    private const val DET_H = 768
    private const val DET_W = 1024
    private const val REC_H = 96
    private const val REC_W = 512
    private const val REC_BATCH = 8
    private const val LINES_PER_PAGE = 45
    private const val PAGES_IN_BOOK = 400

    /**
     * Полный пайплайн на странице `filesDir/ocr-probe/page.png`: рендер уже
     * готов, поэтому это проверка Android-половины (Bitmap → серое) и порта
     * целиком — с детекцией, распознаванием, порядком чтения и абзацами.
     */
    fun runPipeline(context: Context): String {
        val dir = File(context.filesDir, "ocr-probe")
        val pageFile = File(dir, "page.png")
        if (!pageFile.isFile) {
            return "Нет страницы: ${pageFile.absolutePath}\n" +
                "Положить: adb push page.png /data/local/tmp/ и run-as … cp"
        }
        val bitmap = android.graphics.BitmapFactory.decodeFile(pageFile.absolutePath)
            ?: return "Не удалось прочитать ${pageFile.name}"
        val gray = ru.vtext.app.ocr.GrayImage.fromBitmap(bitmap)
        bitmap.recycle()

        val started = System.currentTimeMillis()
        val page = ru.vtext.app.ocr.IndraOcr(dir, threads = 4).use { ocr ->
            ocr.recognizePage(gray)
        }
        val elapsed = System.currentTimeMillis() - started

        // Замер: одна страница подряд и та же работа в нескольких воркерах.
        fun runSequential(copies: Int, threads: Int) = kotlin.system.measureTimeMillis {
            repeat(copies) {
                ru.vtext.app.ocr.IndraOcr(dir, threads = threads).use { it.recognizePage(gray) }
            }
        }
        fun runParallel(copies: Int, threads: Int) = kotlin.system.measureTimeMillis {
            runBlocking {
                (0 until copies).map {
                    async(Dispatchers.Default) {
                        ru.vtext.app.ocr.IndraOcr(dir, threads = threads).use { it.recognizePage(gray) }
                    }
                }.awaitAll()
            }
        }
        val sequential = runSequential(3, 4)
        val twoWorkers = runParallel(3, 3)
        val threeWorkers = runParallel(3, 2)

        return buildString {
            appendLine("Страница ${gray.width}×${gray.height}")
            appendLine("Время полного пайплайна: $elapsed мс")
            appendLine("Строк: ${page.lines.size}, абзацев: ${page.paragraphs.size}")
            appendLine()
            appendLine("3 страницы, 1 воркер × 4 потока: $sequential мс")
            appendLine("3 страницы, 2 воркера × 3 потока: $twoWorkers мс (${"%.2f".format(sequential.toDouble() / twoWorkers.coerceAtLeast(1))}×)")
            appendLine("3 страницы, 3 воркера × 2 потока: $threeWorkers мс (${"%.2f".format(sequential.toDouble() / threeWorkers.coerceAtLeast(1))}×)")
            appendLine()
            appendLine(page.text.take(700))
        }
    }

    fun run(context: Context, warmups: Int = 1, runs: Int = 3): String {
        val dir = File(context.filesDir, "ocr-probe")
        val detFile = File(dir, "det.onnx")
        val recFile = File(dir, "rec.onnx")
        if (!detFile.isFile || !recFile.isFile) {
            return buildString {
                appendLine("Модели не найдены в ${dir.absolutePath}")
                appendLine("Нужны det.onnx и rec.onnx.")
                appendLine("Положить: adb push … затем")
                appendLine("adb shell run-as ru.vtext.app cp /data/local/tmp/*.onnx files/ocr-probe/")
                appendLine("Сейчас в папке: " + dir.list()?.joinToString().orEmpty())
            }
        }

        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceAtMost(4))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val det = env.createSession(detFile.absolutePath, options)
        val rec = env.createSession(recFile.absolutePath, options)

        val detInput = FloatArray(DET_H * DET_W)
        val detShape = longArrayOf(1, 1, DET_H.toLong(), DET_W.toLong())
        val recInput = FloatArray(REC_BATCH * REC_H * REC_W)
        val recShape = longArrayOf(
            REC_BATCH.toLong(),
            1,
            REC_H.toLong(),
            REC_W.toLong(),
        )
        val widths = LongArray(REC_BATCH) { REC_W.toLong() }

        val report = StringBuilder()
        report.appendLine("Ядер: ${Runtime.getRuntime().availableProcessors()}")
        report.appendLine("Модели: det ${detFile.length() / 1024} КБ, rec ${recFile.length() / 1024} КБ")
        report.appendLine()

        fun runDet(): Long {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(detInput), detShape).use { tensor ->
                det.run(mapOf("x" to tensor)).use { _ -> }
            }
            return 0L
        }

        fun runRec(): Long {
            OnnxTensor.createTensor(env, FloatBuffer.wrap(recInput), recShape).use { x ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(widths), longArrayOf(REC_BATCH.toLong()))
                    .use { w ->
                        rec.run(mapOf("x" to x, "widths" to w)).use { _ -> }
                    }
            }
            return 0L
        }

        repeat(warmups) {
            runDet()
            runRec()
        }

        val detTimes = (1..runs).map { timeMs { runDet() } }
        val recTimes = (1..runs).map { timeMs { runRec() } }

        val detMs = detTimes.average()
        val recLineMs = recTimes.average() / REC_BATCH
        val pageSec = (detMs + recLineMs * LINES_PER_PAGE) / 1000.0
        val bookMinutes = pageSec * PAGES_IN_BOOK / 60.0

        report.appendLine("детекция страницы: ${fmt(detMs)} мс")
        report.appendLine("распознавание строки: ${fmt(recLineMs)} мс (пачка $REC_BATCH)")
        report.appendLine()
        report.appendLine("оценка страницы (детекция + $LINES_PER_PAGE строк): ${fmt(pageSec * 1000)} мс")
        report.appendLine("оценка книги ($PAGES_IN_BOOK стр.): ${fmt(bookMinutes)} мин")
        report.appendLine()
        report.appendLine("Порог из спеки: строка ≤ 150 мс, страница ≤ 10 с")
        report.appendLine(
            if (recLineMs <= 150 && pageSec <= 10) "→ укладываемся" else "→ НЕ укладываемся",
        )

        det.close()
        rec.close()
        options.close()
        return report.toString()
    }

    private inline fun timeMs(block: () -> Unit): Long {
        val started = System.nanoTime()
        block()
        return (System.nanoTime() - started) / 1_000_000
    }

    private fun fmt(value: Double): String = String.format("%.1f", value)
}
