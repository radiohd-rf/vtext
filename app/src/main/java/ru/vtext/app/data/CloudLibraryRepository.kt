package ru.vtext.app.data

import android.content.Context
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ru.vtext.app.domain.model.AudioTrack
import ru.vtext.app.domain.model.Book
import ru.vtext.app.domain.model.BookKind

/** Подключённая публичная папка Яндекс.Диска с книгами. */
data class CloudConnection(val publicKey: String, val name: String)

/** Состояние синхронизации одной облачной библиотеки. */
data class CloudSyncState(
    val syncing: Boolean = false,
    val current: String? = null,
    val added: Int = 0,
    val updated: Int = 0,
    val missing: Int = 0,
    /** Сколько книг не удалось добавить/обновить в этот проход. */
    val failed: Int = 0,
    /** Последняя ошибка по книге — чтобы было видно, что именно сломалось. */
    val lastError: String? = null,
    val error: String? = null,
    val lastSyncAt: Long = 0L,
)

/** Удалённая книга из облака: храним только метаданные, чтобы можно было вернуть. */
data class CloudTombstone(
    val publicKey: String,
    val path: String,
    val title: String,
    val kind: BookKind,
    val deletedAt: Long,
)

/** Книга, которая сейчас скачивается из облака: для строки-заглушки в библиотеке. */
data class CloudImport(
    val id: String,
    val publicKey: String,
    val path: String,
    val title: String,
    val kind: BookKind,
    val progress: Int? = null,
)

private sealed interface CloudBook {
    val path: String
    val title: String
}

private data class CloudAudioBook(
    override val path: String,
    override val title: String,
    val files: List<YandexEntry>,
    /** Картинка из папки книги — на случай, если обложка не вшита. */
    val cover: YandexEntry? = null,
) : CloudBook

private data class CloudTextBook(
    override val path: String,
    override val title: String,
    val name: String,
    val sizeBytes: Long,
    val modified: String?,
) : CloudBook

/**
 * Облачные библиотеки: публичные папки Яндекс.Диска, внутри которых лежат
 * подпапки с аудиокнигами и текстовые файлы. Можно подключить несколько папок;
 * каждая синхронизируется независимо. При синхронизации новые книги добавляются
 * в обычную библиотеку, изменённые обновляются, а пропавшие помечаются
 * «нет в облаке». Прогресс и закладки сохраняются по id книги.
 */
class CloudLibraryRepository(
    private val context: Context,
    private val books: BookRepository,
    private val audio: AudioRepository,
    private val yandex: YandexDiskClient,
    /** Вызывается для каждой удалённой книги: очистка прогресса и плеера. */
    private val onBookRemoved: (String) -> Unit = {},
) {

    private val prefs = context.getSharedPreferences("cloud_library", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    @Volatile
    private var lastAutoSyncAt = 0L

    private val _connections = MutableStateFlow<List<CloudConnection>>(emptyList())
    val connections: StateFlow<List<CloudConnection>> = _connections.asStateFlow()

    private val _syncStates = MutableStateFlow<Map<String, CloudSyncState>>(emptyMap())
    val syncStates: StateFlow<Map<String, CloudSyncState>> = _syncStates.asStateFlow()

    /** Удалённые книги: метаданные для списка «Удалённые книги», без копий. */
    private val _tombstones = MutableStateFlow(readTombstones())
    val tombstones: StateFlow<List<CloudTombstone>> = _tombstones.asStateFlow()

    private fun isIgnored(publicKey: String, path: String): Boolean =
        _tombstones.value.any { it.publicKey == publicKey && it.path == path }

    fun ignore(publicKey: String, path: String, title: String, kind: BookKind) {
        val updated = _tombstones.value
            .filterNot { it.publicKey == publicKey && it.path == path } +
            CloudTombstone(publicKey, path, title, kind, System.currentTimeMillis())
        _tombstones.value = updated
        saveTombstones(updated)
    }

    fun removeTombstone(publicKey: String, path: String) {
        val updated = _tombstones.value.filterNot {
            it.publicKey == publicKey && it.path == path
        }
        _tombstones.value = updated
        saveTombstones(updated)
    }

    private fun readTombstones(): List<CloudTombstone> {
        val raw = prefs.getString(KEY_TOMBSTONES, null)
        if (raw != null) {
            return runCatching {
                val array = JSONArray(raw)
                (0 until array.length()).mapNotNull { index ->
                    val item = array.optJSONObject(index) ?: return@mapNotNull null
                    val publicKey = item.optString("publicKey")
                    val path = item.optString("path")
                    if (publicKey.isBlank() || path.isBlank()) return@mapNotNull null
                    CloudTombstone(
                        publicKey = publicKey,
                        path = path,
                        title = item.optString("title").ifBlank {
                            path.substringAfterLast('/')
                        },
                        kind = runCatching {
                            BookKind.valueOf(item.optString("kind"))
                        }.getOrDefault(BookKind.TEXT),
                        deletedAt = item.optLong("deletedAt", 0L),
                    )
                }
            }.getOrDefault(emptyList())
        }
        // Миграция старого списка «игнорируемых» строк.
        val legacy = prefs.getString(KEY_IGNORED, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(legacy)
            (0 until array.length()).mapNotNull { index ->
                val value = array.optString(index, "")
                val split = value.indexOf('\n')
                if (split <= 0) return@mapNotNull null
                val publicKey = value.substring(0, split)
                val path = value.substring(split + 1)
                CloudTombstone(
                    publicKey,
                    path,
                    path.substringAfterLast('/'),
                    BookKind.TEXT,
                    0L,
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveTombstones(list: List<CloudTombstone>) {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject()
                    .put("publicKey", item.publicKey)
                    .put("path", item.path)
                    .put("title", item.title)
                    .put("kind", item.kind.name)
                    .put("deletedAt", item.deletedAt),
            )
        }
        prefs.edit()
            .putString(KEY_TOMBSTONES, array.toString())
            .remove(KEY_IGNORED)
            .apply()
    }

    /** Какие из удалённых книг всё ещё существуют в облаке. */
    suspend fun availablePaths(publicKeys: Set<String>): Map<String, Set<String>> =
        withContext(Dispatchers.IO) {
            publicKeys.associateWith { publicKey ->
                runCatching {
                    scan(publicKey, yandex.listFolder(publicKey)).map { it.path }.toSet()
                }.getOrDefault(emptySet())
            }
        }

    /** Убрать книгу из удалённых и попробовать снова добавить её из облака. */
    suspend fun restore(tombstone: CloudTombstone): Result<Unit> = withContext(Dispatchers.IO) {
        removeTombstone(tombstone.publicKey, tombstone.path)
        val result = runCatching { sync(tombstone.publicKey) }
        if (result.isFailure) {
            ignore(tombstone.publicKey, tombstone.path, tombstone.title, tombstone.kind)
            Result.failure(result.exceptionOrNull() ?: IllegalStateException("Не удалось вернуть книгу"))
        } else {
            Result.success(Unit)
        }
    }

    private val _imports = MutableStateFlow<List<CloudImport>>(emptyList())
    val imports: StateFlow<List<CloudImport>> = _imports.asStateFlow()

    private fun reportImport(
        id: String,
        publicKey: String,
        bookPath: String,
        title: String,
        kind: BookKind,
        progress: Int?,
    ) {
        _imports.update { list ->
            if (list.none { it.id == id }) {
                list + CloudImport(id, publicKey, bookPath, title, kind, progress)
            } else {
                list.map { if (it.id == id) it.copy(progress = progress) else it }
            }
        }
    }

    private fun clearImport(id: String) {
        _imports.update { list -> list.filterNot { it.id == id } }
    }

    /** Растёт после каждой добавленной/обновлённой книги — библиотека обновляет список. */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    init {
        migrateLegacyConnection()
        val current = readConnections().toMutableList()
        if (!prefs.getBoolean(KEY_SEEDED, false)) {
            if (current.none { it.publicKey == DEFAULT_PUBLIC_KEY }) {
                current += CloudConnection(DEFAULT_PUBLIC_KEY, DEFAULT_NAME)
                writeConnections(current)
            }
            prefs.edit().putBoolean(KEY_SEEDED, true).apply()
        }
        _connections.value = current
    }

    /** Добавить папку по публичной ссылке. Повторная ссылка не создаёт дубль. */
    suspend fun connect(link: String): Result<CloudConnection> = withContext(Dispatchers.IO) {
        val publicKey = YandexDiskLinks.normalize(link)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Нужна публичная ссылка вида https://disk.yandex.ru/d/…"),
            )
        runCatching {
            val listing = yandex.listFolder(publicKey)
            val connection = CloudConnection(publicKey, listing.name)
            val current = _connections.value.toMutableList()
            val index = current.indexOfFirst { it.publicKey == publicKey }
            if (index >= 0) {
                current[index] = connection
            } else {
                current += connection
            }
            writeConnections(current)
            _connections.value = current
            connection
        }
    }

    /**
     * Отключить библиотеку и удалить её книги из приложения: после отключения
     * источник книг пропал, поэтому «висящие» записи в каталоге не оставляем.
     */
    suspend fun disconnect(publicKey: String) = withContext(Dispatchers.IO) {
        val current = _connections.value.filterNot { it.publicKey == publicKey }
        writeConnections(current)
        _connections.value = current
        _syncStates.update { it - publicKey }
        books.listBooks()
            .filter { it.cloudKey == publicKey }
            .forEach { book ->
                books.delete(book.id)
                onBookRemoved(book.id)
            }
    }

    /**
     * Автосинхронизация при запуске/возврате в приложение. Повторный вызов
     * в течение десяти секунд игнорируется, чтобы старт приложения и onStart
     * активности не дублировали обход папок.
     */
    suspend fun syncIfConnected() {
        val now = System.currentTimeMillis()
        if (now - lastAutoSyncAt < AUTO_SYNC_GUARD_MS) return
        lastAutoSyncAt = now
        syncAll()
    }

    suspend fun syncAll() {
        _connections.value.forEach { connection ->
            sync(connection.publicKey)
        }
    }

    suspend fun sync(publicKey: String): CloudSyncState = withContext(Dispatchers.IO) {
        mutex.withLock {
            val connection = _connections.value.firstOrNull { it.publicKey == publicKey }
                ?: return@withLock CloudSyncState()
            val previous = _syncStates.value[publicKey]
            // Хвосты прошлого синка: книги уже в библиотеке, строки не нужны.
            _imports.update { list -> list.filterNot { it.publicKey == publicKey } }
            updateState(publicKey, CloudSyncState(syncing = true, lastSyncAt = previous?.lastSyncAt ?: 0L))
            try {
                val root = yandex.listFolder(connection.publicKey)
                if (root.name.isNotBlank() && root.name != connection.name) {
                    rename(connection.publicKey, root.name)
                }
                val remote = scan(connection.publicKey, root)
                val local = books.listBooks().filter { it.cloudKey == connection.publicKey }
                val localByPath = local.associateBy { it.cloudPath.orEmpty() }
                // Все новые текстовые книги показываем заглушками сразу,
                // даже если скачиваются они по очереди.
                val newTextBooks = remote.filterIsInstance<CloudTextBook>()
                    .filter { localByPath[it.path] == null && !isIgnored(publicKey, it.path) }
                newTextBooks.forEach { item ->
                    reportImport(
                        "${connection.publicKey}:${item.path}",
                        connection.publicKey,
                        item.path,
                        item.title,
                        BookKind.TEXT,
                        null,
                    )
                }
                var added = 0
                var updated = 0
                var failed = 0
                var lastError: String? = null

                for (item in remote) {
                    if (isIgnored(publicKey, item.path)) continue
                    updateState(
                        publicKey,
                        _syncStates.value[publicKey]?.copy(current = item.title) ?: CloudSyncState(
                            syncing = true,
                            current = item.title,
                        ),
                    )
                    val existing = localByPath[item.path]
                    try {
                        when {
                            existing == null -> {
                                createBook(connection, item)
                                added += 1
                                _changes.value += 1
                            }
                            item is CloudAudioBook && existing.kind == BookKind.AUDIO -> {
                                if (updateAudio(connection, existing, item)) {
                                    updated += 1
                                    _changes.value += 1
                                }
                            }
                            item is CloudTextBook && existing.kind == BookKind.TEXT -> {
                                if (updateText(connection, existing, item)) {
                                    updated += 1
                                    _changes.value += 1
                                }
                            }
                        }
                    } catch (error: Exception) {
                        // Одна проблемная книга не должна срывать всю синхронизацию,
                        // но пользователь должен видеть, что не всё добавилось.
                        failed += 1
                        if (item is CloudTextBook) {
                            clearImport("${connection.publicKey}:${item.path}")
                        }
                        lastError = "${item.title}: ${error.message ?: error.javaClass.simpleName}"
                        android.util.Log.e("CloudLibrary", "skip ${item.path}", error)
                    }
                }
                val remotePaths = remote.map { it.path }.toSet()
                var missing = 0
                for (book in local) {
                    val isMissing = book.cloudPath.orEmpty() !in remotePaths
                    if (book.cloudMissing != isMissing) {
                        books.saveMeta(book.copy(cloudMissing = isMissing))
                        _changes.value += 1
                        if (isMissing) missing += 1
                    }
                }

                CloudSyncState(
                    syncing = false,
                    added = added,
                    updated = updated,
                    missing = missing,
                    failed = failed,
                    lastError = lastError,
                    lastSyncAt = System.currentTimeMillis(),
                ).also { updateState(publicKey, it) }
            } catch (error: Exception) {
                CloudSyncState(
                    syncing = false,
                    error = error.message ?: "Не удалось обновить облачную библиотеку",
                    lastSyncAt = previous?.lastSyncAt ?: 0L,
                ).also { updateState(publicKey, it) }
            }
        }
    }

    private fun updateState(publicKey: String, state: CloudSyncState) {
        _syncStates.update { it + (publicKey to state) }
    }

    // ----- Обход папки -----

    /**
     * Папка с аудиофайлами — одна аудиокнига (вложенные папки не трогаем).
     * В остальных папках каждый текстовый файл — отдельная книга.
     */
    private suspend fun scan(publicKey: String, root: YandexListing): List<CloudBook> {
        val result = mutableListOf<CloudBook>()
        collect(publicKey, root, ROOT_PATH, 0, result)
        return result
    }

    private suspend fun collect(
        publicKey: String,
        listing: YandexListing,
        path: String,
        depth: Int,
        result: MutableList<CloudBook>,
    ) {
        if (depth > MAX_DEPTH) return
        val files = listing.entries.filter { !it.isDir }
        val audioFiles = files.filter { AudioFormats.isAudio(it.name) }
        if (audioFiles.isNotEmpty()) {
            val ordered = TrackNaming.naturalOrder(audioFiles.map { it.name })
                .map { name -> audioFiles.first { it.name == name } }
            result += CloudAudioBook(path, listing.name, ordered, pickCover(files))
            return
        }
        files.filter { isText(it.name) }.forEach { entry ->
            result += CloudTextBook(
                path = entry.relPath,
                title = entry.name.substringBeforeLast('.').ifBlank { entry.name },
                name = entry.name,
                sizeBytes = entry.sizeBytes,
                modified = entry.modified,
            )
        }
        listing.entries.filter { it.isDir }.forEach { dir ->
            try {
                collect(
                    publicKey,
                    yandex.listFolder(publicKey, dir.relPath),
                    dir.relPath,
                    depth + 1,
                    result,
                )
            } catch (error: Exception) {
                // Недоступная подпапка не должна ломать обход остальных.
                android.util.Log.e("CloudLibrary", "skip folder ${dir.relPath}", error)
            }
        }
    }

    private fun isText(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in TEXT_EXTENSIONS

    /** Картинка-обложка из папки аудиокниги: «cover/folder/front/обложка» важнее прочих. */
    private fun pickCover(files: List<YandexEntry>): YandexEntry? {
        val images = files.filter {
            it.name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS
        }
        if (images.isEmpty()) return null
        fun rank(name: String): Int {
            val base = name.substringBeforeLast('.').lowercase()
            return if (base.startsWith("cover") || base.startsWith("folder") ||
                base.startsWith("front") || base.startsWith("обложка")
            ) {
                0
            } else {
                1
            }
        }
        return images.sortedWith(compareBy({ rank(it.name) }, { it.name.lowercase() }))
            .first()
    }

    /** Скачивает картинку из папки книги в `books/<id>/cover`. */
    private suspend fun downloadCover(bookId: String, publicKey: String, entry: YandexEntry): String? {
        val dir = books.bookDir(bookId).apply { mkdirs() }
        val target = File(dir, "cover")
        val temp = File(context.cacheDir, "cover-${UUID.randomUUID()}")
        return runCatching {
            yandex.downloadTo(publicKey, entry.relPath, temp)
            temp.copyTo(target, overwrite = true)
            target.absolutePath
        }.getOrNull().also { temp.delete() }
    }

    // ----- Создание и обновление -----

    private suspend fun createBook(connection: CloudConnection, item: CloudBook): Book = when (item) {
        is CloudAudioBook -> createAudio(connection, item)
        is CloudTextBook -> createText(connection, item)
    }

    private suspend fun createAudio(connection: CloudConnection, item: CloudAudioBook): Book {
        val id = UUID.randomUUID().toString()
        val tracks = item.files.map { file ->
            AudioTrack(
                title = TrackNaming.titleFromFileName(file.name),
                path = file.relPath,
                durationMs = 0L,
                remote = true,
                sizeBytes = file.sizeBytes,
            )
        }
        val cover = item.cover?.let { downloadCover(id, connection.publicKey, it) }
        val book = Book(
            id = id,
            title = item.title,
            author = null,
            format = null,
            addedAt = System.currentTimeMillis(),
            coverPath = cover,
            chapterCount = tracks.size,
            kind = BookKind.AUDIO,
            audioPublicKey = connection.publicKey,
            cloudKey = connection.publicKey,
            cloudPath = item.path,
        )
        audio.saveTracks(id, tracks)
        books.saveMeta(book)
        return book
    }

    private suspend fun createText(connection: CloudConnection, item: CloudTextBook): Book {
        val format = books.formatOf(item.name)
            ?: throw IllegalArgumentException("Формат ${item.name} не поддерживается")
        val temp = File(context.cacheDir, "cloud-${UUID.randomUUID()}.${format.name.lowercase()}")
        val importId = "${connection.publicKey}:${item.path}"
        reportImport(
            importId,
            connection.publicKey,
            item.path,
            item.title,
            BookKind.TEXT,
            0,
        )
        try {
            yandex.downloadTo(connection.publicKey, item.path, temp) { downloaded ->
                val percent = if (item.sizeBytes > 0) {
                    (downloaded * 100 / item.sizeBytes).toInt().coerceIn(0, 100)
                } else {
                    null
                }
                reportImport(
                    importId,
                    connection.publicKey,
                    item.path,
                    item.title,
                    BookKind.TEXT,
                    percent,
                )
            }
            return temp.inputStream().use { input ->
                // Метаданные облака пишем сразу при импорте: иначе фоновый
                // прогрев успевает открыть книгу без cloudKey и удалить source.
                val book = books.importStreamDeferred(
                    displayName = item.name,
                    format = format,
                    input = input,
                    cloudKey = connection.publicKey,
                    cloudPath = item.path,
                    cloudSize = item.sizeBytes,
                    cloudModified = item.modified,
                )
                reportImport(
                    importId,
                    connection.publicKey,
                    item.path,
                    item.title,
                    BookKind.TEXT,
                    100,
                )
                book
            }
        } finally {
            temp.delete()
        }
    }

    /** @return true, если книга действительно обновилась. */
    private suspend fun updateAudio(
        connection: CloudConnection,
        existing: Book,
        item: CloudAudioBook,
    ): Boolean {
        val current = audio.tracks(existing.id)
        val known = current.associateBy { it.path }
        val merged = item.files.map { file ->
            known[file.relPath]?.copy(sizeBytes = file.sizeBytes) ?: AudioTrack(
                title = TrackNaming.titleFromFileName(file.name),
                path = file.relPath,
                durationMs = 0L,
                remote = true,
                sizeBytes = file.sizeBytes,
            )
        }
        val tracksChanged = merged.map { it.path } != current.map { it.path }
        val renamed = existing.title != item.title
        if (tracksChanged) {
            audio.saveTracks(existing.id, merged)
        }
        // Обложки не было, а в папке появилась картинка — забираем её.
        var coverPath = existing.coverPath
        if (coverPath.isNullOrBlank() && item.cover != null) {
            coverPath = downloadCover(existing.id, connection.publicKey, item.cover)
        }
        if (tracksChanged || renamed || existing.cloudMissing || coverPath != existing.coverPath) {
            books.saveMeta(
                existing.copy(
                    title = item.title,
                    coverPath = coverPath,
                    chapterCount = merged.size,
                    cloudMissing = false,
                    audioPublicKey = connection.publicKey,
                ),
            )
            return true
        }
        return false
    }

    /** @return true, если файл изменился и книга перечитана. */
    private suspend fun updateText(
        connection: CloudConnection,
        existing: Book,
        item: CloudTextBook,
    ): Boolean {
        val dir = books.bookDir(existing.id)
        val hasSource = dir.listFiles()?.any { it.name.startsWith("source.") } == true
        val hasCover = File(dir, "cover").isFile
        val unchanged = hasSource && hasCover &&
            existing.cloudSize == item.sizeBytes &&
            !item.modified.isNullOrBlank() &&
            existing.cloudModified == item.modified
        if (unchanged) {
            if (existing.cloudMissing) {
                books.saveMeta(existing.copy(cloudMissing = false))
            }
            return false
        }
        val format = books.formatOf(item.name) ?: return false
        val temp = File(context.cacheDir, "cloud-${UUID.randomUUID()}.${format.name.lowercase()}")
        try {
            yandex.downloadTo(connection.publicKey, item.path, temp)
            val updated = temp.inputStream().use { input ->
                books.replaceSourceDeferred(existing, item.name, format, input)
            }
            books.saveMeta(
                updated.copy(
                    cloudKey = connection.publicKey,
                    cloudPath = item.path,
                    cloudMissing = false,
                    cloudSize = item.sizeBytes,
                    cloudModified = item.modified,
                ),
            )
            return true
        } finally {
            temp.delete()
        }
    }

    // ----- Хранилище подключений -----

    private fun readConnections(): List<CloudConnection> {
        val raw = prefs.getString(KEY_CONNECTIONS, null)
        if (!raw.isNullOrBlank()) {
            return runCatching {
                val array = JSONArray(raw)
                (0 until array.length()).mapNotNull { index ->
                    val item = array.optJSONObject(index) ?: return@mapNotNull null
                    val publicKey = item.optString("publicKey")
                    if (publicKey.isBlank()) return@mapNotNull null
                    val name = item.optString("name").ifBlank { DEFAULT_NAME }
                    CloudConnection(publicKey, name)
                }
            }.getOrDefault(emptyList())
        }
        return emptyList()
    }

    private fun writeConnections(connections: List<CloudConnection>) {
        val array = JSONArray()
        connections.forEach { connection ->
            array.put(
                JSONObject()
                    .put("publicKey", connection.publicKey)
                    .put("name", connection.name),
            )
        }
        prefs.edit().putString(KEY_CONNECTIONS, array.toString()).apply()
    }

    /** Старые версии хранили одно подключение флагами — переносим в список. */
    private fun migrateLegacyConnection() {
        if (prefs.getString(KEY_CONNECTIONS, null) != null) return
        val publicKey = prefs.getString(LEGACY_PUBLIC, null) ?: return
        val name = prefs.getString(LEGACY_NAME, null) ?: DEFAULT_NAME
        writeConnections(listOf(CloudConnection(publicKey, name)))
        prefs.edit().remove(LEGACY_PUBLIC).remove(LEGACY_NAME).apply()
    }

    private fun rename(publicKey: String, name: String) {
        val current = _connections.value.map { connection ->
            if (connection.publicKey == publicKey) connection.copy(name = name) else connection
        }
        writeConnections(current)
        _connections.value = current
    }

    private companion object {
        const val KEY_IGNORED = "ignored"
        const val KEY_TOMBSTONES = "tombstones"
        const val KEY_CONNECTIONS = "connections"
        const val KEY_SEEDED = "defaults_seeded"
        const val LEGACY_PUBLIC = "public_key"
        const val LEGACY_NAME = "folder_name"
        const val ROOT_PATH = "/"
        const val MAX_DEPTH = 4
        const val AUTO_SYNC_GUARD_MS = 10_000L

        /** Библиотека, предустановленная в релизе. */
        const val DEFAULT_PUBLIC_KEY = "https://disk.yandex.ru/d/4E02W0jItTRutA"
        const val DEFAULT_NAME = "Книги Маши"

        val TEXT_EXTENSIONS = setOf("txt", "fb2", "epub", "pdf", "docx", "rtf")

        /** Картинки, которые можно взять обложкой аудиокниги из её папки. */
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    }
}
