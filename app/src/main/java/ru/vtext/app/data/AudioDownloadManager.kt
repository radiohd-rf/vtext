package ru.vtext.app.data

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import ru.vtext.app.domain.model.AudioTrack

/** Состояние одной дорожки в очереди загрузки. */
enum class DownloadStatus { QUEUED, RUNNING, FAILED }

data class TrackDownload(
    val status: DownloadStatus,
    val bytes: Long = 0L,
    val total: Long = 0L,
    val error: String? = null,
) {
    val fraction: Float
        get() = if (total > 0L) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/**
 * Скачанные файлы книги и то, что сейчас качается.
 *
 * Ключ везде — облачный путь дорожки ([AudioTrack.path]), поэтому состояние
 * не разъезжается, если список дорожек перечитали и индексы сдвинулись.
 */
data class BookDownloads(
    /** path -> прогресс для дорожек в очереди и в работе. */
    val active: Map<String, TrackDownload> = emptyMap(),
    /** path дорожек, чей файл уже лежит на устройстве. */
    val done: Set<String> = emptySet(),
) {
    /** В работе или в очереди; неудачные попытки сюда не входят. */
    val running: Map<String, TrackDownload>
        get() = active.filterValues { it.status != DownloadStatus.FAILED }

    val downloading: Boolean get() = running.isNotEmpty()

    val failed: Boolean get() = active.values.any { it.status == DownloadStatus.FAILED }
}

/**
 * Скачивание дорожек облачных аудиокниг на устройство.
 *
 * Качаем по одной дорожке за раз (Semaphore(1)): так проще прогресс, отмена
 * и не упираемся в ограничения Яндекс.Диска. Файлы лежат в
 * `filesDir/books/<id>/audio/`, а путь копии пишется в tracks.json
 * ([AudioTrack.localPath]) — после перезапуска ничего заново не проверяем.
 *
 * Загрузка живёт в scope приложения и продолжается, пока процесс жив;
 * после сворачивания система может её приостановить — это осознанно.
 */
class AudioDownloadManager(
    private val context: Context,
    private val books: BookRepository,
    private val audio: AudioRepository,
    private val yandex: YandexDiskClient,
    private val scope: CoroutineScope,
) {

    private val _states = MutableStateFlow<Map<String, BookDownloads>>(emptyMap())
    val states: StateFlow<Map<String, BookDownloads>> = _states.asStateFlow()

    /** Одна дорожка за раз на всё приложение. */
    private val gate = Semaphore(1)

    private val lock = Any()
    private val jobs = mutableMapOf<String, Job>()
    private val lastPublish = mutableMapOf<String, Long>()

    /** bookId|path -> файл на устройстве; нужен резолверу плеера. */
    private val local = ConcurrentHashMap<String, File>()

    private val listeners = mutableListOf<(String) -> Unit>()

    /** Подписчик на изменения (координатор плеера обновляет список дорожек). */
    fun addListener(listener: (String) -> Unit) {
        synchronized(lock) { listeners += listener }
    }

    /** Локальная копия дорожки, если она уже скачана. */
    fun localFile(bookId: String, path: String): File? =
        local["$bookId|$path"]?.takeIf { it.isFile }

    fun isDownloaded(bookId: String, path: String): Boolean =
        _states.value[bookId]?.done?.contains(path) == true

    fun stateOf(bookId: String): BookDownloads = _states.value[bookId] ?: BookDownloads()

    /**
     * Подтягивает отметки о скачанном из tracks.json: после перезапуска
     * состояние загрузок восстанавливается без обращения к сети.
     */
    fun seed(bookId: String, tracks: List<AudioTrack>) {
        val done = HashSet<String>()
        tracks.forEach { track ->
            val path = track.localPath ?: return@forEach
            val file = File(path)
            if (file.isFile) {
                local["$bookId|${track.path}"] = file
                done += track.path
            }
        }
        _states.update { map ->
            val current = map[bookId] ?: BookDownloads()
            map + (bookId to current.copy(done = done))
        }
    }

    /** Ставит в очередь все ещё не скачанные дорожки книги. */
    fun enqueueBook(bookId: String, tracks: List<AudioTrack>) {
        tracks.forEach { track -> enqueue(bookId, track) }
    }

    fun enqueue(bookId: String, track: AudioTrack) {
        if (!track.remote) return
        if (isDownloaded(bookId, track.path)) return
        val key = "$bookId|${track.path}"
        synchronized(lock) {
            if (jobs.containsKey(key)) return
            publish(bookId, track.path, TrackDownload(DownloadStatus.QUEUED, total = track.sizeBytes))
            val job = scope.launch {
                try {
                    gate.withPermit {
                        if (!isActive) return@withPermit
                        downloadOne(bookId, track)
                    }
                } catch (cancel: CancellationException) {
                    removeActive(bookId, track.path)
                    throw cancel
                } catch (error: Throwable) {
                    android.util.Log.w("VtextDownload", "Не удалось скачать ${track.path}", error)
                    publish(
                        bookId,
                        track.path,
                        TrackDownload(
                            status = DownloadStatus.FAILED,
                            total = track.sizeBytes,
                            error = error.message ?: "Не удалось скачать файл",
                        ),
                    )
                } finally {
                    synchronized(lock) { jobs.remove(key) }
                }
            }
            jobs[key] = job
        }
    }

    /** Останавливает всю очередь книги (недокачанный файл удаляется). */
    fun cancel(bookId: String) {
        val prefix = "$bookId|"
        val keys = synchronized(lock) { jobs.keys.filter { it.startsWith(prefix) } }
        keys.forEach { key ->
            synchronized(lock) { jobs[key] }?.cancel()
        }
        _states.update { map ->
            val current = map[bookId] ?: return@update map
            map + (bookId to current.copy(active = emptyMap()))
        }
    }

    fun cancelTrack(bookId: String, path: String) {
        synchronized(lock) { jobs["$bookId|$path"] }?.cancel()
        removeActive(bookId, path)
    }

    /** Удаляет с устройства все скачанные файлы книги. */
    suspend fun removeAll(bookId: String) = withContext(Dispatchers.IO) {
        cancel(bookId)
        File(books.bookDir(bookId), "audio").deleteRecursively()
        audio.clearLocalPaths(bookId)
        local.keys.filter { it.startsWith("$bookId|") }.forEach { local.remove(it) }
        _states.update { map ->
            val current = map[bookId] ?: return@update map
            map + (bookId to current.copy(done = emptySet()))
        }
        publishListeners(bookId)
    }

    /** Удаляет один скачанный файл. */
    suspend fun removeTrack(bookId: String, track: AudioTrack) = withContext(Dispatchers.IO) {
        cancelTrack(bookId, track.path)
        track.localPath?.let { path -> runCatching { File(path).delete() } }
        local.remove("$bookId|${track.path}")
        audio.updateLocalPath(bookId, track.path, null)
        _states.update { map ->
            val current = map[bookId] ?: return@update map
            map + (bookId to current.copy(done = current.done - track.path))
        }
        publishListeners(bookId)
    }

    /** Книгу удалили: забываем её загрузки и состояние. */
    fun forget(bookId: String) {
        cancel(bookId)
        local.keys.filter { it.startsWith("$bookId|") }.forEach { local.remove(it) }
        _states.update { map -> map - bookId }
    }

    /** Убирает запись о неудачной попытке, чтобы кнопка вернулась в исходное состояние. */
    fun clearFailure(bookId: String, path: String) {
        _states.update { map ->
            val current = map[bookId] ?: return@update map
            map + (bookId to current.copy(active = current.active - path))
        }
    }

    /** Одна книга со скачанными дорожками — для экрана «Освободить место». */
    data class DownloadedBook(
        val bookId: String,
        val title: String,
        val coverPath: String?,
        val tracks: Int,
        val bytes: Long,
    )

    /** Все книги, у которых есть скачанные файлы. */
    suspend fun downloadedBooks(): List<DownloadedBook> = withContext(Dispatchers.IO) {
        books.listBooks()
            .filter { it.kind == ru.vtext.app.domain.model.BookKind.AUDIO }
            .mapNotNull { book ->
                val files = audio.tracks(book.id)
                    .mapNotNull { it.localPath }
                    .map { File(it) }
                    .filter { it.isFile }
                if (files.isEmpty()) return@mapNotNull null
                DownloadedBook(
                    bookId = book.id,
                    title = book.title,
                    coverPath = book.coverPath,
                    tracks = files.size,
                    bytes = files.sumOf { it.length() },
                )
            }
            .sortedByDescending { it.bytes }
    }

    /** Убирает недокачанные файлы, оставшиеся от прошлого запуска. */
    suspend fun cleanupPartials() = withContext(Dispatchers.IO) {        books.listBooks().forEach { book ->
            val dir = File(books.bookDir(book.id), "audio")
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".part")) file.delete()
            }
        }
    }

    private suspend fun downloadOne(bookId: String, track: AudioTrack) {
        val publicKey = books.loadBook(bookId)?.audioPublicKey
            ?: error("Книга не привязана к облаку")
        val dir = File(books.bookDir(bookId), "audio").apply { mkdirs() }
        val index = audio.tracks(bookId).indexOfFirst { it.path == track.path }
        val number = if (index >= 0) index + 1 else 1
        val sourceName = track.path.substringAfterLast('/')
        val target = File(dir, TrackNaming.storedFileName(number, sourceName))
        val partial = File(dir, target.name + ".part")
        val total = track.sizeBytes

        publish(bookId, track.path, TrackDownload(DownloadStatus.RUNNING, 0L, total))
        val job = currentCoroutineContext()[Job]
        try {
            yandex.downloadTo(publicKey, track.path, partial) { bytes ->
                // Так отмена срабатывает сразу, а не после докачки файла:
                // downloadTo пишет в блокирующем цикле без точек приостановки.
                if (job != null && !job.isActive) throw CancellationException("Загрузка отменена")
                publishProgress(bookId, track.path, bytes, total)
            }
            if (!partial.isFile || partial.length() <= 0L) error("Пустой файл")
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) error("Не удалось сохранить файл")
        } catch (error: Throwable) {
            partial.delete()
            throw error
        }

        audio.updateLocalPath(bookId, track.path, target.absolutePath)
        local["$bookId|${track.path}"] = target
        _states.update { map ->
            val current = map[bookId] ?: BookDownloads()
            map + (
                bookId to current.copy(
                    active = current.active - track.path,
                    done = current.done + track.path,
                )
                )
        }
        synchronized(lock) { lastPublish.remove("$bookId|${track.path}") }
        publishListeners(bookId)
    }

    private fun publish(bookId: String, path: String, value: TrackDownload) {
        _states.update { map ->
            val current = map[bookId] ?: BookDownloads()
            map + (bookId to current.copy(active = current.active + (path to value)))
        }
    }

    /** Прогресс приходит на каждый блок (~8 КБ) — в UI отдаём не чаще 4 раз в секунду. */
    private fun publishProgress(bookId: String, path: String, bytes: Long, total: Long) {
        val key = "$bookId|$path"
        val now = System.currentTimeMillis()
        val previous = synchronized(lock) { lastPublish[key] ?: 0L }
        if (bytes != total && now - previous < 250L) return
        synchronized(lock) { lastPublish[key] = now }
        publish(bookId, path, TrackDownload(DownloadStatus.RUNNING, bytes, total))
    }

    private fun removeActive(bookId: String, path: String) {
        _states.update { map ->
            val current = map[bookId] ?: return@update map
            map + (bookId to current.copy(active = current.active - path))
        }
        synchronized(lock) { lastPublish.remove("$bookId|$path") }
    }

    private fun publishListeners(bookId: String) {
        val copy = synchronized(lock) { listeners.toList() }
        copy.forEach { listener -> runCatching { listener(bookId) } }
    }
}
