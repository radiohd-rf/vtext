package ru.vtext.app.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.vtext.app.data.BookRepository
import ru.vtext.app.data.OcrModelStore
import ru.vtext.app.domain.model.Book
import ru.vtext.app.domain.model.Chapter

/**
 * Распознавание сканированной книги в фоне: страницы рендерятся `PdfRenderer`,
 * читаются `IndraOcr`, складываются в главы и в EPUB.
 */
class OcrRunner(
    private val context: Context,
    private val repository: BookRepository,
    private val models: OcrModelStore,
    private val scope: CoroutineScope,
) {

    data class State(
        val running: Boolean = false,
        val bookId: String? = null,
        val page: Int = 0,
        val pageCount: Int = 0,
        val error: String? = null,
    ) {
        val progress: Float
            get() = if (pageCount > 0) (page.toFloat() / pageCount).coerceIn(0f, 1f) else 0f
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    fun start(book: Book) {
        if (job?.isActive == true) return
        if (!models.isInstalled) {
            _state.value = State(error = "Модели OCR не установлены")
            return
        }
        // Состояние «идёт» выставляем до запуска корутины: сервис уведомления
        // в этот момент только создаётся и сразу видит, что работа есть
        // (иначе он по первому же пустому состоянию закрылся бы).
        _state.value = State(running = true, bookId = book.id)
        OcrService.start(context)
        job = scope.launch(Dispatchers.Default) {
            try {
                val pages = readPages(book)
                if (pages.isEmpty()) {
                    _state.value = State(error = "Не удалось прочитать страницы PDF")
                    return@launch
                }
                // Колонтитулы, номера страниц и переносы — та же чистка, что
                // при импорте PDF/TXT.
                val cleaned = ru.vtext.app.domain.cleanup.ImportTextCleaner
                    .cleanPages(pages.map { it.text })
                    .pages
                val chapters = OcrChapterSplitter.split(pages)
                if (chapters.isEmpty()) {
                    _state.value = State(error = "На страницах не нашлось текста")
                    return@launch
                }
                val saved = repository.saveOcrChapters(book, chapters)
                repository.prepareEpub(saved)
                _state.value = State()
            } catch (cancel: CancellationException) {
                _state.value = State()
                throw cancel
            } catch (error: Exception) {
                _state.value = State(error = error.message ?: "ошибка распознавания")
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = State()
    }

    /**
     * Распознаёт все страницы. Рендер PDF идёт под мьютексом (`PdfRenderer`
     * не потокобезопасен), а распознавание — в нескольких воркерах: у каждого
     * свой `IndraOcr`. На 8 ядрах два воркера дают почти двукратное ускорение,
     * память при этом примерно удваивается, поэтому их не больше двух.
     */
    private suspend fun readPages(book: Book): List<OcrPage> = withContext(Dispatchers.Default) {
        val dir = repository.bookDir(book.id)
        val local = File(dir, "source.pdf")
        val descriptor = if (local.isFile) {
            ParcelFileDescriptor.open(local, ParcelFileDescriptor.MODE_READ_ONLY)
        } else {
            val uri = book.sourceUri?.let(Uri::parse) ?: return@withContext emptyList()
            context.contentResolver.openFileDescriptor(uri, "r")
                ?: return@withContext emptyList()
        }
        Renderer(descriptor).use { renderer ->
            val pageCount = renderer.pageCount
            _state.value = State(running = true, bookId = book.id, pageCount = pageCount)
            val workers = workerCount(pageCount)
            val renderLock = Any()
            val next = java.util.concurrent.atomic.AtomicInteger(0)
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            val results = arrayOfNulls<OcrPage>(pageCount)

            val jobs = (0 until workers).map {
                async(Dispatchers.Default) {
                    val ocr = IndraOcr(
                        modelsDir = models.dir,
                        threads = (Runtime.getRuntime().availableProcessors() / workers)
                            .coerceIn(1, 4),
                    )
                    try {
                        while (true) {
                            if (!isActive) break
                            val index = next.getAndIncrement()
                            if (index >= pageCount) break
                            val bitmap = synchronized(renderLock) { renderer.render(index, DPI) }
                            val gray = GrayImage.fromBitmap(bitmap)
                            bitmap.recycle()
                            results[index] = ocr.recognizePage(gray)
                            _state.value = State(
                                running = true,
                                bookId = book.id,
                                page = done.incrementAndGet(),
                                pageCount = pageCount,
                            )
                        }
                    } finally {
                        ocr.close()
                    }
                }
            }
            jobs.awaitAll()
            results.filterNotNull()
        }
    }

    /**
     * Сколько воркеров брать. Замер на 8 ядрах: 3 воркера по 2 потока дают
     * 1,56× против одного на 4 потока, а 2 воркера по 3 потока — только 1,16×
     * (модель плохо масштабируется внутри себя). Поэтому делим ядра на два
     * потока на воркера, но не больше трёх воркеров и не больше страниц.
     */
    private fun workerCount(pages: Int): Int {
        val cores = Runtime.getRuntime().availableProcessors()
        return (cores / 2).coerceIn(1, 3).coerceAtMost(pages.coerceAtLeast(1))
    }

    /** Обёртка над `PdfRenderer`: страница рендерится сразу в нужном масштабе. */
    private class Renderer(private val descriptor: ParcelFileDescriptor) : Closeable {
        private val renderer = PdfRenderer(descriptor)
        val pageCount: Int get() = renderer.pageCount

        fun render(index: Int, dpi: Int): Bitmap {
            val page = renderer.openPage(index)
            try {
                val width = (page.width * dpi / 72f).toInt().coerceAtLeast(1)
                val height = (page.height * dpi / 72f).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return bitmap
            } finally {
                page.close()
            }
        }

        override fun close() {
            runCatching { renderer.close() }
            runCatching { descriptor.close() }
        }
    }

    private companion object {
        const val DPI = 200
        const val PAGES_PER_CHAPTER = 10
    }
}
