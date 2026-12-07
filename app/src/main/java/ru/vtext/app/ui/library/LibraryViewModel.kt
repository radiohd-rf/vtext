package ru.vtext.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.text.Collator
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.vtext.app.data.AnnotationStore
import ru.vtext.app.data.AudioDownloadManager
import ru.vtext.app.data.AudioProgressStore
import ru.vtext.app.data.AudioRepository
import ru.vtext.app.data.BookFlags
import ru.vtext.app.data.BookFlagsStore
import ru.vtext.app.data.SCHOOL_LIBRARY_PUBLIC_KEY
import ru.vtext.app.data.BookRepository
import ru.vtext.app.data.BookDownloads
import ru.vtext.app.data.BookStatus
import ru.vtext.app.data.ProgressStore
import ru.vtext.app.data.ReadingStatsStore
import ru.vtext.app.data.TextDownload
import ru.vtext.app.data.TextDownloadManager
import ru.vtext.app.domain.model.Book
import ru.vtext.app.domain.model.BookKind
import ru.vtext.app.domain.model.AudioTrack
import ru.vtext.app.domain.model.TextPreset
import ru.vtext.app.player.PlaybackCoordinator

/** Позиция чтения для карточки в библиотеке: глава и фрагмент. */
data class ReadingPosition(
    val chapter: Int,
    val segment: Int,
    val percent: Int = 0,
    /** Для аудио: время внутри главы > 0, даже если процент округлился в 0. */
    val hasProgress: Boolean = false,
) {
    val started: Boolean
        get() = hasProgress || percent > 0 || chapter > 0 || segment > 0
}

enum class LibrarySort {
    RECENT,
    TITLE,
    AUTHOR,
}

/** Фильтр полки под поиском. */
enum class LibraryFilter {
    ALL,
    FAVORITE,
    READ,
}

/** Одна книга в процессе импорта: своя строка-заглушка и свой прогресс. */
data class ImportTask(
    val key: Int,
    val kind: BookKind,
    val progress: Int? = null,
)

/** Краткая статистика чтения для карточки над списком. */
data class LibraryStats(
    val minutesToday: Int,
    val daysThisMonth: Int,
    val streak: Int,
)

data class LibraryUiState(
    val loading: Boolean = true,
    val imports: List<ImportTask> = emptyList(),
    val books: List<Book> = emptyList(),
    val positions: Map<String, ReadingPosition> = emptyMap(),
    val flags: Map<String, BookFlags> = emptyMap(),
    val query: String = "",
    val sort: LibrarySort = LibrarySort.RECENT,
    val filter: LibraryFilter = LibraryFilter.ALL,
    val selected: Set<String> = emptySet(),
    /** Локальные книги, для которых в фоне собирается EPUB: id -> проценты. */
    val preparing: Map<String, Int> = emptyMap(),
    /** Скачивание текстовых книг из облака: id -> прогресс. */
    val textDownloads: Map<String, TextDownload> = emptyMap(),
    /** Скачивание дорожек облачных аудиокниг: id -> состояние. */
    val audioDownloads: Map<String, BookDownloads> = emptyMap(),
    /** Текстовые книги, чьё содержимое уже лежит на устройстве. */
    val downloaded: Set<String> = emptySet(),
    /** Книги с локальным содержимым (текст готов, аудио скачано целиком). */
    val onDevice: Set<String> = emptySet(),
    /** Последняя читаемая книга для большой карточки. */
    val openBook: Book? = null,
    /** Недавно открытые книги для карусели (без открытой книги). */
    val recentBooks: List<Book> = emptyList(),
    /** Статистика чтения: сегодня, дни месяца, серия. */
    val stats: LibraryStats? = null,
    val error: String? = null,
    /** Скан без текстового слоя: предложить распознать сразу после импорта. */
    val ocrOffer: Book? = null,
    /** Сколько страниц в скане — для оценки времени. */
    val ocrOfferPages: Int = 0,
    /** Загрузка модели OCR: 0…1, null — не качаем. */
    val ocrDownload: Float? = null,
    val ocrError: String? = null,
    /** Книга базы загружается в память прямо сейчас (id). */
    val reading: String? = null,
) {
    /** Личная полка: локальные книги и добавленные из каталога. */
    val myBooks: List<Book>
        get() = books
            .filter { isMine(it) }
            .sortedWith(sort.comparator(flags))

    /** Облачный каталог: подключённые папки, кроме встроенной школьной. */
    val catalogBooks: List<Book>
        get() = books.filter {
            it.cloudKey != null && it.cloudKey != SCHOOL_LIBRARY_PUBLIC_KEY
        }

    /** Книги после поиска, фильтра и сортировки — то, что видно в списке. */
    val visibleBooks: List<Book>
        get() = books
            .filter { book ->
                matchesQuery(book) && filter.matches(flags[book.id] ?: BookFlags())
            }
            .sortedWith(sort.comparator(flags))

    /** Результаты поиска по названию и автору. */
    fun searchBooks(value: String): List<Book> {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return emptyList()
        return books
            .filter {
                it.title.contains(trimmed, ignoreCase = true) ||
                    it.author?.contains(trimmed, ignoreCase = true) == true
            }
            .sortedWith(LibrarySort.RECENT.comparator(flags))
    }

    val hasQuery: Boolean get() = query.isNotBlank()

    /** Режим выбора: хотя бы одна книга отмечена. */
    val selecting: Boolean get() = selected.isNotEmpty()

    /** Книга на личной полке. */
    fun isMine(book: Book): Boolean =
        book.cloudKey == null || flags[book.id]?.inMyBooks == true

    /** Содержимое книги есть на устройстве (локальные книги — всегда). */
    fun isLocal(book: Book): Boolean =
        book.kind != BookKind.TEXT || book.cloudKey == null || book.id in downloaded

    fun flagsOf(book: Book): BookFlags = flags[book.id] ?: BookFlags()

    private fun matchesQuery(book: Book): Boolean {
        if (query.isBlank()) return true
        val value = query.trim()
        return book.title.contains(value, ignoreCase = true) ||
            book.author?.contains(value, ignoreCase = true) == true
    }
}

private fun LibraryFilter.matches(flags: BookFlags): Boolean = when (this) {
    LibraryFilter.ALL -> true
    LibraryFilter.FAVORITE -> flags.favorite
    LibraryFilter.READ -> flags.status == BookStatus.READ
}

internal fun LibrarySort.comparator(flags: Map<String, BookFlags>): Comparator<Book> = when (this) {
    // «Недавние» — по времени последнего открытия; если книгу ещё не
    // открывали, берём дату добавления.
    LibrarySort.RECENT -> compareByDescending { book ->
        flags[book.id]?.lastOpenedAt?.takeIf { it > 0L } ?: book.addedAt
    }
    LibrarySort.TITLE -> Comparator { first, second -> collator.compare(first.title, second.title) }
    LibrarySort.AUTHOR -> Comparator { first, second ->
        collator.compare(first.author.orEmpty(), second.author.orEmpty())
    }
}

private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("ru-RU"))

class LibraryViewModel(
    private val context: android.content.Context,
    private val repository: BookRepository,
    private val progressStore: ProgressStore,
    private val playback: PlaybackCoordinator,
    private val audioRepository: AudioRepository,
    private val audioProgress: AudioProgressStore,
    private val bookFlagsStore: BookFlagsStore,
    private val annotationStore: AnnotationStore,
    private val pdfNotesStore: ru.vtext.app.ui.pdf.PdfNotesStore,
    private val audioDownloads: AudioDownloadManager,
    private val textDownloads: TextDownloadManager,
    private val readingStats: ReadingStatsStore,
    private val readingSession: ru.vtext.app.data.ReadingSessionStore,
    private val ocrModels: ru.vtext.app.data.OcrModelStore,
    private val ocrRunner: ru.vtext.app.ocr.OcrRunner,
) : ViewModel() {

    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    /**
     * Читает облачную книгу без сохранения в библиотеку: EPUB качается
     * во временный кэш, разбирается и остаётся в памяти; папка книги
     * по-прежнему содержит только meta.json, а прогресс, цитаты и закладки
     * сохраняются как обычно.
     */
    fun readFromCloud(book: Book) {
        viewModelScope.launch {
            val key = book.cloudKey ?: return@launch
            val path = book.cloudPath ?: return@launch
            _state.update { it.copy(error = null, reading = book.id) }
            // Уже разобрана в этой сессии или лежит в кэше — второй раз не качаем.
            val cached = repository.loadBook(book.id)?.takeIf { it.chapters.isNotEmpty() }
            if (cached != null) {
                markOpened(book.id)
                _state.update { it.copy(reading = null) }
                _openAfterDownload.emit(book.id)
                return@launch
            }
            val temp = java.io.File(context.cacheDir, "read-${book.id}.epub")
            var ready = false
            try {
                val client = ru.vtext.app.data.YandexDiskClient()
                client.downloadTo(key, path, temp)
                val parsed = repository.parseEphemeral(book, temp)
                if (parsed == null) {
                    _state.update { it.copy(error = "Не удалось прочитать книгу") }
                    return@launch
                }
                ready = true
                markOpened(book.id)
                _openAfterDownload.emit(book.id)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                _state.update { it.copy(error = error.message ?: "Не удалось скачать книгу") }
            } finally {
                // Удачный файл оставляем в кэше: если процесс умрёт, книгу
                // можно открыть заново без сети (библиотеку он не занимает).
                if (!ready) temp.delete()
                _state.update { it.copy(reading = null) }
            }
        }
    }

    /** Книгу открыть сразу после того, как она скачается (тап по облачной карточке). */
    private val pendingOpen = mutableSetOf<String>()
    private val _openAfterDownload = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val openAfterDownload: SharedFlow<String> = _openAfterDownload.asSharedFlow()

    /** Перечитывание идёт; повторные запросы (их много при синке) склеиваем. */
    private var refreshing = false
    private var refreshAgain = false

    init {
        refresh()
        // Прогресс фоновой сборки EPUB показываем прямо в списке.
        viewModelScope.launch {
            repository.prepareProgress.collect { map ->
                _state.update { it.copy(preparing = map) }
            }
        }
        // Скачивание текстов из облака: проценты в строке книги.
        viewModelScope.launch {
            textDownloads.states.collect { map ->
                _state.update { it.copy(textDownloads = map) }
            }
        }
        // Скачивание дорожек аудиокниг: кнопка «Скачать» в строке и её прогресс.
        viewModelScope.launch {
            audioDownloads.states.collect { map ->
                _state.update { it.copy(audioDownloads = map) }
            }
        }
        viewModelScope.launch {
            textDownloads.results.collect { result ->
                if (result.success) {
                    refresh()
                    if (pendingOpen.remove(result.bookId)) {
                        _openAfterDownload.tryEmit(result.bookId)
                    }
                } else {
                    pendingOpen.remove(result.bookId)
                    _state.update {
                        it.copy(error = result.error ?: "Не удалось скачать книгу")
                    }
                }
            }
        }
    }

    fun refresh() {
        if (refreshing) {
            refreshAgain = true
            return
        }
        refreshing = true
        viewModelScope.launch {
            try {
                // Спиннер только пока книг нет: при возврате в список он уже на экране.
                _state.update { it.copy(loading = it.books.isEmpty()) }
                val books = repository.listBooks()
                // Один раз после обновления: всё, что уже было в библиотеке,
                // считаем добавленным в «Мои книги».
                bookFlagsStore.migrateMyBooksOnce(
                    books.filter { it.cloudKey != null && it.cloudKey != SCHOOL_LIBRARY_PUBLIC_KEY }
                        .map { it.id },
                )
                bookFlagsStore.unmarkSchoolBooksOnce(
                    books.filter { it.cloudKey == SCHOOL_LIBRARY_PUBLIC_KEY }.map { it.id },
                )
                val ids = books.mapTo(HashSet()) { it.id }
                val downloaded = repository.downloadedTextIds(books)
                val positions = readPositions(books)
                // Книгу уже начали читать — она должна быть в «Моих книгах».
                // Чинит и старые установки, где школьная книга была открыта
                // до появления флага, и книги каталога с прогрессом.
                val initialFlags = bookFlagsStore.all()
                val startedWithoutFlag = books.filter { book ->
                    if (book.cloudKey == SCHOOL_LIBRARY_PUBLIC_KEY) return@filter false
                    val flags = initialFlags[book.id]
                    val active = positions[book.id]?.started == true ||
                        (flags?.lastOpenedAt ?: 0L) > 0L
                    active && flags?.inMyBooks != true
                }
                if (startedWithoutFlag.isNotEmpty()) {
                    startedWithoutFlag.forEach { bookFlagsStore.setInMyBooks(it.id, true) }
                }
                val flags = if (startedWithoutFlag.isEmpty()) {
                    initialFlags
                } else {
                    bookFlagsStore.all()
                }
                // Отметки о скачанных дорожках нужны и для «На устройстве»,
                // и для шторки действий; seed дешёвый (читает tracks.json).
                books.filter { it.kind == BookKind.AUDIO }
                    .forEach { book ->
                        runCatching {
                            audioDownloads.seed(book.id, audioRepository.tracks(book.id))
                        }
                    }
                val onDevice = books
                    .filter { isOnDevice(it, downloaded) }
                    .mapTo(HashSet()) { it.id }
                val ephemeral = repository.ephemeralIds()
                val candidates = books
                    .filter { book ->
                        val started = positions[book.id]?.started == true
                        val opened = (flags[book.id]?.lastOpenedAt ?: 0L) > 0L
                        val local = when {
                            book.cloudKey == null -> true
                            // Текст должен быть разобран, иначе отрывок не показать.
                            // Книга базы, прочитанная из памяти, тоже считается
                            // готовой: её текст уже разобран, просто не на диске.
                            book.kind == BookKind.TEXT ->
                                book.id in downloaded || book.id in ephemeral
                            // Аудиокнигу можно слушать онлайн — она не обязана быть скачана.
                            else -> true
                        }
                        // «Мои книги» — это личная полка: книга базы попадает сюда
                        // только по кнопке «+» на превью, даже если её уже читали.
                        val mine = book.cloudKey == null || flags[book.id]?.inMyBooks == true
                        // «Недавно открытые» — про активность, а не про полку:
                        // книга из каталога, которую слушали/читали, тоже попадает сюда.
                        // `started` — страховка для старых установок, где прогресс есть,
                        // а метки открытия ещё не было.
                        mine && (opened || started) && local
                    }
                    .sortedByDescending {
                        (flags[it.id]?.lastOpenedAt ?: 0L).takeIf { at -> at > 0L }
                            ?: it.addedAt
                    }
                val openBook = candidates.firstOrNull()
                val recentBooks = candidates.drop(1).take(RECENT_LIMIT)
                _state.update {
                    it.copy(
                        loading = false,
                        books = books,
                        positions = positions,
                        flags = flags,
                        downloaded = downloaded,
                        onDevice = onDevice,
                        openBook = openBook,
                        recentBooks = recentBooks,
                        stats = LibraryStats(
                            minutesToday = readingStats.minutesToday(),
                            daysThisMonth = readingStats.daysThisMonth(),
                            streak = readingStats.streakDays(),
                        ),
                        selected = it.selected.filterTo(HashSet()) { id -> id in ids },
                    )
                }
                // Обложки, которых ещё нет, достаём в фоне и тихо подставляем.
                if (repository.ensureCovers()) {
                    val updated = repository.listBooks()
                    _state.update {
                        it.copy(books = updated, positions = readPositions(updated))
                    }
                }
                // Дособираем EPUB локальным книгам, добавленным раньше (по одной).
                repository.pendingLocalPrepare(limit = 1).forEach { id ->
                    runCatching { repository.loadBook(id) }
                    val updated = repository.listBooks()
                    _state.update { it.copy(books = updated, positions = readPositions(updated)) }
                }
            } finally {
                refreshing = false
                if (refreshAgain) {
                    refreshAgain = false
                    refresh()
                }
            }
        }
    }

    /** Книга целиком лежит на устройстве: текст разобран, аудио скачано. */
    private fun isOnDevice(book: Book, downloaded: Set<String>): Boolean = when {
        book.cloudKey == null -> true
        book.kind == BookKind.TEXT -> book.id in downloaded
        book.chapterCount > 0 ->
            audioDownloads.stateOf(book.id).done.size >= book.chapterCount
        else -> false
    }

    fun import(uris: List<android.net.Uri>, preset: TextPreset = TextPreset.AUTO) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val tasks = uris.mapIndexed { index, _ -> ImportTask(index, BookKind.TEXT) }
            _state.update { it.copy(imports = tasks, error = null) }
            var lastError: String? = null
            val scanned = ArrayList<Book>()
            uris.forEachIndexed { index, uri ->
                try {
                    val imported = repository.importWithProgress(uri, preset) { percent ->
                        _state.update { state ->
                            state.copy(
                                imports = state.imports.map {
                                    if (it.key == index) it.copy(progress = percent) else it
                                },
                            )
                        }
                    }
                    // Новая книга сразу становится «открытой» на главной.
                    bookFlagsStore.markOpened(imported.id)
                    if (imported.noText) scanned += imported
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Throwable) {
                    // Ловим и ошибки памяти: иначе корутина умирает молча,
                    // а строка-заглушка висит на последнем проценте.
                    lastError = error.message ?: "Не удалось импортировать книгу"
                }
                // Готовая книга сразу появляется в списке, остальные ещё грузятся.
                _state.update { state ->
                    state.copy(imports = state.imports.filterNot { it.key == index })
                }
                val books = repository.listBooks()
                _state.update { state ->
                    state.copy(books = books, positions = readPositions(books))
                }
            }
            _state.update {
                it.copy(
                    imports = emptyList(),
                    loading = false,
                    flags = bookFlagsStore.all(),
                    error = lastError,
                    ocrOffer = scanned.firstOrNull(),
                    ocrOfferPages = scanned.firstOrNull()?.let { countPages(it) } ?: 0,
                )
            }
            refresh()
        }
    }

    /** Число страниц PDF — для оценки времени распознавания. */
    private fun countPages(book: Book): Int = runCatching {
        val local = java.io.File(repository.bookDir(book.id), "source.pdf")
        val descriptor = if (local.isFile) {
            android.os.ParcelFileDescriptor.open(
                local,
                android.os.ParcelFileDescriptor.MODE_READ_ONLY,
            )
        } else {
            val uri = book.sourceUri?.let(android.net.Uri::parse) ?: return@runCatching 0
            context.contentResolver.openFileDescriptor(uri, "r") ?: return@runCatching 0
        }
        android.graphics.pdf.PdfRenderer(descriptor).use { renderer ->
            val pages = renderer.pageCount
            pages
        }
    }.getOrDefault(0)

    /** Пользователь согласился распознать скан: при необходимости качаем модель. */
    fun acceptOcrOffer() {
        val book = _state.value.ocrOffer ?: return
        viewModelScope.launch {
            try {
                if (!ocrModels.isInstalled) {
                    _state.update { it.copy(ocrDownload = 0f, ocrError = null) }
                    ocrModels.download { percent ->
                        _state.update { state -> state.copy(ocrDownload = percent) }
                    }
                }
                _state.update { it.copy(ocrOffer = null, ocrDownload = null, ocrError = null) }
                ocrRunner.start(book)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        ocrDownload = null,
                        ocrError = error.message ?: "не удалось скачать модель",
                    )
                }
            }
        }
    }

    fun dismissOcrOffer() {
        _state.update { it.copy(ocrOffer = null, ocrDownload = null, ocrError = null) }
    }

    /**
     * Дорожки книги для шторки действий; заодно восстанавливает отметки
     * о скачанных файлах.
     */
    suspend fun audioTracks(bookId: String): List<AudioTrack> = withContext(Dispatchers.IO) {
        val tracks = audioRepository.tracks(bookId)
        audioDownloads.seed(bookId, tracks)
        tracks
    }

    /** Скачать всю аудиокнигу (уже скачанное пропускается). */
    fun downloadAudio(bookId: String) {
        viewModelScope.launch {
            val tracks = withContext(Dispatchers.IO) { audioRepository.tracks(bookId) }
            audioDownloads.enqueueBook(bookId, tracks)
        }
    }

    fun cancelAudioDownload(bookId: String) = audioDownloads.cancel(bookId)

    /** Удалить с устройства все скачанные файлы книги. */
    fun removeAudioDownloads(bookId: String) {
        viewModelScope.launch {
            audioDownloads.removeAll(bookId)
            refresh()
        }
    }

    /**
     * Скачать текстовую книгу из облака и разобрать её в EPUB.
     * @param openWhenDone открыть читалку, когда файл будет готов.
     */
    fun downloadText(book: Book, openWhenDone: Boolean = false) {
        // Содержимое уже на устройстве — качать нечего, просто открываем.
        if (_state.value.isLocal(book)) {
            if (openWhenDone) _openAfterDownload.tryEmit(book.id)
            return
        }
        if (openWhenDone) pendingOpen += book.id
        textDownloads.download(book)
    }

    fun cancelTextDownload(bookId: String) {
        pendingOpen.remove(bookId)
        textDownloads.cancel(bookId)
    }

    /** Удалить скачанное содержимое облачной книги, оставив её в библиотеке. */
    fun removeTextDownload(book: Book) {
        viewModelScope.launch {
            textDownloads.cancel(book.id)
            // Если книга сейчас озвучивается, останавливаем: текста на устройстве
            // больше нет, и следующий фрагмент взять неоткуда.
            playback.clearIfBook(book.id)
            repository.removeDownloadedText(book.id)
            refresh()
        }
    }

    /**
     * Импорт аудиокниг.
     *
     * @param asOneBook true — все выбранные файлы станут дорожками одной книги.
     */
    fun importAudio(uris: List<android.net.Uri>, asOneBook: Boolean) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(imports = listOf(ImportTask(0, BookKind.AUDIO)), error = null) }
            val error = try {
                val imported = audioRepository.import(uris, asOneBook)
                // Последняя добавленная книга станет «Открытой», предыдущие —
                // в «Недавно открытые». Метки времени чуть разные, чтобы
                // порядок не зависел от совпадения миллисекунд.
                val now = System.currentTimeMillis()
                imported.forEachIndexed { index, book ->
                    bookFlagsStore.markOpened(book.id, now + index)
                }
                null
            } catch (exception: Exception) {
                exception.message ?: "Не удалось импортировать аудиокнигу"
            }
            val books = repository.listBooks()
            _state.update {
                it.copy(
                    imports = emptyList(),
                    loading = false,
                    books = books,
                    positions = readPositions(books),
                    flags = bookFlagsStore.all(),
                    error = error,
                )
            }
            refresh()
        }
    }

    /** Онлайн-аудиокнига из публичной папки Яндекс.Диска: файлы не скачиваются. */
    fun importYandex(publicKey: String) {
        viewModelScope.launch {
            _state.update {
                it.copy(imports = listOf(ImportTask(0, BookKind.AUDIO)), error = null)
            }
            val error = try {
                val imported = audioRepository.importFromYandex(publicKey)
                bookFlagsStore.markOpened(imported.id)
                null
            } catch (exception: Exception) {
                exception.message ?: "Не удалось добавить аудиокнигу по ссылке"
            }
            val books = repository.listBooks()
            _state.update {
                it.copy(
                    imports = emptyList(),
                    loading = false,
                    books = books,
                    positions = readPositions(books),
                    flags = bookFlagsStore.all(),
                    error = error,
                )
            }
            refresh()
        }
    }

    fun delete(book: Book) {
        viewModelScope.launch {
            deleteInternal(book.id)
            val books = repository.listBooks()
            _state.update {
                it.copy(
                    books = books,
                    positions = readPositions(books),
                    flags = bookFlagsStore.all(),
                    selected = it.selected - book.id,
                )
            }
            refresh()
        }
    }

    fun deleteSelected() {
        val ids = _state.value.selected
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { id -> deleteInternal(id) }
            val books = repository.listBooks()
            _state.update {
                it.copy(
                    books = books,
                    positions = readPositions(books),
                    flags = bookFlagsStore.all(),
                    selected = emptySet(),
                )
            }
            refresh()
        }
    }

    private suspend fun deleteInternal(bookId: String) {
        val book = repository.bookMeta(bookId) ?: return
        if (book.cloudKey != null) {
            // Книга из облачной библиотеки остаётся в каталоге: удаляем только
            // копии с устройства, чтобы освободить место. Вернуть — кнопкой ↓.
            if (book.kind == BookKind.TEXT) {
                playback.clearIfBook(bookId)
                repository.removeDownloadedText(bookId)
            } else {
                audioDownloads.removeAll(bookId)
            }
            return
        }
        repository.delete(bookId)
        progressStore.clear(bookId)
        audioProgress.clear(bookId)
        audioDownloads.forget(bookId)
        textDownloads.forget(bookId)
        playback.clearIfBook(bookId)
        bookFlagsStore.clear(bookId)
        annotationStore.clear(bookId)
        pdfNotesStore.clear(bookId)
        readingSession.clearIfBook(bookId)
    }

    /** Открытие книги: запоминаем время — по нему строится сортировка «недавние». */
    fun markOpened(bookId: String) {
        bookFlagsStore.markOpened(bookId)
        _state.update { state ->
            val flags = state.flags.toMutableMap()
            flags[bookId] = bookFlagsStore.get(bookId)
            state.copy(flags = flags)
        }
    }

    fun toggleFavorite(book: Book) {
        val value = !_state.value.flagsOf(book).favorite
        bookFlagsStore.setFavorite(book.id, value)
        updateFlags(book.id)
    }

    /** Добавить книгу в личную полку или убрать из неё. */
    fun toggleInMyBooks(book: Book) {
        val value = !_state.value.isMine(book)
        bookFlagsStore.setInMyBooks(book.id, value)
        updateFlags(book.id)
        refresh()
    }

    fun addToMyBooks(book: Book) {
        if (_state.value.isMine(book)) return
        bookFlagsStore.setInMyBooks(book.id, true)
        updateFlags(book.id)
        refresh()
    }

    fun setStatus(book: Book, status: BookStatus) {
        bookFlagsStore.setStatus(book.id, status)
        updateFlags(book.id)
    }

    /** Пометка, которая уже стоит, снимается повторным выбором. */
    fun toggleStatus(book: Book, status: BookStatus) {
        val current = _state.value.flagsOf(book).status
        setStatus(book, if (current == status) BookStatus.NONE else status)
    }

    fun updateDetails(book: Book, title: String, author: String?) {
        viewModelScope.launch {
            repository.updateDetails(book.id, title, author)
            val books = repository.listBooks()
            _state.update { it.copy(books = books) }
        }
    }

    fun setQuery(value: String) {
        _state.update { it.copy(query = value) }
    }

    fun setSort(value: LibrarySort) {
        _state.update { it.copy(sort = value) }
    }

    fun setFilter(value: LibraryFilter) {
        _state.update { it.copy(filter = value) }
    }

    fun startSelection(book: Book) {
        _state.update { it.copy(selected = setOf(book.id)) }
    }

    fun toggleSelection(bookId: String) {
        _state.update { state ->
            val selected = if (bookId in state.selected) {
                state.selected - bookId
            } else {
                state.selected + bookId
            }
            state.copy(selected = selected)
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selected = emptySet()) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    private fun updateFlags(bookId: String) {
        _state.update { state ->
            val flags = state.flags.toMutableMap()
            flags[bookId] = bookFlagsStore.get(bookId)
            state.copy(flags = flags)
        }
    }

    private fun readPositions(books: List<Book>): Map<String, ReadingPosition> =
        books.associate { book ->
            if (book.kind == BookKind.AUDIO) {
                val saved = audioProgress.get(book.id)
                val chapter = saved?.chapterIndex ?: 0
                val hasProgress = (saved?.positionMs ?: 0L) > 0L
                val percent = saved?.percent?.takeIf { it > 0 }
                    ?: fallbackPercent(chapter, book.chapterCount)
                // Прослушали меньше 1 % — показываем «1 %», чтобы карточка
                // не выглядела пустой и книга попала в «Недавно открытые».
                val shown = if (percent <= 0 && hasProgress) 1 else percent
                book.id to ReadingPosition(chapter, 0, shown, hasProgress)
            } else {
                val (chapter, segment) = progressStore.load(book.id)
                val percent = progressStore.percent(book.id)
                    ?: fallbackPercent(chapter, book.chapterCount)
                book.id to ReadingPosition(chapter, segment, percent)
            }
        }

    /**
     * Оценка для старых записей без процента: сколько глав пройдено.
     * Точный процент пишется плеером и читалкой при сохранении позиции.
     */
    private fun fallbackPercent(chapter: Int, chapterCount: Int): Int {
        if (chapter <= 0 || chapterCount <= 0) return 0
        return (chapter * 100.0 / chapterCount).roundToInt().coerceIn(1, 99)
    }

    companion object {
        /** Сколько книг показывать в «Недавно открытые». */
        const val RECENT_LIMIT = 10

        fun factory(
            context: android.content.Context,
            repository: BookRepository,
            progressStore: ProgressStore,
            playback: PlaybackCoordinator,
            audioRepository: AudioRepository,
            audioProgress: AudioProgressStore,
            bookFlags: BookFlagsStore,
            annotations: AnnotationStore,
            pdfNotes: ru.vtext.app.ui.pdf.PdfNotesStore,
            audioDownloads: AudioDownloadManager,
            textDownloads: TextDownloadManager,
            readingStats: ReadingStatsStore,
            readingSession: ru.vtext.app.data.ReadingSessionStore,
            ocrModels: ru.vtext.app.data.OcrModelStore,
            ocrRunner: ru.vtext.app.ocr.OcrRunner,
        ) = viewModelFactory {
            initializer {
                LibraryViewModel(
                    context,
                    repository,
                    progressStore,
                    playback,
                    audioRepository,
                    audioProgress,
                    bookFlags,
                    annotations,
                    pdfNotes,
                    audioDownloads,
                    textDownloads,
                    readingStats,
                    readingSession,
                    ocrModels,
                    ocrRunner,
                )
            }
        }
    }
}
