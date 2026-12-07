package ru.vtext.app.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import ru.vtext.app.data.Annotation
import ru.vtext.app.data.AnnotationKind
import ru.vtext.app.data.AnnotationStore
import ru.vtext.app.data.BookRepository
import ru.vtext.app.data.Bookmark
import ru.vtext.app.data.BookmarkStore
import ru.vtext.app.data.ProgressStore
import ru.vtext.app.data.ReaderSettingsStore
import ru.vtext.app.data.ReadingSession
import ru.vtext.app.data.ReadingSessionStore
import ru.vtext.app.domain.TextMarkup
import ru.vtext.app.domain.bookPercent
import ru.vtext.app.domain.notes.BookNotes
import ru.vtext.app.domain.notes.NoteRef
import ru.vtext.app.domain.model.Book
import ru.vtext.app.tts.SileroText

/** Ссылка на примечание внутри текста: диапазон символов и метка. */
data class NoteSpan(val start: Int, val end: Int, val label: String)

/** Разметка ссылок: `⟦12⟧` → «[12]» + диапазон для тапа. */
object NoteMarkup {
    private val MARKER = Regex("⟦([^⟧]*)⟧")

    /**
     * Чистим текст, не трогая метки примечаний: `displayText` вырезает цифры,
     * приклеенные к букве («mariages.21»), и от `⟦p10-1⟧` осталось бы `⟦p-1⟧`.
     */
    fun prepare(text: String, transform: (String) -> String): String {
        if (!text.contains('⟦')) return transform(text)
        val builder = StringBuilder()
        var last = 0
        MARKER.findAll(text).forEach { match ->
            builder.append(transform(text.substring(last, match.range.first)))
            builder.append(match.value)
            last = match.range.last + 1
        }
        builder.append(transform(text.substring(last)))
        return builder.toString()
    }

    fun render(text: String): Pair<String, List<NoteSpan>> {
        if (!text.contains('⟦')) return text to emptyList()
        val builder = StringBuilder()
        val spans = mutableListOf<NoteSpan>()
        var last = 0
        MARKER.findAll(text).forEach { match ->
            builder.append(text, last, match.range.first)
            val label = match.groupValues[1]
            if (label.isBlank()) {
                // Пустая метка ⟦⟧ — мусор извлечения, просто выбрасываем.
                last = match.range.last + 1
                return@forEach
            }
            // Сноска страницы: метка «p12-3», показываем «[3]».
            val display = if (label.contains('-')) {
                label.substringAfterLast('-')
            } else {
                label
            }
            val start = builder.length
            builder.append('[').append(display).append(']')
            spans += NoteSpan(start, builder.length, label)
            last = match.range.last + 1
        }
        builder.append(text, last, text.length)
        return builder.toString() to spans
    }
}

/** Элемент ленты читалки: заголовок главы или абзац. */
sealed interface ReaderItem {
    val chapterIndex: Int

    data class Header(override val chapterIndex: Int, val title: String) : ReaderItem

    data class Paragraph(
        override val chapterIndex: Int,
        val segmentIndex: Int,
        val text: String,
        val notes: List<NoteSpan> = emptyList(),
    ) : ReaderItem

    data class Image(
        override val chapterIndex: Int,
        val afterSegment: Int,
        val path: String,
        val alt: String,
    ) : ReaderItem
}

data class ReaderUiState(
    val loading: Boolean = true,
    val book: Book? = null,
    val items: List<ReaderItem> = emptyList(),
    /** Индекс элемента, с которого начинать после загрузки. */
    val startIndex: Int = 0,
    val chapterIndex: Int = 0,
    val segmentIndex: Int = 0,
    /** Смещение внутри абзаца: страница может начинаться в середине длинного абзаца. */
    val charOffset: Int = 0,
    val style: ReaderStyle = ReaderStyle(),
    val bookmarks: List<Bookmark> = emptyList(),
    /** Сохранённые цитаты и заметки книги. */
    val annotations: List<Annotation> = emptyList(),
    /** Индекс видимого элемента — по нему считаем прогресс. */
    val positionIndex: Int = 0,
    /** Стихи: строки идут отдельными абзацами, между ними нужен меньший отступ. */
    val verse: Boolean = false,
    /** У PDF-книги есть исходный файл — можно открыть «Оригинал». */
    val hasPdfSource: Boolean = false,
    /** В PDF нет читаемого текста (скан): предлагаем открыть оригинал. */
    val noText: Boolean = false,
    /** Индекс примечаний книги (глава «Примечания»). */
    val notes: BookNotes? = null,
    val error: String? = null,
) {
    val chapterCount: Int get() = book?.chapters?.size ?: 0
    val chapterTitle: String? get() = book?.chapters?.getOrNull(chapterIndex)?.title
    val progress: Float
        get() = if (items.isEmpty()) 0f else (positionIndex.toFloat() / items.size).coerceIn(0f, 1f)
}

class ReaderViewModel(
    private val bookId: String,
    private val repository: BookRepository,
    private val progressStore: ProgressStore,
    private val bookmarks: BookmarkStore,
    private val settings: ReaderSettingsStore,
    private val annotationStore: AnnotationStore,
    private val readingSession: ReadingSessionStore,
    /** Позиция из плеера озвучки; -1 — открывать по сохранённому прогрессу. */
    private val startChapter: Int = -1,
    private val startSegment: Int = -1,
) : ViewModel() {

    private val _state = MutableStateFlow(ReaderUiState(style = settings.toStyle()))
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            val book = repository.loadBook(bookId)
            if (book == null) {
                _state.update { it.copy(loading = false, error = "Книга не найдена") }
                return@launch
            }
            val items = buildItems(book)
            // Стихи собираем в отдельные строки; в читалке между ними нужен меньший отступ.
            // Стихи определяем по строкам только для PDF: у остальных форматов
            // абзацы уже размечены, и пресет задаёт пользователь.
            val verse = book.preset == ru.vtext.app.domain.model.TextPreset.POETRY ||
                (book.format == ru.vtext.app.domain.model.BookFormat.PDF &&
                    ru.vtext.app.domain.PoetryDetector.isPoetry(
                        book.chapters.take(3).joinToString("\n") { chapter ->
                            chapter.segments.joinToString("\n")
                        },
                    ))
            val (savedChapter, savedSegment) = progressStore.load(bookId)
            val savedOffset = progressStore.offset(bookId)
            // Переход из плеера озвучки важнее сохранённого прогресса.
            val chapter = if (startChapter >= 0) startChapter else savedChapter
            val segment = if (startChapter >= 0 && startSegment >= 0) startSegment else savedSegment
            // Смещение внутри абзаца применимо, только если открываем то же место.
            val offset = if (chapter == savedChapter && segment == savedSegment) savedOffset else 0
            val safeChapter = chapter.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
            val startIndex = items.indexOfFirst {
                it is ReaderItem.Paragraph &&
                    it.chapterIndex == safeChapter &&
                    it.segmentIndex == segment
            }.takeIf { it >= 0 } ?: chapterStartIndex(items, safeChapter)

            _state.value = ReaderUiState(
                loading = false,
                book = book,
                items = items,
                startIndex = startIndex,
                chapterIndex = safeChapter,
                segmentIndex = segment,
                charOffset = offset,
                style = settings.toStyle(),
                bookmarks = bookmarks.list(bookId),
                annotations = annotationStore.list(bookId),
                positionIndex = startIndex,
                verse = verse,
                hasPdfSource = book.format == ru.vtext.app.domain.model.BookFormat.PDF &&
                    (
                        book.sourceUri != null ||
                            java.io.File(repository.bookDir(bookId), "source.pdf").isFile
                        ),
                noText = book.format == ru.vtext.app.domain.model.BookFormat.PDF &&
                    ru.vtext.app.data.BookRepository.hasNoReadableText(book),
                notes = BookNotes.parse(book),
            )
            // Печатная книга открыта — мини-плеер теперь может предложить «Читать».
            updateReadingSession(safeChapter, segment)
        }
    }

    /** Обновляет «последнюю читаемую книгу» для мини-плеера. */
    private fun updateReadingSession(chapterIndex: Int, segmentIndex: Int) {
        val book = _state.value.book ?: return
        val chapter = book.chapters.getOrNull(chapterIndex) ?: return
        readingSession.remember(
            ReadingSession(
                bookId = bookId,
                chapterIndex = chapterIndex,
                segmentIndex = segmentIndex.coerceAtLeast(0),
                segmentCount = chapter.segments.size,
                title = book.title,
                chapterTitle = chapter.title,
                coverPath = book.coverPath,
            ),
        )
    }

    /** Вызывается при прокрутке: сохраняет позицию на текущем абзаце. */
    fun onPosition(item: ReaderItem?, index: Int) {
        val current = _state.value
        val resolved = when (item) {
            is ReaderItem.Paragraph -> item.chapterIndex to item.segmentIndex
            is ReaderItem.Header -> item.chapterIndex to 0
            is ReaderItem.Image -> item.chapterIndex to item.afterSegment.coerceAtLeast(0)
            null -> return
        }
        val samePlace = resolved.first == current.chapterIndex && resolved.second == current.segmentIndex
        if (samePlace && index == current.positionIndex) return
        if (!samePlace) {
            progressStore.save(
                bookId,
                resolved.first,
                resolved.second,
                bookPercent(current.book?.chapters.orEmpty(), resolved.first, resolved.second),
            )
        }
        _state.update {
            it.copy(
                chapterIndex = resolved.first,
                segmentIndex = resolved.second,
                positionIndex = index,
            )
        }
        updateReadingSession(resolved.first, resolved.second)
    }

    /** Примечание для текущей главы и метки ссылки. */
    fun noteFor(label: String): NoteRef? =
        _state.value.notes?.noteFor(_state.value.chapterIndex, label)

    fun itemIndexFor(chapterIndex: Int, segmentIndex: Int): Int {
        val items = _state.value.items
        val exact = items.indexOfFirst {
            it is ReaderItem.Paragraph && it.chapterIndex == chapterIndex && it.segmentIndex == segmentIndex
        }
        return if (exact >= 0) exact else chapterStartIndex(items, chapterIndex)
    }

    fun itemIndexForChapter(chapterIndex: Int): Int =
        chapterStartIndex(_state.value.items, chapterIndex)

    /** Явный переход (оглавление, закладка): фиксируем главу/абзац без опоры на прокрутку. */
    fun selectPosition(chapterIndex: Int, segmentIndex: Int, charOffset: Int = 0) {
        val index = itemIndexFor(chapterIndex, segmentIndex)
        progressStore.save(
            bookId,
            chapterIndex,
            segmentIndex,
            bookPercent(_state.value.book?.chapters.orEmpty(), chapterIndex, segmentIndex),
            charOffset,
        )
        _state.update {
            it.copy(
                chapterIndex = chapterIndex,
                segmentIndex = segmentIndex,
                charOffset = charOffset.coerceAtLeast(0),
                positionIndex = index,
            )
        }
        // Мини-плеер запоминает то же место, что и прогресс: иначе после
        // листания страниц «Читать» открывал старый фрагмент.
        updateReadingSession(chapterIndex, segmentIndex)
    }

    fun setStyle(style: ReaderStyle) {
        settings.save(style)
        _state.update { it.copy(style = style) }
    }

    /** Закладка на текущем видимом абзаце. */
    fun addBookmark(item: ReaderItem?) {
        val current = _state.value
        val text = when (item) {
            is ReaderItem.Paragraph -> item.text
            else -> current.book?.chapters?.getOrNull(current.chapterIndex)
                ?.segments?.getOrNull(current.segmentIndex)
        } ?: return
        val label = text.trim().replace(Regex("\\s+"), " ").take(80)
        if (current.bookmarks.any {
                it.chapterIndex == current.chapterIndex &&
                    it.segmentIndex == current.segmentIndex
            }
        ) {
            // На этой позиции закладка уже есть — дубль не создаём.
            return
        }
        val bookmark = Bookmark(
            id = UUID.randomUUID().toString(),
            chapterIndex = current.chapterIndex,
            segmentIndex = current.segmentIndex,
            label = label,
            createdAt = System.currentTimeMillis(),
        )
        val updated = bookmarks.add(bookId, bookmark)
        _state.update { it.copy(bookmarks = updated) }
    }

    fun removeBookmark(id: String) {
        val updated = bookmarks.remove(bookId, id)
        _state.update { it.copy(bookmarks = updated) }
    }

    /** Текст выделения: абзацы выделения через перевод строки, без лишних пробелов. */
    fun selectionText(selection: ReaderSelection): String {
        val parts = ArrayList<String>()
        _state.value.items.forEach { item ->
            if (item !is ReaderItem.Paragraph) return@forEach
            if (item.chapterIndex != selection.chapter) return@forEach
            if (item.segmentIndex < selection.start.segment ||
                item.segmentIndex > selection.end.segment
            ) {
                return@forEach
            }
            val from = if (item.segmentIndex == selection.start.segment) {
                selection.start.offset.coerceIn(0, item.text.length)
            } else {
                0
            }
            val to = if (item.segmentIndex == selection.end.segment) {
                selection.end.offset.coerceIn(0, item.text.length)
            } else {
                item.text.length
            }
            if (from < to) parts += item.text.substring(from, to)
        }
        return parts.joinToString("\n").trim()
    }

    /** «Цитата»: сохранённый фрагмент подсвечивается в тексте. */
    fun saveQuote(selection: ReaderSelection) {
        val text = selectionText(selection)
        if (text.isBlank()) return
        val annotation = Annotation(
            id = UUID.randomUUID().toString(),
            kind = AnnotationKind.QUOTE,
            chapterIndex = selection.chapter,
            startSegment = selection.start.segment,
            startOffset = selection.start.offset,
            endSegment = selection.end.segment,
            endOffset = selection.end.offset,
            text = text,
            createdAt = System.currentTimeMillis(),
        )
        _state.update { it.copy(annotations = annotationStore.add(bookId, annotation)) }
    }

    /** «Заметка»: подчёркнутый фрагмент плюс текст пользователя. */
    fun saveNote(selection: ReaderSelection, note: String) {
        val text = selectionText(selection)
        if (text.isBlank()) return
        val annotation = Annotation(
            id = UUID.randomUUID().toString(),
            kind = AnnotationKind.NOTE,
            chapterIndex = selection.chapter,
            startSegment = selection.start.segment,
            startOffset = selection.start.offset,
            endSegment = selection.end.segment,
            endOffset = selection.end.offset,
            text = text,
            note = note.trim(),
            createdAt = System.currentTimeMillis(),
        )
        _state.update { it.copy(annotations = annotationStore.add(bookId, annotation)) }
    }

    fun updateNote(id: String, note: String) {
        _state.update {
            it.copy(annotations = annotationStore.updateNote(bookId, id, note.trim()))
        }
    }

    fun removeAnnotation(id: String) {
        _state.update { it.copy(annotations = annotationStore.remove(bookId, id)) }
    }

    private suspend fun buildItems(book: Book): List<ReaderItem> {
        val assets = java.io.File(repository.bookDir(bookId), "epub-assets")
        // Главы независимы: собираем их параллельно, порядок сохраняем.
        return coroutineScope {
            book.chapters.mapIndexed { index, chapter ->
                async(Dispatchers.Default) { chapterItems(index, chapter, assets) }
            }.awaitAll().flatten()
        }
    }

    private fun chapterItems(
        chapterIndex: Int,
        chapter: ru.vtext.app.domain.model.Chapter,
        assets: java.io.File,
    ): List<ReaderItem> {
        val items = ArrayList<ReaderItem>()
        fun imageItem(image: ru.vtext.app.domain.model.ChapterImage) {
            val file = java.io.File(assets, image.file)
            if (file.isFile) {
                items += ReaderItem.Image(chapterIndex, image.afterSegment, file.absolutePath, image.alt)
            }
        }
        if (chapter.title.isNotBlank()) {
            items += ReaderItem.Header(chapterIndex, chapter.title)
        }
        chapter.images.filter { it.afterSegment < 0 }.forEach { imageItem(it) }
        chapter.segments.forEachIndexed { segmentIndex, segment ->
            val (text, noteSpans) = NoteMarkup.render(
                TextMarkup.strip(
                    NoteMarkup.prepare(segment) { SileroText.displayText(it) },
                ).trim(),
            )
            if (text.isNotEmpty()) {
                items += ReaderItem.Paragraph(chapterIndex, segmentIndex, text, noteSpans)
            }
            chapter.images.filter { it.afterSegment == segmentIndex }.forEach { imageItem(it) }
        }
        val last = chapter.segments.lastIndex
        chapter.images.filter { it.afterSegment > last }.forEach { imageItem(it) }
        return items
    }

    private fun chapterStartIndex(items: List<ReaderItem>, chapterIndex: Int): Int =
        items.indexOfFirst { it.chapterIndex == chapterIndex }.coerceAtLeast(0)

    companion object {
        fun factory(
            bookId: String,
            repository: BookRepository,
            progressStore: ProgressStore,
            bookmarks: BookmarkStore,
            settings: ReaderSettingsStore,
            annotationStore: AnnotationStore,
            readingSession: ReadingSessionStore,
            startChapter: Int = -1,
            startSegment: Int = -1,
        ) = viewModelFactory {
            initializer {
                ReaderViewModel(
                    bookId,
                    repository,
                    progressStore,
                    bookmarks,
                    settings,
                    annotationStore,
                    readingSession,
                    startChapter,
                    startSegment,
                )
            }
        }
    }
}
