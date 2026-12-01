package ru.vtext.app.ui.pdf

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import java.io.Closeable
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.vtext.app.data.Annotation
import ru.vtext.app.data.AnnotationKind
import ru.vtext.app.data.Bookmark
import ru.vtext.app.ui.reader.AnnotationsScreen
import ru.vtext.app.ui.reader.DialogWindowEffects
import ru.vtext.app.ui.reader.ReaderBookmarksSheet
import ru.vtext.app.R
import ru.vtext.app.ui.components.CircleArrowButton
import ru.vtext.app.VtextApp
import ru.vtext.app.ui.reader.ReaderThemeStyle
import ru.vtext.app.ui.reader.toStyle

/** Минимальный и максимальный зум просмотра оригинала PDF. */
private const val MIN_SCALE = 1f

private const val MAX_SCALE = 4f

/** Битмап рисуем не крупнее этого множителя: выше — только растягиваем, экономим память. */
private const val MAX_RENDER_SCALE = 2f

/** Рендер страниц PDF «как в файле» с кэшем битмапов. */
private class PdfPageRenderer(private val descriptor: ParcelFileDescriptor) : Closeable {

    private val renderer = PdfRenderer(descriptor)
    val pageCount: Int = renderer.pageCount
    private val aspects = HashMap<Int, Float>()

    private val cache = object : android.util.LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8 / 1024).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    /** Отношение ширины страницы к высоте — нужно для стабильной высоты до отрисовки. */
    @Synchronized
    fun aspect(index: Int): Float {
        aspects[index]?.let { return it }
        val ratio = runCatching {
            val page = renderer.openPage(index)
            try {
                page.width.toFloat() / page.height.toFloat()
            } finally {
                page.close()
            }
        }.getOrDefault(0.72f)
        aspects[index] = ratio
        return ratio
    }

    @Synchronized
    fun page(index: Int, widthPx: Int): Bitmap? {
        if (index !in 0 until pageCount || widthPx <= 0) return null
        val key = "$index@$widthPx"
        cache.get(key)?.let { return it }
        return runCatching {
            val page = renderer.openPage(index)
            try {
                val height = (page.height.toFloat() * widthPx / page.width)
                    .toInt()
                    .coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(widthPx, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(AndroidColor.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache.put(key, bitmap)
                bitmap
            } finally {
                page.close()
            }
        }.getOrNull()
    }

    override fun close() {
        cache.evictAll()
        runCatching { renderer.close() }
        runCatching { descriptor.close() }
    }

    companion object {
        /** Оригинал из локальной копии `source.pdf`. */
        fun fromFile(file: File): PdfPageRenderer =
            PdfPageRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))

        /**
         * Оригинал напрямую из файла пользователя (`content://`).
         * Провайдер должен отдавать seekable дескриптор — так работают
         * локальные файлы и кэш облачных провайдеров.
         */
        fun fromUri(context: android.content.Context, uri: android.net.Uri): PdfPageRenderer {
            val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
                ?: throw IllegalStateException("Не удалось открыть PDF")
            return runCatching { PdfPageRenderer(descriptor) }
                .onFailure { runCatching { descriptor.close() } }
                .getOrThrow()
        }
    }
}

/**
 * Оригинальный вид PDF: страницы рендерятся как в файле. Щипок двумя пальцами
 * меняет масштаб, кнопка «По ширине» фиксирует страницу по ширине экрана.
 * Переключатель «Текст» возвращает в читалку с извлечённым текстом.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    bookId: String,
    startPage: Int = -1,
    onBack: () -> Unit,
    onOpenText: (chapterIndex: Int, segmentIndex: Int) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val container = (context.applicationContext as VtextApp).container
    val book = remember(bookId) { container.repository.bookMeta(bookId) }
    val file = remember(bookId) {
        container.repository.bookDir(bookId)
            .listFiles()
            ?.firstOrNull { it.name.equals("source.pdf", ignoreCase = true) }
    }
    val sourceUri = remember(bookId) { book?.sourceUri }
    val renderer = remember(bookId, file?.absolutePath, sourceUri) {
        val local = file?.let { runCatching { PdfPageRenderer.fromFile(it) }.getOrNull() }
        local ?: sourceUri?.let { raw ->
            runCatching {
                PdfPageRenderer.fromUri(context, android.net.Uri.parse(raw))
            }.getOrNull()
        }
    }
    DisposableEffect(renderer) {
        onDispose { renderer?.close() }
    }

    val prefs = remember { context.getSharedPreferences("pdf_view", android.content.Context.MODE_PRIVATE) }
    val listState = rememberLazyListState()
    val horizontalScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var horizontalJob by remember { mutableStateOf<Job?>(null) }
    val currentPage = listState.firstVisibleItemIndex + 1

    // Масштаб общий для всех страниц и не сбрасывается при прокрутке.
    var scale by rememberSaveable(bookId) {
        mutableStateOf(prefs.getFloat("scale_$bookId", 1f))
    }
    // Фиксация: текущий масштаб и горизонтальный сдвиг остаются прежними,
    // пока не снять замок.
    var zoomLocked by rememberSaveable(bookId) {
        mutableStateOf(prefs.getBoolean("locked_$bookId", false))
    }
    val snackbar = remember { SnackbarHostState() }

    // Пометки к оригиналу: цитаты, заметки и закладки по страницам.
    val notesStore = container.pdfNotes
    var notes by remember(bookId) { mutableStateOf(notesStore.list(bookId)) }
    val pageTexts = remember(bookId) { mutableStateMapOf<Int, PdfPageText>() }
    var selection by remember(bookId) { mutableStateOf<PdfSelection?>(null) }
    var selectionAnchor by remember(bookId) { mutableStateOf<Int?>(null) }
    var noteDraft by remember { mutableStateOf<PdfSelection?>(null) }
    var noteText by remember { mutableStateOf("") }
    var showQuotes by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    fun startSelection(page: Int, word: Int) {
        val text = pageTexts[page] ?: return
        selectionAnchor = word
        selection = PdfSelection(page, word, word, text.textOf(word, word))
    }

    fun extendSelection(page: Int, word: Int) {
        val anchor = selectionAnchor ?: return
        val text = pageTexts[page] ?: return
        val from = minOf(anchor, word)
        val to = maxOf(anchor, word)
        selection = PdfSelection(page, from, to, text.textOf(from, to))
    }

    fun addNote(kind: PdfNoteKind, sel: PdfSelection, note: String = "") {
        notes = notesStore.add(
            bookId,
            PdfNote(
                id = UUID.randomUUID().toString(),
                kind = kind,
                page = sel.page,
                startWord = sel.from,
                endWord = sel.to,
                text = sel.text,
                note = note,
                createdAt = System.currentTimeMillis(),
            ),
        )
        selection = null
        selectionAnchor = null
    }

    // Цвета — как в читалке: тема из «Оформления текста» (бумага/сепия/ночь…).
    val readerStyle = remember(bookId) { container.readerSettings.toStyle() }
    DisposableEffect(readerStyle.followSystemBrightness, readerStyle.brightness) {
        val window = (context as? android.app.Activity)?.window
        val previous = window?.attributes?.screenBrightness
        if (window != null) {
            val attrs = window.attributes
            attrs.screenBrightness = if (readerStyle.followSystemBrightness) {
                android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                readerStyle.brightness
            }
            window.attributes = attrs
        }
        onDispose {
            if (window != null && previous != null) {
                val attrs = window.attributes
                attrs.screenBrightness = previous
                window.attributes = attrs
            }
        }
    }

    // Горизонтальный сдвиг восстанавливаем один раз после раскладки: до неё
    // максимальная прокрутка ещё нулевая.
    var restoreDone by remember { mutableStateOf(false) }
    LaunchedEffect(bookId) {
        val saved = prefs.getInt("hscroll_$bookId", 0)
        if (saved > 0) {
            // Ждём раскладку с ненулевой прокруткой, но не бесконечно: при масштабе
            // 100 % диапазона может не быть вовсе (например, остался старый сдвиг).
            withTimeoutOrNull(1500) {
                snapshotFlow { horizontalScroll.maxValue }.first { it > 0 }
                horizontalScroll.scrollTo(saved.coerceAtMost(horizontalScroll.maxValue))
            }
        }
        restoreDone = true
    }

    // Масштаб, замок и сдвиг переживают уход из просмотра. Пишем с задержкой,
    // чтобы не трогать настройки на каждом кадре щипка.
    LaunchedEffect(bookId) {
        snapshotFlow { Triple(scale, zoomLocked, horizontalScroll.value) }
            .collectLatest { (savedScale, savedLock, savedShift) ->
                if (!restoreDone) return@collectLatest
                delay(300)
                prefs.edit()
                    .putFloat("scale_$bookId", savedScale)
                    .putBoolean("locked_$bookId", savedLock)
                    .putInt("hscroll_$bookId", savedShift)
                    .apply()
            }
    }

    // Глава из читалки знает свою страницу — открываем оригинал ровно на ней.
    // Если страницы нет, возвращаемся туда, где листали в прошлый раз.
    LaunchedEffect(renderer, startPage) {
        val count = renderer?.pageCount ?: return@LaunchedEffect
        val target = when {
            startPage in 0 until count -> startPage
            else -> prefs.getInt(bookId, 0).coerceIn(0, (count - 1).coerceAtLeast(0))
        }
        if (target > 0) listState.scrollToItem(target)
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .collectLatest { index -> prefs.edit().putInt(bookId, index).apply() }
    }


    // Шапка и подвал прячутся тапом по странице; строка состояния
    // сворачивается тем же плавным движением через FLAG_FULLSCREEN
    // (WindowInsetsController.hide() гасит её мгновенно).
    var uiVisible by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(uiVisible) {
        val window = (context as? android.app.Activity)?.window ?: return@LaunchedEffect
        val params = android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN
        if (uiVisible) window.clearFlags(params) else window.addFlags(params)
    }
    DisposableEffect(Unit) {
        onDispose {
            (context as? android.app.Activity)?.window
                ?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }

    ReaderThemeStyle(readerStyle) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = {},
        ) { padding ->
            Box(Modifier.fillMaxSize()) {
                // Сверху отступ не оставляем: страница уходит под прозрачную
                // строку состояния и под шапку. При скрытии интерфейса она уже
                // занимает весь экран, поэтому пустой полосы не появляется.
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(bottom = padding.calculateBottomPadding()),
                ) {
                if (renderer == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.pdf_open_error),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val viewportPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val contentWidth = maxWidth * scale
            // Битмап крупнее двух ширин экрана не нужен: дальше он только растягивается.
            val renderWidthPx = (viewportPx * minOf(scale, MAX_RENDER_SCALE))
                .toInt()
                .coerceAtLeast(1)

            Box(
                Modifier
                    .fillMaxSize()
                    .horizontalScroll(horizontalScroll, enabled = !zoomLocked)
                    .pointerInput(renderer) {
                        detectTapGestures(
                            onTap = { uiVisible = !uiVisible },
                            onDoubleTap = doubleTap@{ offset ->
                                if (zoomLocked) return@doubleTap
                                val old = scale
                                val next = if (old > MIN_SCALE) MIN_SCALE else 2f
                                val factor = next / old
                                scale = next
                                listState.pinnedScroll(offset.y, factor)?.let { (index, offsetY) ->
                                    listState.requestScrollToItem(index, offsetY)
                                }
                                val contentX = horizontalScroll.value + offset.x
                                val targetX = if (next <= MIN_SCALE) {
                                    0
                                } else {
                                    (contentX * factor - offset.x).roundToInt().coerceAtLeast(0)
                                }
                                horizontalJob?.cancel()
                                horizontalJob = scope.launch { horizontalScroll.scrollTo(targetX) }
                            },
                        )
                    }
                    .pointerInput(renderer) {
                        awaitEachGesture {
                            // Слушаем в Initial-проходе и потребляем события с двумя
                            // пальцами: иначе прокрутка списка (дочерний узел) успевает
                            // сдвинуть страницу, пока идёт щипок.
                            awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial,
                            )
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size >= 2) {
                                    val zoom = if (zoomLocked) 1f else event.calculateZoom()
                                    if (zoom.isFinite() && zoom != 1f) {
                                        val old = scale
                                        val next = (scale * zoom)
                                            .coerceIn(MIN_SCALE, MAX_SCALE)
                                        if (next != old) {
                                            val focus = event.calculateCentroid()
                                            val factor = next / old
                                            scale = next
                                            listState.pinnedScroll(focus.y, factor)
                                                ?.let { (index, offsetY) ->
                                                    listState.requestScrollToItem(index, offsetY)
                                                }
                                            val contentX = horizontalScroll.value + focus.x
                                            val targetX = if (next <= MIN_SCALE) {
                                                0
                                            } else {
                                                (contentX * factor - focus.x)
                                                    .roundToInt()
                                                    .coerceAtLeast(0)
                                            }
                                            horizontalJob?.cancel()
                                            horizontalJob = scope.launch {
                                                horizontalScroll.scrollTo(targetX)
                                            }
                                        }
                                    }
                                    pressed.forEach { it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .width(contentWidth)
                        .fillMaxSize(),
                    // Сверху отступа нет: страница начинается от самого края
                    // экрана (при скрытом интерфейсе — без полосы над ней).
                    contentPadding = PaddingValues(top = 0.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(renderer.pageCount) { index ->
                        val text = pageTexts[index]
                        val pageNotes = notes.filter {
                            it.page == index && it.kind != PdfNoteKind.BOOKMARK
                        }
                        val quoteRects = if (text == null) {
                            emptyList()
                        } else {
                            pageNotes
                                .filter { it.kind == PdfNoteKind.QUOTE }
                                .flatMap { text.rectsOf(it.startWord, it.endWord) }
                        }
                        val noteRects = if (text == null) {
                            emptyList()
                        } else {
                            pageNotes
                                .filter { it.kind == PdfNoteKind.NOTE }
                                .flatMap { text.rectsOf(it.startWord, it.endWord) }
                        }
                        val selectionRects = if (text == null ||
                            selection?.page != index
                        ) {
                            emptyList()
                        } else {
                            selection?.let { text.rectsOf(it.from, it.to) }.orEmpty()
                        }
                        PdfPage(
                            renderer = renderer,
                            index = index,
                            widthPx = renderWidthPx,
                            file = file,
                            text = text,
                            quoteRects = quoteRects,
                            noteRects = noteRects,
                            selectionRects = selectionRects,
                            onText = { loaded -> loaded?.let { pageTexts[index] = it } },
                            onStart = { word -> startSelection(index, word) },
                            onExtend = { word -> extendSelection(index, word) },
                            onCancel = {
                                selection = null
                                selectionAnchor = null
                            },
                        )
                    }
                }
            }

            selection?.let { sel ->
                PdfSelectionActions(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp)
                        .padding(top = 12.dp, bottom = if (uiVisible) 120.dp else 12.dp),
                    onQuote = { addNote(PdfNoteKind.QUOTE, sel) },
                    onNote = {
                        noteText = ""
                        noteDraft = sel
                    },
                    onCopy = {
                        clipboard.setText(AnnotatedString(sel.text))
                        selection = null
                        selectionAnchor = null
                        scope.launch { snackbar.showSnackbar(context.getString(R.string.copied)) }
                    },
                    onShare = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, sel.text)
                        }
                        context.startActivity(
                            Intent.createChooser(
                                intent,
                                context.getString(R.string.annotations_share),
                            ),
                        )
                    },
                    onClose = {
                        selection = null
                        selectionAnchor = null
                    },
                )
            }
                    }
                }
            }

            // Шапка и подвал лежат поверх страниц: при скрытии страница
            // остаётся на месте, как в читалке.
            // Шапка и подвал уезжают за край экрана, а не исчезают мгновенно.
            AnimatedVisibility(
                visible = uiVisible,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = slideInVertically(
                    animationSpec = tween(220),
                    initialOffsetY = { -it },
                ),
                exit = slideOutVertically(
                    animationSpec = tween(220),
                    targetOffsetY = { -it },
                ),
            ) {
                Box(
                    Modifier
                        // Пустые места шапки не должны проваливаться в страницу.
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.pdf_original),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (renderer != null && scale > MIN_SCALE) {
                                Text(
                                    text = stringResource(
                                        R.string.pdf_zoom_percent,
                                        (scale * 100).roundToInt(),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                navigationIcon = {
                    CircleArrowButton(
                        onClick = onBack,
                        iconRes = R.drawable.ic_back_circle,
                        contentDescription = stringResource(R.string.back),
                    )
                },
                actions = {
                    IconButton(
                        onClick = {
                            zoomLocked = !zoomLocked
                            scope.launch {
                                snackbar.showSnackbar(
                                    context.getString(
                                        if (zoomLocked) {
                                            R.string.pdf_zoom_locked_hint
                                        } else {
                                            R.string.pdf_zoom_unlocked_hint
                                        },
                                    ),
                                )
                            }
                        },
                    ) {
                        Icon(
                            if (zoomLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            contentDescription = stringResource(
                                if (zoomLocked) R.string.pdf_zoom_unlock
                                else R.string.pdf_zoom_lock,
                            ),
                            tint = if (zoomLocked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
                }
            }

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .then(if (uiVisible) Modifier else Modifier.navigationBarsPadding()),
            ) {
                SnackbarHost(snackbar)
                val count = renderer?.pageCount ?: 0
                AnimatedVisibility(
                    visible = uiVisible && count > 1,
                    enter = slideInVertically(
                        animationSpec = tween(220),
                        initialOffsetY = { it },
                    ),
                    exit = slideOutVertically(
                        animationSpec = tween(220),
                        targetOffsetY = { it },
                    ),
                ) {
                    PdfFooter(
                        page = currentPage.coerceIn(1, count),
                        pageCount = count,
                        onSeek = { fraction ->
                            val index = ((count - 1) * fraction)
                                .roundToInt()
                                .coerceIn(0, count - 1)
                            scope.launch { listState.scrollToItem(index) }
                        },
                        onQuotes = { showQuotes = true },
                        onBookmarks = { showBookmarks = true },
                    )
                }
            }
        }
    }

        if (showQuotes) {
            val pdfAnnotations = notes
                .filter { it.kind != PdfNoteKind.BOOKMARK }
                .map { note ->
                    Annotation(
                        id = note.id,
                        kind = if (note.kind == PdfNoteKind.NOTE) {
                            AnnotationKind.NOTE
                        } else {
                            AnnotationKind.QUOTE
                        },
                        chapterIndex = -1,
                        startSegment = 0,
                        startOffset = 0,
                        endSegment = 0,
                        endOffset = 0,
                        text = note.text,
                        note = note.note,
                        createdAt = note.createdAt,
                        page = note.page,
                    )
                }
            // Тот же экран, что в читалке: в списке и пометки оригинала,
            // и пометки текста книги.
            Dialog(
                onDismissRequest = { showQuotes = false },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false,
                ),
            ) {
                DialogWindowEffects()
                AnnotationsScreen(
                    annotations = container.annotations.list(bookId) + pdfAnnotations,
                    initialTab = AnnotationKind.QUOTE,
                    percentOf = { annotation ->
                        val count = renderer?.pageCount ?: 0
                        if (annotation.page >= 0 && count > 0) {
                            ((annotation.page + 1) * 100 / count).coerceIn(0, 100)
                        } else {
                            // Пометка текста: доля по номеру главы, как в библиотеке.
                            val chapters = book?.chapterCount ?: 0
                            if (chapters > 0) {
                                ((annotation.chapterIndex + 1) * 100 / chapters)
                                    .coerceIn(0, 100)
                            } else {
                                -1
                            }
                        }
                    },
                    onBack = { showQuotes = false },
                    onOpen = { annotation ->
                        showQuotes = false
                        if (annotation.page >= 0) {
                            scope.launch {
                                listState.scrollToItem(annotation.page.coerceAtLeast(0))
                            }
                        } else {
                            onOpenText(annotation.chapterIndex, annotation.startSegment)
                        }
                    },
                    onDelete = { annotation ->
                        if (annotation.page >= 0) {
                            notes = notesStore.remove(bookId, annotation.id)
                        } else {
                            container.annotations.remove(bookId, annotation.id)
                        }
                    },
                )
            }
        }

        if (showBookmarks) {
            val pdfBookmarks = notes
                .filter { it.kind == PdfNoteKind.BOOKMARK }
                .map { note ->
                    Bookmark(
                        id = note.id,
                        chapterIndex = -1,
                        segmentIndex = 0,
                        label = note.text,
                        createdAt = note.createdAt,
                        page = note.page,
                    )
                }
            val pageIndex = listState.firstVisibleItemIndex
            val alreadyBookmarked = notes.any {
                it.kind == PdfNoteKind.BOOKMARK && it.page == pageIndex
            }
            // Та же шторка, что в читалке: закладки текста и страниц вместе.
            ReaderBookmarksSheet(
                bookmarks = container.bookmarks.list(bookId) + pdfBookmarks,
                alreadyBookmarked = alreadyBookmarked,
                onAdd = {
                    notes = notesStore.add(
                        bookId,
                        PdfNote(
                            id = UUID.randomUUID().toString(),
                            kind = PdfNoteKind.BOOKMARK,
                            page = pageIndex,
                            text = pageTexts[pageIndex]?.text?.take(80).orEmpty(),
                            createdAt = System.currentTimeMillis(),
                        ),
                    )
                },
                onOpen = { bookmark ->
                    showBookmarks = false
                    if (bookmark.chapterIndex >= 0) {
                        onOpenText(bookmark.chapterIndex, bookmark.segmentIndex)
                    } else if (bookmark.page >= 0) {
                        scope.launch {
                            listState.scrollToItem(bookmark.page.coerceAtLeast(0))
                        }
                    }
                },
                onDelete = { id ->
                    if (pdfBookmarks.any { it.id == id }) {
                        notes = notesStore.remove(bookId, id)
                    } else {
                        container.bookmarks.remove(bookId, id)
                    }
                },
                onDismiss = { showBookmarks = false },
            )
        }

        noteDraft?.let { draft ->
            AlertDialog(
                onDismissRequest = { noteDraft = null },
                title = { Text(stringResource(R.string.note_new_title)) },
                text = {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        placeholder = { Text(stringResource(R.string.note_hint)) },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val value = noteText.trim()
                            noteDraft = null
                            addNote(PdfNoteKind.NOTE, draft, value)
                        },
                    ) {
                        Text(stringResource(R.string.save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { noteDraft = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
    }
}

/**
 * Подвал оригинала PDF: полоса прокрутки с точкой-ползунком и счётчик
 * «N из M стр» под ней — как полоса и счётчик в читалке.
 */
@Composable
private fun PdfFooter(
    page: Int,
    pageCount: Int,
    onSeek: (Float) -> Unit,
    onQuotes: () -> Unit,
    onBookmarks: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    // Пока тянем — показываем долю пальца; когда страница обновится, снимаем.
    LaunchedEffect(page) {
        if (!scrubbing) scrubFraction = null
    }
    val fraction = scrubFraction
        ?: if (pageCount <= 1) 0f else (page - 1).toFloat() / (pageCount - 1)
    val shownPage = if (scrubFraction != null) {
        (fraction * (pageCount - 1)).roundToInt() + 1
    } else {
        page
    }
    val seek: (Float) -> Unit = { raw ->
        val value = raw.coerceIn(0f, 1f)
        scrubFraction = value
        onSeek(value)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.background)
            .navigationBarsPadding()
            // Тап по пустому месту подвала не должен уходить в страницу.
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        HorizontalDivider(color = colors.outlineVariant)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 14.dp)
                .height(24.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset -> seek(offset.x / size.width) }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            scrubbing = true
                            seek(offset.x / size.width)
                        },
                        onDragEnd = { scrubbing = false },
                        onDragCancel = { scrubbing = false },
                    ) { change, _ ->
                        change.consume()
                        seek(change.position.x / size.width)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // Как таймлайн главы в аудиоплеере: дорожка 3 dp и точка 14 dp.
                val trackWidth = 3.dp.toPx()
                val dotRadius = 7.dp.toPx()
                val centerY = size.height / 2f
                val startX = dotRadius
                val endX = size.width - dotRadius
                drawLine(
                    color = colors.outlineVariant,
                    start = Offset(startX, centerY),
                    end = Offset(endX, centerY),
                    strokeWidth = trackWidth,
                    cap = StrokeCap.Round,
                )
                val dotX = startX + (endX - startX) * fraction
                if (fraction > 0f) {
                    drawLine(
                        color = colors.primary,
                        start = Offset(startX, centerY),
                        end = Offset(dotX, centerY),
                        strokeWidth = trackWidth,
                        cap = StrokeCap.Round,
                    )
                }
                drawCircle(
                    color = colors.primary,
                    radius = dotRadius,
                    center = Offset(dotX, centerY),
                )
            }
        }
        Text(
            text = stringResource(R.string.pdf_page_short, shownPage, pageCount),
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 10.dp, bottom = 2.dp),
        )
        // Слева цитаты и заметки, справа закладки — как в подвале читалки.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onQuotes, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.FormatQuote,
                        contentDescription = stringResource(R.string.reader_annotations),
                        modifier = Modifier.size(24.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onBookmarks, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.BookmarkBorder,
                        contentDescription = stringResource(R.string.bookmarks),
                        modifier = Modifier.size(24.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfPage(
    renderer: PdfPageRenderer,
    index: Int,
    widthPx: Int,
    file: File?,
    text: PdfPageText?,
    quoteRects: List<RectF>,
    noteRects: List<RectF>,
    selectionRects: List<RectF>,
    onText: (PdfPageText?) -> Unit,
    onStart: (Int) -> Unit,
    onExtend: (Int) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    // Старый битмап держим, пока не готов новый: при зуме страница не прыгает.
    var bitmap by remember(index) { mutableStateOf<Bitmap?>(null) }
    val aspect by produceState(initialValue = 0.72f, index) {
        value = withContext(Dispatchers.IO) { renderer.aspect(index) }
    }
    LaunchedEffect(index, widthPx) {
        val next = withContext(Dispatchers.IO) { renderer.page(index, widthPx) }
        if (next != null) bitmap = next
    }
    // Текстовый слой нужен для выделения и восстановления подсветки.
    LaunchedEffect(index, file?.absolutePath) {
        if (file == null) return@LaunchedEffect
        onText(withContext(Dispatchers.IO) { PdfTextLayer.page(context, file, index) })
    }
    val primary = MaterialTheme.colorScheme.primary
    val markColor = ru.vtext.app.ui.reader.ReaderMarkColor
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .background(Color.White),
            )
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        }
        Canvas(Modifier.matchParentSize()) {
            fun rects(list: List<RectF>, color: Color, underline: Boolean) {
                list.forEach { rect ->
                    val left = rect.left * size.width
                    val top = rect.top * size.height
                    val right = rect.right * size.width
                    val bottom = rect.bottom * size.height
                    if (!underline) {
                        drawRect(
                            color = color,
                            topLeft = Offset(left, top),
                            size = androidx.compose.ui.geometry.Size(
                                (right - left).coerceAtLeast(0f),
                                (bottom - top).coerceAtLeast(0f),
                            ),
                        )
                    } else {
                        drawLine(
                            color = color,
                            start = Offset(left, bottom),
                            end = Offset(right, bottom),
                            strokeWidth = 2.dp.toPx(),
                        )
                    }
                }
            }
            // Цитаты и заметки — одним голубым цветом, как в читалке.
            rects(quoteRects, markColor, underline = false)
            rects(noteRects, markColor, underline = true)
            rects(selectionRects, primary.copy(alpha = 0.32f), underline = false)
        }
        if (text != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .pointerInput(index, text) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                text.wordAt(
                                    offset.x / size.width.coerceAtLeast(1),
                                    offset.y / size.height.coerceAtLeast(1),
                                )?.let(onStart)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                text.wordAt(
                                    change.position.x / size.width.coerceAtLeast(1),
                                    change.position.y / size.height.coerceAtLeast(1),
                                )?.let(onExtend)
                            },
                            onDragEnd = {},
                            onDragCancel = onCancel,
                        )
                    },
            )
        }
    }
}

/** Панель действий над выделенным фрагментом оригинала. */
@Composable
private fun PdfSelectionActions(
    onQuote: () -> Unit,
    onNote: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
    ) {
        androidx.compose.foundation.layout.Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            TextButton(onClick = onQuote) {
                Text(stringResource(R.string.quote_action))
            }
            TextButton(onClick = onNote) {
                Text(stringResource(R.string.note_action))
            }
            TextButton(onClick = onCopy) {
                Text(stringResource(R.string.annotations_copy))
            }
            TextButton(onClick = onShare) {
                Text(stringResource(R.string.annotations_share))
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cancel))
            }
        }
    }
}

/** Выделенный фрагмент текста одной страницы оригинала. */
private data class PdfSelection(
    val page: Int,
    val from: Int,
    val to: Int,
    val text: String,
)

/**
 * Куда прокрутить список, чтобы точка внутри страницы под пальцем осталась на месте
 * при изменении масштаба в [factor] раз. Возвращает индекс элемента и смещение.
 */
private fun LazyListState.pinnedScroll(focusY: Float, factor: Float): Pair<Int, Int>? {
    val info = layoutInfo.visibleItemsInfo
    if (info.isEmpty()) return null
    val item = info.firstOrNull { focusY >= it.offset && focusY < it.offset + it.size }
        ?: info.minByOrNull { kotlin.math.abs(it.offset + it.size / 2f - focusY) }
        ?: return null
    val local = (focusY - item.offset).coerceIn(0f, item.size.toFloat())
    return item.index to (local * factor - focusY).roundToInt()
}
