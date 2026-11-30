package ru.vtext.app.data

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import ru.vtext.app.domain.model.Book
import ru.vtext.app.domain.model.BookKind

/** Состояние скачивания одной текстовой книги из облака. */
data class TextDownload(
    /** Проценты 0–100; null — размер неизвестен, прогресс неопределённый. */
    val progress: Int? = null,
    /** Текст ошибки: кнопка возвращается в исходное состояние, но помечена красным. */
    val error: String? = null,
) {
    val failed: Boolean get() = error != null
}

/** Итог скачивания: библиотека обновляет список и, если нужно, открывает книгу. */
data class TextDownloadResult(
    val bookId: String,
    val success: Boolean,
    val error: String? = null,
)

/**
 * Скачивание текстовых книг облачной библиотеки по кнопке «Скачать».
 *
 * При синхронизации скачивается только описание книги ([BookRepository.createCloudPlaceholder]),
 * поэтому содержимое появляется на устройстве осознанно. Качаем по одной книге за раз
 * и сразу разбираем её в EPUB ([BookRepository.saveCloudContent]); состояние живёт
 * в scope приложения, чтобы загрузка не прерывалась при уходе с экрана библиотеки.
 */
class TextDownloadManager(
    private val context: Context,
    private val books: BookRepository,
    private val yandex: YandexDiskClient,
    private val scope: CoroutineScope,
) {

    private val _states = MutableStateFlow<Map<String, TextDownload>>(emptyMap())
    val states: StateFlow<Map<String, TextDownload>> = _states.asStateFlow()

    private val _results = MutableSharedFlow<TextDownloadResult>(extraBufferCapacity = 16)
    val results: SharedFlow<TextDownloadResult> = _results.asSharedFlow()

    /** Одна книга за раз: разбор PDF и сборка EPUB тяжёлые. */
    private val gate = Semaphore(1)

    private val lock = Any()
    private val jobs = ConcurrentHashMap<String, Job>()

    init {
        // Недокачанные файлы от прошлого запуска: загрузки не переживают процесс.
        context.cacheDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("cloud-text-") }
            ?.forEach { it.delete() }
    }

    /** Ставит книгу в очередь. Повторный вызов во время загрузки игнорируется. */
    fun download(book: Book) {
        if (book.kind != BookKind.TEXT) return
        val publicKey = book.cloudKey ?: return
        val path = book.cloudPath ?: return
        if (book.cloudMissing) return
        synchronized(lock) {
            if (jobs.containsKey(book.id)) return
            publish(book.id, TextDownload(progress = 0))
            val job = scope.launch {
                try {
                    gate.withPermit {
                        if (!isActive) return@withPermit
                        downloadOne(book, publicKey, path)
                    }
                    _states.update { it - book.id }
                    _results.tryEmit(TextDownloadResult(book.id, success = true))
                } catch (cancel: CancellationException) {
                    _states.update { it - book.id }
                    throw cancel
                } catch (error: Throwable) {
                    android.util.Log.w(
                        "VtextDownload",
                        "Не удалось скачать книгу ${book.title}",
                        error,
                    )
                    val message = error.message ?: "Не удалось скачать книгу"
                    _states.update { it + (book.id to TextDownload(error = message)) }
                    _results.tryEmit(
                        TextDownloadResult(book.id, success = false, error = message),
                    )
                } finally {
                    jobs.remove(book.id)
                    tempFile(book.id).delete()
                }
            }
            jobs[book.id] = job
        }
    }

    fun cancel(bookId: String) {
        jobs.remove(bookId)?.cancel()
        tempFile(bookId).delete()
        _states.update { it - bookId }
    }

    /** Книгу удалили или отключили библиотеку: забываем её загрузку. */
    fun forget(bookId: String) {
        cancel(bookId)
    }

    private suspend fun downloadOne(book: Book, publicKey: String, path: String) {
        val displayName = path.substringAfterLast('/').ifBlank { book.title }
        // Старая версия уже скачала файл, но не разобрала его — конвертируем
        // локально, без повторной загрузки из сети.
        if (books.hasSourceFile(book)) {
            publish(book.id, TextDownload(progress = 0))
            books.prepareLocalContent(book, displayName) { percent ->
                publish(book.id, TextDownload(progress = percent.coerceIn(0, 100)))
            }
            publish(book.id, TextDownload(progress = 100))
            return
        }
        val temp = tempFile(book.id)
        temp.delete()
        val total = book.cloudSize
        val job = currentCoroutineContext()[Job]
        yandex.downloadTo(publicKey, path, temp) { bytes ->
            // Отмена срабатывает сразу, а не после докачки файла.
            if (job != null && !job.isActive) throw CancellationException("Загрузка отменена")
            val percent = if (total > 0L) {
                (bytes * 50 / total).toInt().coerceIn(0, 50)
            } else {
                null
            }
            publish(book.id, TextDownload(progress = percent))
        }
        if (!temp.isFile || temp.length() <= 0L) error("Пустой файл")
        publish(book.id, TextDownload(progress = 50))
        temp.inputStream().use { input ->
            books.saveCloudContent(book, displayName, input) { percent ->
                publish(book.id, TextDownload(progress = (50 + percent / 2).coerceIn(50, 100)))
            }
        }
        publish(book.id, TextDownload(progress = 100))
    }

    private fun tempFile(bookId: String): File = File(context.cacheDir, "cloud-text-$bookId")

    private fun publish(bookId: String, value: TextDownload) {
        _states.update { it + (bookId to value) }
    }
}
