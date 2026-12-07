package ru.vtext.app.ui.reader

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import ru.vtext.app.domain.notes.NoteRef
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.mutableFloatStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import ru.vtext.app.data.ReaderOrientation
import ru.vtext.app.data.ReaderTapZones
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.Job
import kotlin.math.abs
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import ru.vtext.app.R
import ru.vtext.app.ui.components.CircleArrowButton
import ru.vtext.app.VtextApp
import ru.vtext.app.data.Bookmark
import ru.vtext.app.ui.library.OcrOfferDialog
import ru.vtext.app.data.ReaderSettingsStore
import android.view.WindowManager
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.drawscope.Stroke
import android.app.Activity
import android.content.ContextWrapper
import ru.vtext.app.data.Annotation
import ru.vtext.app.data.AnnotationKind

/**
 * Обычная читалка: прокрутка, темы, типографика, оглавление и закладки.
 * Позиция общая с TTS-плеером — «Слушать» продолжает с текущего абзаца.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    bookId: String,
    onBack: () -> Unit,
    onListen: (chapterIndex: Int, segmentIndex: Int) -> Unit,
    onOpenPdf: (page: Int) -> Unit,
    jumpTo: Pair<Int, Int>? = null,
    onJumpConsumed: () -> Unit = {},
    startChapter: Int = -1,
    startSegment: Int = -1,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as VtextApp).container
    val viewModel: ReaderViewModel = viewModel(
        key = bookId,
        factory = ReaderViewModel.factory(
            bookId = bookId,
            repository = container.repository,
            progressStore = container.progressStore,
            bookmarks = container.bookmarks,
            settings = container.readerSettings,
            annotationStore = container.annotations,
            readingSession = container.readingSession,
            startChapter = startChapter,
            startSegment = startSegment,
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ocr by container.ocrRunner.state.collectAsStateWithLifecycle()
    // Распознавание закончилось — перечитываем книгу, у неё появился текст.
    var ocrWasRunning by remember { mutableStateOf(false) }
    LaunchedEffect(ocr.running) {
        if (ocrWasRunning && !ocr.running && ocr.error == null) viewModel.load()
        ocrWasRunning = ocr.running
    }
    val style = state.style
    val colors = style.colors()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(ocr.error) {
        ocr.error?.let { snackbar.showSnackbar(it) }
    }

    var noteSheet by remember { mutableStateOf<NoteSheetState?>(null) }
    // Предложение скачать модель OCR, если пользователь нажал «Распознать скан».
    var ocrOffer by remember { mutableStateOf(false) }
    var ocrDownload by remember { mutableStateOf<Float?>(null) }
    var ocrError by remember { mutableStateOf<String?>(null) }
    var showToc by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    // Поиск по книге: полноэкранный слой поверх текста.
    var showSearch by remember { mutableStateOf(false) }
    // Выделение текста, лист «Цитаты и заметки» и редактор новой заметки.
    var selection by remember { mutableStateOf<ReaderSelection?>(null) }
    var showAnnotations by remember { mutableStateOf(false) }
    var annotationsTab by remember { mutableStateOf(AnnotationKind.QUOTE) }
    // Пометки оригинала PDF живут отдельно, но показываются в общих списках.
    var pdfNotes by remember(bookId) {
        mutableStateOf(container.pdfNotes.list(bookId))
    }
    var noteDraft by remember { mutableStateOf<NoteDraft?>(null) }
    val blockRegistry = remember { BlockRegistry() }
    val selectionAnchors = remember { SelectionAnchors() }
    var contentOrigin by remember { mutableStateOf(Offset.Zero) }
    var screenOrigin by remember { mutableStateOf(Offset.Zero) }
    val copiedMessage = stringResource(R.string.copied)
    var currentItem by remember { mutableStateOf<ReaderItem?>(null) }
    // Интерфейс читалки лежит поверх текста: тап по центру скрывает его.
    var uiVisible by rememberSaveable { mutableStateOf(true) }
    // Высота подвала: панель примечания всегда должна быть выше него.
    var footerHeightPx by remember { mutableStateOf(0) }
    // Высота шапки: свайп яркости работает только между шапкой и подвалом.
    var headerHeightPx by remember { mutableStateOf(0) }
    // Постраничный режим: страницы текущей главы и индекс видимой.
    val measurer = rememberTextMeasurer()
    var pages by remember { mutableStateOf<List<ReaderPage>>(emptyList()) }
    var pagesChapter by remember { mutableStateOf(-1) }
    var pageIndex by remember { mutableStateOf(0) }
    var wantLastPage by remember { mutableStateOf(false) }
    /** Страницы собраны от начала главы (а не от места чтения посередине). */
    var pagesFromStart by remember { mutableStateOf(true) }
    // Соседние страницы за границей главы: последняя у предыдущей и первая
    // у следующей. Их показываем при протяжке, иначе страница «въезжает» только
    // после отпускания пальца.
    var boundaryPrev by remember { mutableStateOf<ReaderPage?>(null) }
    var boundaryNext by remember { mutableStateOf<ReaderPage?>(null) }
    /** Пока новая глава не собрана, показываем уже готовую страницу с границы. */
    var holdPage by remember { mutableStateOf<ReaderPage?>(null) }
    // Якорь страницы: абзац и смещение в нём, чтобы при пересборке не терять место.
    var anchorChapter by remember { mutableStateOf(-1) }
    var anchorSegment by remember { mutableStateOf(-1) }
    var anchorOffset by remember { mutableStateOf(0) }
    // Ручная пересборка страниц (перемотка таймлайном).
    var pagingGeneration by remember { mutableStateOf(0) }
    var paginatedGeneration by remember { mutableStateOf(0) }
    // Переход к цитате/закладке: страницы строим от начала главы, а показываем
    // ту, на которой стоит цель.
    var jumpChapter by remember { mutableStateOf(-1) }
    var jumpSegment by remember { mutableStateOf(-1) }
    var jumpOffset by remember { mutableStateOf(0) }
    // Сдвиг страницы при пролистывании (пиксели) и текущая анимация доводки.
    var pageOffsetX by remember { mutableStateOf(0f) }
    var pageTurnJob by remember { mutableStateOf<Job?>(null) }

    // Системная «назад» сначала закрывает редактор заметки, список и выделение.
    BackHandler(enabled = noteDraft != null || showAnnotations || selection != null) {
        when {
            noteDraft != null -> noteDraft = null
            showAnnotations -> showAnnotations = false
            else -> selection = null
        }
    }

    DisposableEffect(style.followSystemBrightness, style.brightness) {
        val window = context.findActivity()?.window
        val previous = window?.attributes?.screenBrightness
        if (window != null) {
            val attrs = window.attributes
            attrs.screenBrightness = if (style.followSystemBrightness) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                style.brightness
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

    // Ориентация экрана чтения: как в системе / портрет / ландшафт.
    DisposableEffect(style.orientation) {
        val activity = context.findActivity()
        val previous = activity?.requestedOrientation
        if (activity != null) {
            activity.requestedOrientation = when (style.orientation) {
                ReaderOrientation.SYSTEM ->
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                ReaderOrientation.PORTRAIT ->
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                ReaderOrientation.LANDSCAPE ->
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
        }
        onDispose {
            if (activity != null && previous != null) {
                activity.requestedOrientation = previous
            }
        }
    }

    // Системная навигация: можно спрятать, чтобы полоса не отъедала текст.
    DisposableEffect(style.systemNavVisible) {
        val window = context.findActivity()?.window
        if (window != null) {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                if (style.systemNavVisible) {
                    show(WindowInsetsCompat.Type.navigationBars())
                } else {
                    hide(WindowInsetsCompat.Type.navigationBars())
                }
            }
        }
        onDispose {
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.navigationBars())
            }
        }
    }

    // Строка состояния сворачивается вместе с шапкой. Через
    // WindowInsetsController.hide() она исчезает мгновенно и контент прыгает,
    // а системный флаг FLAG_FULLSCREEN убирает её плавным движением — тем же,
    // что и панели. Флаг помечен устаревшим, но другого способа анимировать
    // системную строку нет (WindowInsetsAnimationController требует ручной
    // покадровой анимации и поддерживается не всеми прошивками).
    LaunchedEffect(uiVisible) {
        val window = context.findActivity()?.window ?: return@LaunchedEffect
        val params = android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN
        if (uiVisible) window.clearFlags(params) else window.addFlags(params)
    }
    DisposableEffect(Unit) {
        onDispose {
            context.findActivity()?.window
                ?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }

    // Кнопки громкости листают страницы, пока читалка на экране.
    DisposableEffect(style.volumeKeys) {
        container.readerPageTurnEnabled = style.volumeKeys
        onDispose { container.readerPageTurnEnabled = false }
    }

    // Статистика чтения: пока экран на переднем плане, копим время по 10 секунд.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            if (lifecycleOwner.lifecycle.currentState
                    .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
            ) {
                container.readingStats.addSeconds(10)
            }
        }
    }

    LaunchedEffect(state.items, state.startIndex) {
        if (style.scrollMode && state.items.isNotEmpty()) {
            listState.scrollToItem(state.startIndex)
        }
    }

    LaunchedEffect(listState, state.items, style.scrollMode) {
        // В постраничном режиме позицию задают страницы, а не прокрутка.
        if (!style.scrollMode) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .collectLatest { index ->
                delay(350)
                val item = state.items.getOrNull(index)
                currentItem = item
                viewModel.onPosition(item, index)
            }
    }

    // Возврат из постраничного режима — прокрутка к текущему абзацу.
    LaunchedEffect(style.scrollMode) {
        if (style.scrollMode && state.items.isNotEmpty()) {
            listState.scrollToItem(
                viewModel.itemIndexFor(state.chapterIndex, state.segmentIndex),
            )
        }
    }

    // Переход к месту в книге: лента прокручивается, страницы собираются от
    // начала главы и открываются на нужной странице.
    fun goToPlace(chapterIndex: Int, segmentIndex: Int, offset: Int) {
        viewModel.selectPosition(chapterIndex, segmentIndex)
        if (style.scrollMode) {
            scope.launch {
                listState.scrollToItem(viewModel.itemIndexFor(chapterIndex, segmentIndex))
            }
        } else {
            jumpChapter = chapterIndex
            jumpSegment = segmentIndex
            jumpOffset = offset
            anchorChapter = chapterIndex
            anchorSegment = 0
            anchorOffset = 0
            pagingGeneration += 1
        }
    }

    // Переход из списка пометок оригинала (экран PDF вернул нас сюда).
    LaunchedEffect(jumpTo, state.loading) {
        val target = jumpTo ?: return@LaunchedEffect
        if (!state.loading) {
            goToPlace(target.first, target.second, 0)
            onJumpConsumed()
        }
    }

    // Первая вёрстка: страницы собираем от начала главы и открываем ту, на которой
    // остановились. Если верстать от места чтения, счётчик страниц начинался бы
    // с «1 из N», а страница — с начала абзаца, в середине которого остановились.
    var initialJumpDone by remember { mutableStateOf(false) }
    LaunchedEffect(state.book?.id, state.loading, style.scrollMode) {
        if (initialJumpDone || state.loading || style.scrollMode) return@LaunchedEffect
        initialJumpDone = true
        jumpChapter = state.chapterIndex
        jumpSegment = state.segmentIndex
        jumpOffset = state.charOffset
        anchorChapter = state.chapterIndex
        anchorSegment = 0
        anchorOffset = 0
        pagingGeneration += 1
    }

    // Шторка оглавления — 3/4 высоты окна (минус ручка шторки, иначе она
    // получается выше): так её якоря «скрыто/раскрыто» далеко друг от друга и
    // анимация с протяжкой ведут себя стабильно.
    val readerView = LocalView.current
    val tocSheetHeight = with(LocalDensity.current) {
        (readerView.height * 0.75f).toDp() - 56.dp
    }.coerceAtLeast(240.dp)

    ReaderThemeStyle(style) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(colors.background)
                .onGloballyPositioned { screenOrigin = it.positionInRoot() },
        ) {
            val density = LocalDensity.current
            val layoutDirection = LocalLayoutDirection.current
            val insets = WindowInsets.safeDrawing.asPaddingValues()
            val contentTop = insets.calculateTopPadding() + 4.dp
            val contentBottom = insets.calculateBottomPadding() + PAGE_FOOTER_HEIGHT
            // Верхняя полоса при скрытом интерфейсе должна быть визуально такой же,
            // как подвал: сверху к ней добавляется строка состояния, снизу — панель
            // навигации. Считаем здесь, пока инсеты ещё не потреблены
            // windowInsetsPadding ниже по дереву. На 12 dp меньше подвала — так
            // верх не выглядит тяжелее низа.
            val hiddenTopBand = (PAGE_FOOTER_HEIGHT -
                12.dp +
                insets.calculateBottomPadding() -
                insets.calculateTopPadding()).coerceAtLeast(0.dp)
            val widthPx = constraints.maxWidth -
                with(density) { insets.calculateLeftPadding(layoutDirection).roundToPx() } -
                with(density) { insets.calculateRightPadding(layoutDirection).roundToPx() }
            val contentHeightPx = with(density) {
                (constraints.maxHeight - contentTop.roundToPx() - contentBottom.roundToPx())
                    .coerceAtLeast(1)
            }

            // Страницы главы пересобираются при смене главы, шрифта, размера
            // экрана и режима чтения; позиция остаётся на текущем абзаце.
            LaunchedEffect(
                state.chapterIndex,
                state.items.size,
                style.font,
                style.fontSizeSp,
                style.lineSpacing.multiplier,
                style.margins.dp,
                style.scrollMode,
                style.justify,
                state.verse,
                widthPx,
                contentHeightPx,
                pagingGeneration,
            ) {
                // Пока открыт редактор заметки, клавиатура меняет высоту окна
                // кадр за кадром — пересобирать главу на каждый кадр нельзя.
                if (noteDraft != null) return@LaunchedEffect
                if (style.scrollMode) {
                    pages = emptyList()
                    pagesChapter = -1
                    return@LaunchedEffect
                }
                // Пауза перед вёрсткой гасит серии быстрых изменений: ползунок
                // шрифта, анимация клавиатуры при входе в книгу и поворот.
                // Без неё глава пересобирается на каждом кадре анимации IME —
                // переход «поиск в библиотеке → книга» фризил.
                delay(PAGINATION_DEBOUNCE_MS)
                if (anchorChapter != state.chapterIndex) {
                    anchorChapter = state.chapterIndex
                    anchorSegment = state.segmentIndex
                    anchorOffset = state.charOffset
                }
                if (pagesChapter != state.chapterIndex) {
                    pages = emptyList()
                }
                paginatedGeneration = pagingGeneration
                // Страницы собираются от текущего места, поэтому верхняя строка
                // остаётся на месте при смене шрифта или повороте.
                val built = paginate(
                    items = state.items,
                    chapterIndex = state.chapterIndex,
                    style = style,
                    verse = state.verse,
                    measurer = measurer,
                    widthPx = widthPx,
                    heightPx = contentHeightPx,
                    density = density,
                    startSegment = anchorSegment,
                    startOffset = anchorOffset,
                )
                pages = built
                pagesChapter = state.chapterIndex
                pagesFromStart = anchorSegment <= 0
                holdPage = null
                // Недокрученная анимация не должна сдвигать новую страницу.
                pageOffsetX = 0f
                val jumpToTarget = jumpChapter == state.chapterIndex && jumpSegment >= 0
                pageIndex = when {
                    wantLastPage -> {
                        wantLastPage = false
                        built.lastIndex.coerceAtLeast(0)
                    }
                    // Цитата или закладка: страница строится от начала главы,
                    // показываем ту, где стоит цель (иначе она оказывалась
                    // первой строкой, а после листания назад — в середине).
                    jumpToTarget -> {
                        pageIndexFor(built, jumpSegment, jumpOffset).also { jumpSegment = -1 }
                    }
                    else -> 0
                }
                built.getOrNull(pageIndex)?.blocks?.firstOrNull()?.let { block ->
                    anchorChapter = block.chapterIndex
                    anchorSegment = block.segmentIndex ?: -1
                    anchorOffset = block.charOffset
                }
            }

            fun firstBlock(page: ReaderPage?): ReaderPageBlock? =
                page?.blocks?.firstOrNull { !it.isHeader && it.imagePath == null }
                    ?: page?.blocks?.firstOrNull { !it.isHeader }
                    ?: page?.blocks?.firstOrNull()

            fun applyPagePosition(page: ReaderPage?) {
                val block = firstBlock(page) ?: return
                anchorChapter = block.chapterIndex
                anchorSegment = block.segmentIndex ?: -1
                anchorOffset = block.charOffset
                currentItem = state.items.firstOrNull {
                    it is ReaderItem.Paragraph &&
                        it.chapterIndex == block.chapterIndex &&
                        it.segmentIndex == block.segmentIndex
                }
                viewModel.selectPosition(block.chapterIndex, block.segmentIndex ?: 0, block.charOffset)
            }

            fun commitNextPage() {
                if (pages.isEmpty()) return
                if (pageIndex < pages.lastIndex) {
                    pageIndex += 1
                    applyPagePosition(pages.getOrNull(pageIndex))
                } else if (state.chapterIndex < state.chapterCount - 1) {
                    holdPage = boundaryNext
                    pages = emptyList()
                    pageIndex = 0
                    anchorChapter = state.chapterIndex + 1
                    anchorSegment = 0
                    anchorOffset = 0
                    viewModel.selectPosition(state.chapterIndex + 1, 0)
                }
            }

            fun commitPrevPage() {
                if (pages.isEmpty()) return
                if (pageIndex > 0) {
                    pageIndex -= 1
                    applyPagePosition(pages.getOrNull(pageIndex))
                    return
                }
                // Страницы собраны от начала главы и мы на первой — значит
                // раньше текста нет, сразу к предыдущей главе.
                if (pageIndex == 0 && pagesFromStart && state.chapterIndex > 0) {
                    wantLastPage = true
                    holdPage = boundaryPrev
                    viewModel.selectPosition(state.chapterIndex - 1, 0)
                    return
                }
                // Список мог начинаться с текущего места — пересобираем главу
                // с начала и встаём на страницу перед текущей.
                val full = paginate(
                    items = state.items,
                    chapterIndex = state.chapterIndex,
                    style = style,
                    verse = state.verse,
                    measurer = measurer,
                    widthPx = widthPx,
                    heightPx = contentHeightPx,
                    density = density,
                )
                val anchorPage = pageIndexFor(full, anchorSegment, anchorOffset)
                // Заголовок главы в начале страницы не считается текстом:
                // сравниваем с первым абзацем страницы.
                val pageStart = full.getOrNull(anchorPage)?.blocks
                    ?.firstOrNull { it.segmentIndex != null && it.imagePath == null }
                val anchorAtPageStart = pageStart != null &&
                    (pageStart.segmentIndex ?: -1) == anchorSegment &&
                    pageStart.charOffset == anchorOffset
                if (anchorPage >= 0 && !anchorAtPageStart) {
                    // Текущая страница началась с середины полной страницы —
                    // показываем её с начала и запоминаем это место.
                    pages = full
                    pageIndex = anchorPage
                    applyPagePosition(full.getOrNull(pageIndex))
                    full.getOrNull(pageIndex)?.blocks?.firstOrNull()?.let { block ->
                        anchorChapter = block.chapterIndex
                        anchorSegment = block.segmentIndex ?: 0
                        anchorOffset = block.charOffset
                    }
                } else if (anchorPage > 0) {
                    pages = full
                    pageIndex = anchorPage - 1
                    applyPagePosition(full.getOrNull(pageIndex))
                } else if (state.chapterIndex > 0) {
                    pages = emptyList()
                    pageIndex = 0
                    anchorChapter = state.chapterIndex - 1
                    anchorSegment = 0
                    anchorOffset = 0
                    wantLastPage = true
                    viewModel.selectPosition(state.chapterIndex - 1, 0)
                }
            }

            /** Страница за краем: сначала из списка, затем — из соседней главы. */
            fun neighborPage(direction: Int): ReaderPage? =
                pages.getOrNull(pageIndex + direction)
                    ?: if (direction < 0) boundaryPrev else boundaryNext

            fun hasNeighbor(direction: Int): Boolean =
                neighborPage(direction) != null

            /** Листание тапом: страница уезжает целиком, затем меняется номер. */
            fun turnPage(direction: Int) {
                val width = widthPx.toFloat()
                if (!hasNeighbor(direction)) {
                    if (direction > 0) commitNextPage() else commitPrevPage()
                    return
                }
                pageTurnJob?.cancel()
                pageTurnJob = scope.launch {
                    animate(
                        initialValue = pageOffsetX,
                        targetValue = -direction * width,
                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                    ) { value, _ -> pageOffsetX = value }
                    if (direction > 0) commitNextPage() else commitPrevPage()
                    pageOffsetX = 0f
                }
            }

            // Кнопки громкости листают той же анимацией, что и тап по краю.
            LaunchedEffect(Unit) {
                container.readerPageTurn.collect { direction -> turnPage(direction) }
            }

            /** Отпускание пальца: доводим страницу или возвращаем на место. */
            fun settleTurn(offset: Float, rawDrag: Float, velocityX: Float, width: Float) {
                val direction = if (offset < 0f || (offset == 0f && velocityX < 0f)) 1 else -1
                // На границе главы соседней страницы нет: страница идёт с
                // сопротивлением, поэтому порог считаем по ходу пальца, иначе
                // перевернуть можно только свайпом во всю ширину экрана.
                val flip = if (hasNeighbor(direction)) {
                    abs(offset) > width * 0.16f || abs(velocityX) > width * 1.6f
                } else {
                    abs(rawDrag) > width * 0.07f || abs(velocityX) > width * 1.1f
                }
                pageTurnJob?.cancel()
                pageTurnJob = scope.launch {
                    if (flip && !hasNeighbor(direction)) {
                        pageOffsetX = 0f
                        if (direction > 0) commitNextPage() else commitPrevPage()
                        return@launch
                    }
                    val target = if (flip) -direction * width else 0f
                    animate(
                        initialValue = pageOffsetX,
                        targetValue = target,
                        animationSpec = tween(180, easing = FastOutSlowInEasing),
                    ) { value, _ -> pageOffsetX = value }
                    if (flip) {
                        if (direction > 0) commitNextPage() else commitPrevPage()
                        pageOffsetX = 0f
                    }
                }
            }

            // Первый абзац видимой страницы — по нему ставим закладку.
            LaunchedEffect(pages, pageIndex) {
                val page = pages.getOrNull(pageIndex) ?: return@LaunchedEffect
                val block = firstBlock(page) ?: return@LaunchedEffect
                currentItem = state.items.firstOrNull {
                    it is ReaderItem.Paragraph &&
                        it.chapterIndex == block.chapterIndex &&
                        it.segmentIndex == block.segmentIndex
                }
            }

            // Прогреваем картинки соседних страниц: иначе при листании они
            // декодируются в момент показа и страница «промелькивает».
            LaunchedEffect(pages, pageIndex) {
                listOf(pageIndex - 2, pageIndex - 1, pageIndex + 1, pageIndex + 2).forEach { index ->
                    pages.getOrNull(index)?.blocks?.forEach { block ->
                        block.imagePath?.let { preloadBitmap(it) }
                    }
                }
            }

            // Страницы за границей главы: последняя у предыдущей и первая
            // у следующей. Собираем заранее, чтобы при свайпе они въезжали так же,
            // как обычные соседние страницы.
            LaunchedEffect(
                state.chapterIndex,
                pageIndex,
                pages,
                pagesFromStart,
                style,
                widthPx,
                contentHeightPx,
            ) {
                if (style.scrollMode || pages.isEmpty()) {
                    boundaryPrev = null
                    boundaryNext = null
                    return@LaunchedEffect
                }
                val atStart = pageIndex == 0
                val atEnd = pageIndex == pages.lastIndex
                boundaryPrev = if (atStart && pagesFromStart && state.chapterIndex > 0) {
                    paginate(
                        items = state.items,
                        chapterIndex = state.chapterIndex - 1,
                        style = style,
                        verse = state.verse,
                        measurer = measurer,
                        widthPx = widthPx,
                        heightPx = contentHeightPx,
                        density = density,
                    ).lastOrNull()
                } else {
                    null
                }
                boundaryNext = if (atEnd && state.chapterIndex < state.chapterCount - 1) {
                    paginate(
                        items = state.items,
                        chapterIndex = state.chapterIndex + 1,
                        style = style,
                        verse = state.verse,
                        measurer = measurer,
                        widthPx = widthPx,
                        heightPx = contentHeightPx,
                        density = density,
                    ).firstOrNull()
                } else {
                    null
                }
                boundaryPrev?.blocks?.forEach { block ->
                    block.imagePath?.let { preloadBitmap(it) }
                }
                boundaryNext?.blocks?.forEach { block ->
                    block.imagePath?.let { preloadBitmap(it) }
                }
            }

            val onNote: (String) -> Unit = { label ->
                // Метка сноски страницы — «p10-1», в заголовке показываем номер.
                val display = if (label.contains('-')) label.substringAfterLast('-') else label
                noteSheet = NoteSheetState(display, viewModel.noteFor(label))
            }
            val percent = state.book?.let {
                ru.vtext.app.domain.bookPercent(
                    it.chapters,
                    state.chapterIndex,
                    state.segmentIndex,
                )
            } ?: 0
            val onSeek: (Float) -> Unit = { fraction ->
                val lastIndex = state.items.lastIndex
                if (lastIndex >= 0) {
                    val index = (lastIndex * fraction.coerceIn(0f, 1f))
                        .roundToInt()
                        .coerceIn(0, lastIndex)
                    val item = state.items.getOrNull(index)
                    if (item != null) {
                        currentItem = item
                        val chapter = item.chapterIndex
                        val segment = (item as? ReaderItem.Paragraph)?.segmentIndex ?: 0
                        viewModel.selectPosition(chapter, segment)
                        if (style.scrollMode) {
                            scope.launch { listState.scrollToItem(index) }
                        } else {
                            anchorChapter = chapter
                            anchorSegment = segment
                            anchorOffset = 0
                            pagingGeneration += 1
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .pointerInput(style, widthPx, contentHeightPx, uiVisible) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (style.scrollMode) {
                                val up = waitForUpOrCancellation()
                                if (up != null) {
                                    val width = size.width.toFloat()
                                    val x = up.position.x
                                    if (uiVisible) {
                                        if (x in width * 0.3f..width * 0.7f) uiVisible = false
                                    } else {
                                        uiVisible = true
                                    }
                                }
                                return@awaitEachGesture
                            }

                            // Постранично: страница едет за пальцем.
                            var dragging = false
                            var dragBase = 0f
                            var dragX = 0f
                            var upX = down.position.x
                            val slop = viewConfiguration.touchSlop
                            val tracker = VelocityTracker()
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                // Жест уже поглощён: выделение текста или ссылка.
                                if (change.isConsumed) {
                                    if (dragging) pageOffsetX = 0f
                                    return@awaitEachGesture
                                }
                                tracker.addPosition(change.uptimeMillis, change.position)
                                if (!change.pressed) {
                                    // Ссылку примечания уже обработали ниже: не
                                    // листаем страницу и не прячем интерфейс.
                                    if (change.isConsumed) return@awaitEachGesture
                                    upX = change.position.x
                                    break
                                }
                                if (!dragging) {
                                    val dx = change.position.x - down.position.x
                                    val dy = change.position.y - down.position.y
                                    if (abs(dx) > slop || abs(dy) > slop) {
                                        dragging = true
                                        dragBase = pageOffsetX
                                        pageTurnJob?.cancel()
                                    }
                                }
                                if (dragging) {
                                    dragX += change.positionChange().x
                                    val direction = if (dragX < 0) 1 else -1
                                    // За краем главы страница идёт с сопротивлением,
                                    // но переворот считается по ходу пальца.
                                    val value = if (hasNeighbor(direction)) dragX else dragX * 0.55f
                                    pageOffsetX = dragBase + value
                                    change.consume()
                                }
                            }
                            if (!dragging) {
                                val width = size.width.toFloat()
                                // Зоны из настроек: какие края листают и не поменяны ли они.
                                val leftIsNext = style.invertZones
                                val leftZone = when (style.tapZones) {
                                    ReaderTapZones.BOTH, ReaderTapZones.LEFT_ONLY -> true
                                    ReaderTapZones.RIGHT_ONLY -> false
                                }
                                val rightZone = when (style.tapZones) {
                                    ReaderTapZones.BOTH, ReaderTapZones.RIGHT_ONLY -> true
                                    ReaderTapZones.LEFT_ONLY -> false
                                }
                                when {
                                    upX < width * 0.3f -> {
                                        if (leftZone) turnPage(if (leftIsNext) 1 else -1)
                                    }
                                    upX > width * 0.7f -> {
                                        if (rightZone) turnPage(if (leftIsNext) -1 else 1)
                                    }
                                    else -> uiVisible = !uiVisible
                                }
                            } else {
                                settleTurn(
                                    offset = pageOffsetX,
                                    rawDrag = dragX,
                                    velocityX = tracker.calculateVelocity().x,
                                    width = size.width.toFloat(),
                                )
                            }
                        }
                    },
            ) {
                // Выделение текста живёт на этом слое: долгое нажатие и протяжка.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { contentOrigin = it.positionInRoot() }
                        .textSelectionGestures(
                            registry = blockRegistry,
                            origin = { contentOrigin },
                            selection = { selection },
                            onSelect = { selection = it },
                            onHold = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                        ),
                ) {
                when {
                    state.loading -> Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = stringResource(R.string.reader_parsing),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted,
                            )
                        }
                    }
                    state.error != null || state.book == null -> Text(
                        text = state.error ?: stringResource(R.string.book_not_found),
                        modifier = Modifier.padding(24.dp),
                        color = colors.muted,
                    )
                    // Текста нет: страницу не рисуем, по центру — сообщение.
                    state.noText -> Box(Modifier.fillMaxSize())
                    style.scrollMode -> Box(
                        Modifier
                            .fillMaxSize()
                            .padding(
                                // Полосы уменьшают сам вьюпорт: contentPadding у списка
                                // резервирует место только до/после текста, а при
                                // прокрутке строки шли бы под счётчиком.
                                // Верхнюю полосу считаем так, чтобы её видимая высота
                                // совпадала с подвалом: сверху и снизу разные инсеты.
                                top = if (uiVisible) 0.dp else hiddenTopBand,
                                bottom = PAGE_FOOTER_HEIGHT,
                            ),
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 4.dp),
                        ) {
                        itemsIndexed(
                            items = state.items,
                            key = { _, item -> itemKey(item) },
                        ) { _, item ->
                            when (item) {
                                is ReaderItem.Header -> ReaderHeader(item.title, style)
                                is ReaderItem.Paragraph -> ReaderParagraph(
                                    text = item.text,
                                    notes = item.notes,
                                    style = style,
                                    verse = state.verse,
                                    onNote = onNote,
                                    chapterIndex = item.chapterIndex,
                                    segmentIndex = item.segmentIndex,
                                    annotations = state.annotations,
                                    selection = selection,
                                    registry = blockRegistry,
                                    anchors = selectionAnchors,
                                )
                                is ReaderItem.Image -> ReaderImageItem(item, style)
                            }
                        }
                        }
                    }
                    else -> {
                        val current = pages.getOrNull(pageIndex) ?: holdPage
                        if (current != null) {
                            val pageWidth = widthPx.toFloat()
                            Box(Modifier.fillMaxSize()) {
                                // Соседние страницы собираем заранее: раскладка и
                                // картинки готовы до начала листания, поэтому при
                                // протяжке страница не «промаргивает». За границей
                                // главы берём готовую страницу соседней главы.
                                neighborPage(-1)?.let { prev ->
                                    PageLayer(
                                        page = prev,
                                        style = style,
                                        offsetX = { -pageWidth + pageOffsetX },
                                        onNote = onNote,
                                        annotations = state.annotations,
                                        selection = selection,
                                        registry = blockRegistry,
                                        anchors = selectionAnchors,
                                        register = false,
                                    )
                                }
                                neighborPage(1)?.let { next ->
                                    PageLayer(
                                        page = next,
                                        style = style,
                                        offsetX = { pageWidth + pageOffsetX },
                                        onNote = onNote,
                                        annotations = state.annotations,
                                        selection = selection,
                                        registry = blockRegistry,
                                        anchors = selectionAnchors,
                                        register = false,
                                    )
                                }
                                PageLayer(
                                    page = current,
                                    style = style,
                                    offsetX = { pageOffsetX },
                                    onNote = onNote,
                                    annotations = state.annotations,
                                    selection = selection,
                                    registry = blockRegistry,
                                    anchors = selectionAnchors,
                                )
                            }
                        }
                    }
                }
                }
            }

            // PDF без читаемого текста: сообщение по центру страницы.
            if (!state.loading && state.noText) {
                Text(
                    text = stringResource(R.string.reader_no_text),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.muted,
                    textAlign = TextAlign.Center,
                )
            }

            // Процент книги под текстом: виден, когда панели скрыты.
            // Стоит по центру нижнего поля — одинаково от текста и от края.
            if (!uiVisible && !state.loading && state.book != null && !state.noText) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(PAGE_FOOTER_HEIGHT),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.reader_percent_short, percent),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.muted,
                    )
                }
            }

            // Ручки выделения и кнопки «Цитата» / «Заметка».
            selection?.let { current ->
                ReaderSelectionOverlay(
                    selection = current,
                    registry = blockRegistry,
                    screenOrigin = screenOrigin,
                    screenWidth = constraints.maxWidth,
                    onExtendStart = { point ->
                        val block = blockRegistry.at(point, current.chapter)
                        if (block != null) {
                            val pos = TextPos(
                                block.segment,
                                block.charOffset + block.offsetAt(point),
                            )
                            selection = orderedSelection(current.chapter, pos, current.end)
                        }
                    },
                    onExtendEnd = { point ->
                        val block = blockRegistry.at(point, current.chapter)
                        if (block != null) {
                            val pos = TextPos(
                                block.segment,
                                block.charOffset + block.offsetAt(point),
                            )
                            selection = orderedSelection(current.chapter, current.start, pos)
                        }
                    },
                    onQuote = {
                        viewModel.saveQuote(current)
                        selection = null
                    },
                    onNote = {
                        noteDraft = NoteDraft(current, viewModel.selectionText(current))
                        selection = null
                    },
                    onShare = {
                        val text = viewModel.selectionText(current)
                        if (text.isNotBlank()) sharePlainText(context, text)
                    },
                    onCopy = {
                        val text = viewModel.selectionText(current)
                        if (text.isNotBlank()) {
                            copyPlainText(context, text)
                            scope.launch { snackbar.showSnackbar(copiedMessage) }
                        }
                    },
                )
            }

            // Шапка и подвал не исчезают, а уезжают за край экрана: видно,
            // что интерфейс свернулся, а не пропал.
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
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.background)
                        // Пустое место шапки не должно скрывать интерфейс.
                        .pointerInput(Unit) { detectTapGestures { } }
                        .onSizeChanged { headerHeightPx = it.height },
                ) {
                    TopAppBar(
                        title = {
                            Text(
                                text = state.book?.title.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = {
                            CircleArrowButton(
                                onClick = onBack,
                                iconRes = R.drawable.ic_collapse_circle,
                                contentDescription = stringResource(R.string.collapse),
                            )
                        },
                        actions = {
                            if (state.items.isNotEmpty()) {
                                IconButton(onClick = { showSearch = true }) {
                                    Icon(
                                        Icons.Filled.Search,
                                        contentDescription = stringResource(R.string.reader_search),
                                    )
                                }
                            }
                            if (state.book?.format == ru.vtext.app.domain.model.BookFormat.PDF &&
                                state.hasPdfSource
                            ) {
                                IconButton(onClick = {
                                    val page = state.book?.chapters
                                        ?.getOrNull(state.chapterIndex)?.page ?: -1
                                    onOpenPdf(page)
                                }) {
                                    Icon(
                                        Icons.Filled.PictureAsPdf,
                                        contentDescription = stringResource(R.string.pdf_original),
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = colors.background,
                            titleContentColor = colors.text,
                            actionIconContentColor = colors.muted,
                            navigationIconContentColor = colors.muted,
                        ),
                    )
                    // Каёмка снизу — как у подвала.
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            AnimatedVisibility(
                visible = uiVisible,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(
                    animationSpec = tween(220),
                    initialOffsetY = { it },
                ),
                exit = slideOutVertically(
                    animationSpec = tween(220),
                    targetOffsetY = { it },
                ),
            ) {
                ReaderFooter(
                    chapterTitle = state.chapterTitle,
                    percent = percent,
                    pageLabel = if (style.pageNumbers && !style.scrollMode && pages.isNotEmpty()) {
                        stringResource(R.string.reader_page_of, pageIndex + 1, pages.size)
                    } else {
                        null
                    },
                    pagesLeft = if (!style.scrollMode && pages.isNotEmpty()) {
                        pages.lastIndex - pageIndex
                    } else {
                        null
                    },
                    noText = state.noText && state.hasPdfSource,
                    onSeek = onSeek,
                    onToc = { showToc = true },
                    onAppearance = { showSettings = true },
                    onBookmarks = {
                        pdfNotes = container.pdfNotes.list(bookId)
                        showBookmarks = true
                    },
                    onAnnotations = {
                        pdfNotes = container.pdfNotes.list(bookId)
                        annotationsTab = AnnotationKind.QUOTE
                        showAnnotations = true
                    },
                    onListen = { onListen(state.chapterIndex, state.segmentIndex) },
                    onOpenPdf = {
                        val page = state.book?.chapters
                            ?.getOrNull(state.chapterIndex)?.page ?: -1
                        onOpenPdf(page)
                    },
                    onOcr = if (state.book != null) {
                        {
                            val book = state.book
                            if (book != null && container.ocrModels.isInstalled) {
                                container.ocrRunner.start(book)
                            } else {
                                ocrOffer = true
                            }
                        }
                    } else {
                        null
                    },
                    ocrProgress = if (ocr.running && ocr.bookId == bookId) ocr.progress else null,
                    onOcrCancel = { container.ocrRunner.cancel() },
                    modifier = Modifier
                        .onSizeChanged { footerHeightPx = it.height },
                )
            }

            // Яркость свайпом по левому краю — только когда она не системная.
            // Полоса живёт между шапкой и подвалом: тогда полного хода хватает
            // на весь диапазон 0…100 %, и панели её не перекрывают.
            val brightnessProgress = remember { mutableStateOf<Float?>(null) }
            if (style.brightnessGesture && !style.followSystemBrightness) {
                val edgeTop = if (uiVisible) {
                    with(density) { headerHeightPx.toDp() }
                } else {
                    0.dp
                }
                val edgeBottom = if (uiVisible) {
                    with(density) { footerHeightPx.toDp() }
                } else {
                    0.dp
                }
                BrightnessEdge(
                    brightness = style.brightness,
                    onChange = { value -> viewModel.setStyle(style.copy(brightness = value)) },
                    progress = brightnessProgress,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .padding(top = edgeTop, bottom = edgeBottom),
                )
                BrightnessIndicator(
                    progress = brightnessProgress,
                    textColor = colors.text,
                    plateColor = colors.background,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            // Панель примечания — от низа экрана, поверх подвала.
            noteSheet?.let { sheet ->
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.3f))
                            .pointerInput(Unit) {
                                detectTapGestures { noteSheet = null }
                            },
                    )
                    NotePanel(
                        state = sheet,
                        onDismiss = { noteSheet = null },
                        // Всегда выше подвала, иначе у короткой сноски он торчит сверху.
                        minHeight = with(LocalDensity.current) { footerHeightPx.toDp() } + 8.dp,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }

            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }

        if (showToc && state.book != null) {
            ReaderTocSheet(
                chapters = state.book!!.chapters.map { it.title to it.depth },
                current = state.chapterIndex,
                sheetHeight = tocSheetHeight,
                onSelect = { index ->
                    showToc = false
                    viewModel.selectPosition(index, 0)
                    scope.launch {
                        listState.animateScrollToItem(viewModel.itemIndexForChapter(index))
                    }
                },
                onDismiss = { showToc = false },
            )
        }

        if (ocrOffer) {
        OcrOfferDialog(
            pages = 0,
            modelsReady = container.ocrModels.isInstalled,
            progress = ocrDownload,
            error = ocrError,
            onAccept = {
                val book = state.book
                if (book != null) {
                    scope.launch {
                        try {
                            if (!container.ocrModels.isInstalled) {
                                ocrDownload = 0f
                                container.ocrModels.download { percent ->
                                    ocrDownload = percent
                                }
                            }
                            ocrOffer = false
                            ocrDownload = null
                            container.ocrRunner.start(book)
                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                            throw cancel
                        } catch (error: Throwable) {
                            ocrDownload = null
                            ocrError = error.message ?: "не удалось скачать модель"
                        }
                    }
                }
            },
            onDismiss = {
                ocrOffer = false
                ocrDownload = null
                ocrError = null
            },
        )
    }

    if (showBookmarks) {
            val bookmarkSegment = (currentItem as? ReaderItem.Paragraph)?.segmentIndex
                ?: state.segmentIndex
            val alreadyBookmarked = state.bookmarks.any {
                it.chapterIndex == state.chapterIndex && it.segmentIndex == bookmarkSegment
            }
            // Закладки оригинала PDF показываем в общем списке.
            val pdfBookmarks = pdfNotes
                .filter { it.kind == ru.vtext.app.ui.pdf.PdfNoteKind.BOOKMARK }
                .map { note ->
                    Bookmark(
                        id = note.id,
                        chapterIndex = -1,
                        segmentIndex = 0,
                        label = stringResource(R.string.pdf_page_number, note.page + 1),
                        createdAt = note.createdAt,
                        page = note.page,
                    )
                }
            ReaderBookmarksSheet(
                bookmarks = state.bookmarks + pdfBookmarks,
                alreadyBookmarked = alreadyBookmarked,
                onAdd = { viewModel.addBookmark(currentItem) },
                onOpen = { bookmark ->
                    showBookmarks = false
                    if (bookmark.page >= 0) {
                        onOpenPdf(bookmark.page)
                    } else {
                        goToPlace(bookmark.chapterIndex, bookmark.segmentIndex, 0)
                    }
                },
                onDelete = { id ->
                    val pdfMark = pdfBookmarks.firstOrNull { it.id == id }
                    if (pdfMark != null) {
                        pdfNotes = container.pdfNotes.remove(bookId, id)
                    } else {
                        viewModel.removeBookmark(id)
                    }
                },
                onDismiss = { showBookmarks = false },
            )
        }

        if (showSettings) {
            ReaderSettingsSheet(
                style = style,
                onChange = viewModel::setStyle,
                onAdvanced = {
                    showSettings = false
                    showAdvanced = true
                },
                onDismiss = { showSettings = false },
            )
        }

        if (showAdvanced) {
            ReaderAdvancedSheet(
                style = style,
                onChange = viewModel::setStyle,
                onDismiss = { showAdvanced = false },
            )
        }

        if (showSearch) {
            // Поиск — в отдельном окне, как редактор заметки: клавиатура меняет
            // высоту только диалога, поэтому страницы читалки не пересобираются
            // на каждый кадр анимации IME (иначе всё фризит).
            Dialog(
                onDismissRequest = { showSearch = false },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false,
                ),
            ) {
                DialogWindowEffects()
                ReaderSearchOverlay(
                    items = state.items,
                    chapters = state.book?.chapters?.map { it.title }.orEmpty(),
                    colors = colors,
                    onClose = { showSearch = false },
                    onOpen = { hit ->
                        showSearch = false
                        // Найденная строка стоит первой на странице — прячем панели,
                        // чтобы шапка её не закрывала.
                        uiVisible = false
                        goToPlace(hit.chapterIndex, hit.segmentIndex, 0)
                    },
                )
            }
        }

        if (showAnnotations) {
            val pdfAnnotations = pdfNotes
                .filter { it.kind != ru.vtext.app.ui.pdf.PdfNoteKind.BOOKMARK }
                .map { note ->
                    Annotation(
                        id = note.id,
                        kind = if (note.kind == ru.vtext.app.ui.pdf.PdfNoteKind.NOTE) {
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
            // Блокнот — в отдельном окне: в нём есть поиск, а клавиатура
            // не должна менять высоту окна читалки (иначе страницы
            // пересобираются на каждом кадре анимации IME и всё фризит).
            Dialog(
                onDismissRequest = { showAnnotations = false },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false,
                ),
            ) {
                DialogWindowEffects()
                AnnotationsScreen(
                    annotations = state.annotations + pdfAnnotations,
                    initialTab = annotationsTab,
                    percentOf = { annotation ->
                        when {
                            // Пометка оригинала: доля по странице — как в просмотрщике PDF.
                            annotation.page >= 0 -> {
                                val pages = state.book?.chapters
                                    ?.maxOfOrNull { it.page }
                                    ?.plus(1) ?: 0
                                if (pages > 0) {
                                    ((annotation.page + 1) * 100 / pages).coerceIn(0, 100)
                                } else {
                                    -1
                                }
                            }
                            state.items.isEmpty() -> -1
                            else -> {
                                val index = viewModel.itemIndexFor(
                                    annotation.chapterIndex,
                                    annotation.startSegment,
                                )
                                (index * 100 / state.items.size).coerceIn(0, 100)
                            }
                        }
                    },
                    onBack = { showAnnotations = false },
                    onOpen = { annotation ->
                        showAnnotations = false
                        if (annotation.page >= 0) {
                            onOpenPdf(annotation.page)
                        } else {
                            goToPlace(
                                annotation.chapterIndex,
                                annotation.startSegment,
                                annotation.startOffset,
                            )
                        }
                    },
                    onDelete = { annotation ->
                        if (annotation.page >= 0) {
                            pdfNotes = container.pdfNotes.remove(bookId, annotation.id)
                        } else {
                            viewModel.removeAnnotation(annotation.id)
                        }
                    },
                )
            }
        }

        noteDraft?.let { draft ->
            // Редактор — в отдельном окне: клавиатура меняет высоту только его,
            // читалка под ним не пересобирается.
            Dialog(
                onDismissRequest = { noteDraft = null },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false,
                ),
            ) {
                DialogWindowEffects()
                NoteEditorScreen(
                    quoted = draft.quoted,
                    text = draft.text,
                    onTextChange = { value -> noteDraft = draft.copy(text = value) },
                    onCancel = { noteDraft = null },
                    onSave = {
                        noteDraft = null
                        viewModel.saveNote(draft.selection, draft.text)
                    },
                )
            }
        }
    }
}

/** Новая заметка: выделенный текст и поле ввода. */
private data class NoteDraft(
    val selection: ReaderSelection,
    val quoted: String,
    val text: String = "",
)

private fun headerTextStyle(style: ReaderStyle): TextStyle = TextStyle(
    fontFamily = style.font.family,
    fontWeight = FontWeight.SemiBold,
    fontSize = (style.fontSizeSp * 1.3f).sp,
    lineHeight = (style.fontSizeSp * 1.3f * 1.3f).sp,
)

private fun bodyTextStyle(style: ReaderStyle): TextStyle = TextStyle(
    fontFamily = style.font.family,
    fontSize = style.fontSizeSp.sp,
    lineHeight = (style.fontSizeSp * style.lineSpacing.multiplier).sp,
)

/** Кусок текста на странице: заголовок или абзац (возможно, обрезанный). */
private data class ReaderPageBlock(
    val text: String,
    val isHeader: Boolean,
    val chapterIndex: Int,
    val segmentIndex: Int?,
    /** Блок начинает элемент книги — по нему восстанавливаем позицию. */
    val startsItem: Boolean,
    val topDp: Dp,
    val bottomDp: Dp,
    /** Смещение куска внутри исходного абзаца. */
    val charOffset: Int = 0,
    /** Картинка: путь к файлу, если блок — изображение. */
    val imagePath: String? = null,
    /** Высота картинки в пикселях (для вёрстки страницы). */
    val imageHeight: Int = 0,
    /** Ссылки на примечания внутри текста блока. */
    val notes: List<NoteSpan> = emptyList(),
)

private data class ReaderPage(val blocks: List<ReaderPageBlock>)

/** Страница, на которой находится позиция (абзац + смещение). */
private fun pageIndexFor(pages: List<ReaderPage>, segment: Int, offset: Int): Int {
    // Ищем блок, в который попадает смещение: у блока свой charOffset внутри
    // абзаца, поэтому длинный абзац, разрезанный границей страницы, не уводит
    // на следующую страницу.
    pages.forEachIndexed { index, page ->
        page.blocks.forEach { block ->
            if (block.segmentIndex == segment &&
                offset >= block.charOffset &&
                offset < block.charOffset + block.text.length
            ) {
                return index
            }
        }
    }
    // Смещение не попало ни в один блок (пустой абзац, граница): берём
    // последнюю страницу, которая начинается не позже нужного абзаца.
    var best = 0
    pages.forEachIndexed { index, page ->
        val first = page.blocks.firstOrNull() ?: return@forEachIndexed
        val seg = first.segmentIndex ?: -1
        if (seg <= segment) best = index
    }
    return best
}

/**
 * Раскладывает главу по страницам: меряет текст тем же стилем, что и показ,
 * и режет абзац по границам строк, если он не влез целиком.
 */
private fun paginate(
    items: List<ReaderItem>,
    chapterIndex: Int,
    style: ReaderStyle,
    verse: Boolean,
    measurer: TextMeasurer,
    widthPx: Int,
    heightPx: Int,
    density: Density,
    startSegment: Int = -1,
    startOffset: Int = 0,
): List<ReaderPage> {
    val marginPx = with(density) { style.margins.dp.dp.roundToPx() }
    val textWidth = (widthPx - marginPx * 2).coerceAtLeast(1)
    val pageHeight = heightPx.toFloat()
    val pages = mutableListOf<ReaderPage>()
    var blocks = mutableListOf<ReaderPageBlock>()
    var used = 0f

    fun flush() {
        if (blocks.isNotEmpty()) pages += ReaderPage(blocks)
        blocks = mutableListOf()
        used = 0f
    }

    var started = startSegment <= 0
    for (item in items) {
        if (item.chapterIndex != chapterIndex) continue
        if (item is ReaderItem.Image) {
            var imageHeight = imageHeightPx(item.path, textWidth, heightPx, density)
            val top = 8.dp
            val bottom = 8.dp
            val topPx = with(density) { top.roundToPx() }
            val bottomPx = with(density) { bottom.roundToPx() }
            val total = topPx + imageHeight + bottomPx
            if (blocks.isNotEmpty() && used + total > pageHeight) {
                // Осталось меньше половины страницы — картинку не втискиваем,
                // начинаем новую. Иначе поджимаем её под остаток, чтобы не
                // оставлять полстраницы пустой.
                val available = pageHeight - used - topPx - bottomPx
                if (available > pageHeight * 0.45f) {
                    imageHeight = available.roundToInt().coerceIn(1, imageHeight)
                } else {
                    flush()
                }
            }
            blocks += ReaderPageBlock(
                text = item.alt,
                isHeader = false,
                chapterIndex = chapterIndex,
                segmentIndex = item.afterSegment,
                startsItem = false,
                topDp = top,
                bottomDp = bottom,
                imagePath = item.path,
                imageHeight = imageHeight,
            )
            used += total
            continue
        }
        val isHeader = item is ReaderItem.Header
        val itemSegment = (item as? ReaderItem.Paragraph)?.segmentIndex
        if (!started) {
            if (itemSegment == null || itemSegment < startSegment) continue
            started = true
        }
        val fullText = when (item) {
            is ReaderItem.Header -> item.title
            is ReaderItem.Paragraph -> item.text
        }.trim()
        val itemNotes = (item as? ReaderItem.Paragraph)?.notes.orEmpty()
        if (fullText.isEmpty()) continue
        val textStyle = if (isHeader) headerTextStyle(style) else bodyTextStyle(style)
        val top = if (isHeader) 26 else if (verse) 6 else 7
        val bottom = if (isHeader) 10 else if (verse) 6 else 7
        val segment = itemSegment
        val startPos = if (segment != null && segment == startSegment) {
            startOffset.coerceIn(0, fullText.length)
        } else {
            0
        }
        var remaining = fullText.substring(startPos)
        var startsItem = startPos == 0
        var offset = startPos
        while (remaining.isNotEmpty()) {
            val topDp = if (startsItem) top.dp else 0.dp
            val layout = measurer.measure(
                text = AnnotatedString(remaining),
                style = textStyle,
                constraints = Constraints(maxWidth = textWidth),
            )
            val topPx = with(density) { topDp.roundToPx() }
            val bottomPx = with(density) { bottom.dp.roundToPx() }
            if (used + topPx + layout.size.height + bottomPx <= pageHeight) {
                blocks += ReaderPageBlock(
                    text = remaining,
                    isHeader = isHeader,
                    chapterIndex = chapterIndex,
                    segmentIndex = segment,
                    startsItem = startsItem,
                    topDp = topDp,
                    bottomDp = bottom.dp,
                    charOffset = offset,
                    notes = notesInRange(itemNotes, offset, offset + remaining.length),
                )
                used += topPx + layout.size.height + bottomPx
                break
            }
            // Кусок всегда последний на странице, поэтому учитываем и нижний отступ.
            val available = pageHeight - used - topPx - bottomPx
            var lastLine = -1
            for (line in 0 until layout.lineCount) {
                if (layout.getLineBottom(line) <= available) lastLine = line else break
            }
            if (lastLine < 0) {
                if (blocks.isNotEmpty()) {
                    flush()
                    continue
                }
                // Пустая страница: даже одна строка не влезает — берём её.
                lastLine = 0
            }
            val end = layout.getLineEnd(lastLine, visibleEnd = true)
            if (end <= 0) {
                blocks += ReaderPageBlock(
                    remaining, isHeader, chapterIndex, segment, startsItem, topDp, bottom.dp, offset,
                )
                used += topPx + layout.size.height + bottomPx
                break
            }
            blocks += ReaderPageBlock(
                text = remaining.substring(0, end).trimEnd(),
                isHeader = isHeader,
                chapterIndex = chapterIndex,
                segmentIndex = segment,
                startsItem = startsItem,
                topDp = topDp,
                bottomDp = bottom.dp,
                charOffset = offset,
                notes = notesInRange(itemNotes, offset, offset + end),
            )
            used += topPx + layout.getLineBottom(lastLine) + bottomPx
            offset += end
            remaining = remaining.substring(end)
            val trimmed = remaining.length - remaining.trimStart().length
            offset += trimmed
            remaining = remaining.trimStart()
            startsItem = false
            flush()
        }
    }
    flush()
    return pages
}

/** Одна страница: заголовок и абзацы с теми же отступами, что при разбивке. */
/** Страница на своём месте: при пролистывании сдвигается на offsetX. */
@Composable
private fun PageLayer(
    page: ReaderPage,
    style: ReaderStyle,
    offsetX: () -> Float,
    onNote: (String) -> Unit,
    annotations: List<Annotation>,
    selection: ReaderSelection?,
    registry: BlockRegistry,
    anchors: SelectionAnchors,
    register: Boolean = true,
) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationX = offsetX() }
            .background(style.colors().background),
    ) {
        ReaderPageContent(page, style, onNote, annotations, selection, registry, anchors, register)
    }
}

@Composable
private fun ReaderPageContent(
    page: ReaderPage,
    style: ReaderStyle,
    onNote: (String) -> Unit,
    annotations: List<Annotation>,
    selection: ReaderSelection?,
    registry: BlockRegistry,
    anchors: SelectionAnchors,
    register: Boolean = true,
) {
    val colors = style.colors()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 4.dp, bottom = PAGE_FOOTER_HEIGHT),
    ) {
        page.blocks.forEach { block ->
            val imagePath = block.imagePath
            if (imagePath != null) {
                val density = LocalDensity.current
                ReaderImage(
                    path = imagePath,
                    alt = block.text.takeIf { it.isNotBlank() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = style.margins.dp.dp)
                        .padding(top = block.topDp, bottom = block.bottomDp)
                        .height(with(density) { block.imageHeight.toDp() }),
                )
            } else {
                val planState = remember { mutableStateOf<TextPlan?>(null) }
                val holder = remember { BlockHolder() }
                val segment = block.segmentIndex ?: -1
                val key = "${block.chapterIndex}:$segment:${block.charOffset}"
                val quotes = remember(annotations, block.text) {
                    annotations.filter { it.kind == AnnotationKind.QUOTE }
                        .mapNotNull { it.rangeIn(segment, block.charOffset, block.text.length) }
                }
                val notesMark = remember(annotations, block.text) {
                    annotations.filter { it.kind == AnnotationKind.NOTE }
                        .mapNotNull { it.rangeIn(segment, block.charOffset, block.text.length) }
                }
                fun currentBlock(): TextBlock? {
                    val plan = planState.value ?: return null
                    if (holder.bounds == Rect.Zero || segment < 0) return null
                    return TextBlock(
                        chapter = block.chapterIndex,
                        segment = segment,
                        charOffset = block.charOffset,
                        text = block.text,
                        plan = plan,
                        bounds = holder.bounds,
                    )
                }
                fun publish(target: TextBlock) {
                    val current = selection ?: return
                    if (current.chapter != block.chapterIndex || segment < 0) return
                    val from = block.charOffset
                    val to = block.charOffset + block.text.length
                    if (current.start.segment == segment && current.start.offset in from..to) {
                        anchors.start = target.edgePoint(current.start.offset - from, isEnd = false)
                    }
                    if (current.end.segment == segment && current.end.offset in from..to) {
                        anchors.end = target.edgePoint(current.end.offset - from, isEnd = true)
                    }
                }
                fun register() {
                    if (!register) return
                    val target = currentBlock() ?: return
                    registry.put(key, target)
                    publish(target)
                }
                LaunchedEffect(selection, key) {
                    if (register) currentBlock()?.let { publish(it) }
                }
                DisposableEffect(key, register) {
                    onDispose { if (register) registry.remove(key) }
                }
                val blockStyle = if (block.isHeader) headerTextStyle(style) else bodyTextStyle(style)
                val selected = selection?.rangeIn(segment, block.charOffset, block.text.length)
                val backgrounds = buildList {
                    quotes.forEach { add(it to colors.mark) }
                    selected?.let { add(it to colors.selection) }
                }
                JustifiedText(
                    text = styledText(
                        text = block.text,
                        notes = block.notes,
                        color = colors.accent,
                        quotes = emptyList(),
                        selected = null,
                        markColor = colors.mark,
                        selectionColor = colors.selection,
                    ),
                    style = blockStyle,
                    color = colors.text,
                    justify = style.justify && !block.isHeader,
                    backgrounds = backgrounds,
                    underlines = notesMark,
                    underlineColor = colors.mark,
                    modifier = Modifier
                        .padding(horizontal = style.margins.dp.dp)
                        .padding(top = block.topDp, bottom = block.bottomDp)
                        .noteTap(
                            notes = block.notes,
                            offsetAt = { local ->
                                currentBlock()?.offsetAt(
                                    Offset(local.x + holder.bounds.left, local.y + holder.bounds.top),
                                ) ?: -1
                            },
                            onNote = onNote,
                        ),
                    onPlan = { plan, bounds ->
                        val changed = planState.value !== plan || holder.bounds != bounds
                        planState.value = plan
                        holder.bounds = bounds
                        if (changed) register()
                    },
                )
            }
        }
    }
}

/** Картинка в ленте: ширина по экрану, пропорции из файла. */
@Composable
private fun ReaderImageItem(item: ReaderItem.Image, style: ReaderStyle) {
    val ratio = remember(item.path) { imageAspect(item.path) }
    if (ratio > 0f) {
        ReaderImage(
            path = item.path,
            alt = item.alt.takeIf { it.isNotBlank() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = style.margins.dp.dp, vertical = 10.dp)
                .aspectRatio(ratio),
        )
    }
}

/** Кэш декодированных картинок: без него каждая страница декодирует JPEG заново. */
private val readerImageCache = object :
    android.util.LruCache<String, Bitmap>(64 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

private fun imageCacheKey(path: String, maxSide: Int): String = "$path@$maxSide"

/** Декодирует картинку в фоне и кладёт в кэш (для прогрева соседних страниц). */
private suspend fun preloadBitmap(path: String, maxSide: Int = 1200) {
    val key = imageCacheKey(path, maxSide)
    if (readerImageCache.get(key) != null) return
    val bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        decodeScaledBitmap(path, maxSide)
    }
    if (bitmap != null) readerImageCache.put(key, bitmap)
}

@Composable
private fun ReaderImage(path: String, alt: String?, modifier: Modifier = Modifier) {
    val cached = remember(path) { readerImageCache.get(imageCacheKey(path, 1200)) }
    var bitmap by remember(path) { mutableStateOf(cached) }
    LaunchedEffect(path) {
        if (bitmap == null) {
            val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                decodeScaledBitmap(path, 1200)
            }
            if (decoded != null) {
                readerImageCache.put(imageCacheKey(path, 1200), decoded)
                bitmap = decoded
            }
        }
    }
    val current = bitmap
    if (current != null) {
        val image = remember(current) { current.asImageBitmap() }
        Image(
            bitmap = image,
            contentDescription = alt,
            modifier = modifier,
            contentScale = ContentScale.Fit,
        )
    } else {
        // Место под картинку держим сразу, чтобы вёрстка не прыгала.
        Box(modifier)
    }
}

private fun imageAspect(path: String): Float {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(path, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) return 0f
    return options.outWidth.toFloat() / options.outHeight
}

private fun imageHeightPx(path: String, width: Int, pageHeight: Int, density: Density): Int {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(path, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) return 0
    val height = width.toFloat() * options.outHeight / options.outWidth
    val maxHeight = pageHeight - with(density) { 40.dp.roundToPx() }
    return height.roundToInt().coerceIn(1, maxHeight.coerceAtLeast(1))
}

private fun decodeScaledBitmap(path: String, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(path, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching { BitmapFactory.decodeFile(path, options) }.getOrNull()
}

private data class NoteSheetState(val label: String, val note: NoteRef?)

/** Текст со ссылками: диапазоны [NoteSpan] окрашиваем цветом акцента. */
private fun styledText(
    text: String,
    notes: List<NoteSpan>,
    color: Color,
    quotes: List<IntRange> = emptyList(),
    selected: IntRange? = null,
    markColor: Color = Color.Unspecified,
    selectionColor: Color = Color.Unspecified,
): AnnotatedString {
    if (notes.isEmpty() && quotes.isEmpty() && selected == null) {
        return AnnotatedString(text)
    }
    return buildAnnotatedString {
        append(text)
        // Текущее выделение — фон, под ним сохранённые цитаты (тоже фон).
        selected?.let { range ->
            addStyle(SpanStyle(background = selectionColor), range.first, range.last + 1)
        }
        quotes.forEach { range ->
            addStyle(SpanStyle(background = markColor), range.first, range.last + 1)
        }
        notes.forEach { span ->
            val start = span.start.coerceIn(0, text.length)
            val end = span.end.coerceIn(start, text.length)
            if (start < end) {
                addStyle(
                    SpanStyle(
                        color = color,
                        textDecoration = TextDecoration.Underline,
                    ),
                    start,
                    end,
                )
            }
        }
    }
}

/**
 * Тап по ссылке примечания: ищем метку по позиции в макете текста.
 * Если попали — событие поглощаем, иначе страница листается как обычно.
 */
private fun Modifier.noteTap(
    notes: List<NoteSpan>,
    offsetAt: (Offset) -> Int,
    onNote: (String) -> Unit,
): Modifier {
    if (notes.isEmpty()) return this
    return pointerInput(notes) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val up = waitForUpOrCancellation() ?: return@awaitEachGesture
            val offset = offsetAt(up.position)
            val note = notes.firstOrNull { offset >= it.start && offset < it.end }
            if (note != null) {
                up.consume()
                onNote(note.label)
            }
        }
    }
}

/** Ссылки, попавшие в кусок текста [from, to): сдвигаем к началу куска. */
private fun notesInRange(notes: List<NoteSpan>, from: Int, to: Int): List<NoteSpan> =
    notes.mapNotNull { span ->
        val start = maxOf(span.start, from)
        val end = minOf(span.end, to)
        if (start < end) NoteSpan(start - from, end - from, span.label) else null
    }

@Composable
private fun NotePanel(
    state: NoteSheetState,
    onDismiss: () -> Unit,
    minHeight: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var offsetY by remember { mutableStateOf(0f) }
    val threshold = with(density) { 96.dp.toPx() }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .offset { IntOffset(0, offsetY.roundToInt()) },
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            // Шапка панели: потянуть вниз — закрыть.
            Column(
                Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (offsetY > threshold) {
                                    onDismiss()
                                } else {
                                    scope.launch {
                                        animate(offsetY, 0f, animationSpec = tween(180)) { value, _ ->
                                            offsetY = value
                                        }
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    animate(offsetY, 0f, animationSpec = tween(180)) { value, _ ->
                                        offsetY = value
                                    }
                                }
                            },
                        ) { change, dragAmount ->
                            change.consume()
                            offsetY = (offsetY + dragAmount).coerceAtLeast(0f)
                        }
                    },
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .background(
                                MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(2.dp),
                            ),
                    )
                }
                Text(
                    text = stringResource(R.string.note_title, state.label),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                state.note?.section?.takeIf { it.isNotBlank() }?.let { section ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = section,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            val scroll = rememberScrollState()
            Text(
                text = state.note?.text ?: stringResource(R.string.note_not_found),
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontStyle = FontStyle.Italic,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(scroll),
            )
        }
    }
}

@Composable
private fun ReaderHeader(title: String, style: ReaderStyle) {
    val colors = style.colors()
    Text(
        text = title,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = style.margins.dp.dp,
                end = style.margins.dp.dp,
                top = 26.dp,
                bottom = 10.dp,
            ),
        color = colors.text,
        style = headerTextStyle(style),
    )
}

@Composable
private fun ReaderParagraph(
    text: String,
    notes: List<NoteSpan>,
    style: ReaderStyle,
    verse: Boolean,
    onNote: (String) -> Unit,
    chapterIndex: Int,
    segmentIndex: Int,
    annotations: List<Annotation>,
    selection: ReaderSelection?,
    registry: BlockRegistry,
    anchors: SelectionAnchors,
) {
    val colors = style.colors()
    val planState = remember { mutableStateOf<TextPlan?>(null) }
    val holder = remember { BlockHolder() }
    val key = "$chapterIndex:$segmentIndex:0"
    val quotes = remember(annotations, text) {
        annotations.filter { it.kind == AnnotationKind.QUOTE }
            .mapNotNull { it.rangeIn(segmentIndex, 0, text.length) }
    }
    val notesMark = remember(annotations, text) {
        annotations.filter { it.kind == AnnotationKind.NOTE }
            .mapNotNull { it.rangeIn(segmentIndex, 0, text.length) }
    }
    fun currentBlock(): TextBlock? {
        val plan = planState.value ?: return null
        if (holder.bounds == Rect.Zero) return null
        return TextBlock(chapterIndex, segmentIndex, 0, text, plan, holder.bounds)
    }
    fun publish(block: TextBlock) {
        val current = selection ?: return
        if (current.chapter != chapterIndex) return
        if (current.start.segment == segmentIndex && current.start.offset <= text.length) {
            anchors.start = block.edgePoint(current.start.offset, isEnd = false)
        }
        if (current.end.segment == segmentIndex && current.end.offset <= text.length) {
            anchors.end = block.edgePoint(current.end.offset, isEnd = true)
        }
    }
    fun register() {
        val block = currentBlock() ?: return
        registry.put(key, block)
        publish(block)
    }
    LaunchedEffect(selection, chapterIndex, segmentIndex) {
        currentBlock()?.let { publish(it) }
    }
    DisposableEffect(key) {
        onDispose { registry.remove(key) }
    }
    val selected = selection?.rangeIn(segmentIndex, 0, text.length)
    val backgrounds = buildList {
        quotes.forEach { add(it to colors.mark) }
        selected?.let { add(it to colors.selection) }
    }
    JustifiedText(
        text = styledText(
            text = text,
            notes = notes,
            color = colors.accent,
            quotes = emptyList(),
            selected = null,
            markColor = colors.mark,
            selectionColor = colors.selection,
        ),
        style = bodyTextStyle(style),
        color = colors.text,
        justify = style.justify,
        backgrounds = backgrounds,
        underlines = notesMark,
        underlineColor = colors.mark,
        modifier = Modifier
            .padding(
                horizontal = style.margins.dp.dp,
                vertical = if (verse) 6.dp else 7.dp,
            )
            .noteTap(
                notes = notes,
                offsetAt = { local ->
                    currentBlock()?.offsetAt(
                        Offset(local.x + holder.bounds.left, local.y + holder.bounds.top),
                    ) ?: -1
                },
                onNote = onNote,
            ),
        onPlan = { plan, bounds ->
            val changed = planState.value !== plan || holder.bounds != bounds
            planState.value = plan
            holder.bounds = bounds
            if (changed) register()
        },
    )
}

/**
 * Подвал читалки: сверху строка оглавления с названием главы,
 * ниже — оформление текста и закладки.
 */
@Composable
private fun ReaderFooter(
    chapterTitle: String?,
    percent: Int,
    /** «стр. N из M», если включена нумерация страниц. */
    pageLabel: String? = null,
    pagesLeft: Int?,
    noText: Boolean = false,
    onSeek: (Float) -> Unit,
    onToc: () -> Unit,
    onAppearance: () -> Unit,
    onBookmarks: () -> Unit,
    onAnnotations: () -> Unit,
    onListen: () -> Unit,
    onOpenPdf: (() -> Unit)? = null,
    /** OCR скана: null — кнопки нет (модели не установлены). */
    onOcr: (() -> Unit)? = null,
    ocrProgress: Float? = null,
    onOcrCancel: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.background)
            .navigationBarsPadding()
            // Тап по пустому месту подвала не должен листать страницу.
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        HorizontalDivider(color = colors.outlineVariant)
        if (noText) {
            // Скан без текста: распознать или открыть оригинал.
            if (ocrProgress != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ocr_running, (ocrProgress * 100).toInt()),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(
                        progress = { ocrProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                    TextButton(onClick = onOcrCancel) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            } else if (onOcr != null) {
                Button(
                    onClick = onOcr,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 16.dp, bottom = 8.dp),
                ) {
                    Icon(Icons.Filled.DocumentScanner, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ocr_scan))
                }
            }
            if (onOpenPdf != null) {
                Button(
                    onClick = onOpenPdf,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                ) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.pdf_original))
                }
            }
        } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToc)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.List,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = colors.onSurfaceVariant,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = chapterTitle?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.reader_toc),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // Сколько страниц осталось до конца главы — тем же кеглем, что и
            // счётчик «N%» под текстом. Включённая нумерация важнее остатка.
            if (pageLabel != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = pageLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            } else if (pagesLeft != null && pagesLeft > 0) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.reader_pages_left, pagesLeft),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        // Таймлайн: толстая дорожка с точкой-ползунком, её можно тянуть.
        var scrubFraction by remember { mutableStateOf<Float?>(null) }
        var scrubbing by remember { mutableStateOf(false) }
        // Пока тянем — показываем долю пальца; когда позиция обновится, снимаем.
        LaunchedEffect(percent) {
            if (!scrubbing) scrubFraction = null
        }
        val fraction = scrubFraction ?: (percent.coerceIn(0, 100) / 100f)
        val shownPercent = if (scrubFraction != null) {
            (fraction * 100f).roundToInt().coerceIn(0, 100)
        } else {
            percent
        }
        val trackColor = MaterialTheme.colorScheme.surfaceVariant
        val fillColor = MaterialTheme.colorScheme.primary
        val seek: (Float) -> Unit = { raw ->
            val value = raw.coerceIn(0f, 1f)
            scrubFraction = value
            onSeek(value)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(24.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        seek(offset.x / size.width)
                    }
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
        Canvas(
            modifier = Modifier.fillMaxSize(),
        ) {
            // Как таймлайн главы в аудиоплеере: тонкая дорожка 3 dp и точка 14 dp.
            val trackWidth = 3.dp.toPx()
            val dotRadius = 7.dp.toPx()
            val centerY = size.height / 2f
            val startX = dotRadius
            val endX = size.width - dotRadius
            drawLine(
                color = trackColor,
                start = androidx.compose.ui.geometry.Offset(startX, centerY),
                end = androidx.compose.ui.geometry.Offset(endX, centerY),
                strokeWidth = trackWidth,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
            val dotX = startX + (endX - startX) * fraction
            if (fraction > 0f) {
                drawLine(
                    color = fillColor,
                    start = androidx.compose.ui.geometry.Offset(startX, centerY),
                    end = androidx.compose.ui.geometry.Offset(dotX, centerY),
                    strokeWidth = trackWidth,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                )
            }
            drawCircle(
                color = fillColor,
                radius = dotRadius,
                center = androidx.compose.ui.geometry.Offset(dotX, centerY),
            )
        }
        }
        Text(
            text = stringResource(R.string.reading_progress, shownPercent),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 10.dp),
            textAlign = TextAlign.Center,
        )
        }
        Spacer(Modifier.height(16.dp))
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides COMPACT_ACTION_SIZE) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onAnnotations, modifier = Modifier.size(COMPACT_ACTION_SIZE)) {
                    Icon(
                        Icons.Filled.FormatQuote,
                        contentDescription = stringResource(R.string.reader_annotations),
                        modifier = Modifier.size(24.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onBookmarks, modifier = Modifier.size(COMPACT_ACTION_SIZE)) {
                    Icon(
                        Icons.Filled.BookmarkBorder,
                        contentDescription = stringResource(R.string.bookmarks),
                        modifier = Modifier.size(24.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onAppearance, modifier = Modifier.size(COMPACT_ACTION_SIZE)) {
                    Icon(
                        Icons.Filled.TextFields,
                        contentDescription = stringResource(R.string.reader_appearance),
                        modifier = Modifier.size(24.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onListen, modifier = Modifier.size(COMPACT_ACTION_SIZE)) {
                    Icon(
                        Icons.Filled.Headphones,
                        contentDescription = stringResource(R.string.reader_listen),
                        modifier = Modifier.size(24.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Высота кнопок строки действий: компактнее стандартных 48 dp. */
private val COMPACT_ACTION_SIZE = 36.dp

/** Нижнее поле страницы: место под счётчик «N%» и воздух под текстом. */
private val PAGE_FOOTER_HEIGHT = 64.dp

/** Пауза перед пересборкой страниц: гасит серии изменений размера (IME, поворот). */
private const val PAGINATION_DEBOUNCE_MS = 120L


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderTocSheet(
    chapters: List<Pair<String, Int>>,
    current: Int,
    sheetHeight: Dp,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(sheetHeight)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.reader_toc),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                itemsIndexed(chapters) { index, (title, depth) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(index) }
                            .padding(
                                start = (20 + depth * 14).dp,
                                end = 20.dp,
                                top = 12.dp,
                                bottom = 12.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(34.dp),
                        )
                        Text(
                            text = title.ifBlank { stringResource(R.string.reader_chapter_short, index + 1) },
                            style = if (depth > 0) {
                                MaterialTheme.typography.bodyMedium
                            } else {
                                MaterialTheme.typography.titleSmall
                            },
                            color = if (index == current) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderBookmarksSheet(
    bookmarks: List<Bookmark>,
    alreadyBookmarked: Boolean,
    onAdd: () -> Unit,
    onOpen: (Bookmark) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                text = stringResource(R.string.bookmarks),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            TextButton(
                onClick = onAdd,
                enabled = !alreadyBookmarked,
                modifier = Modifier.padding(horizontal = 12.dp),
            ) {
                Text(
                    stringResource(
                        if (alreadyBookmarked) R.string.bookmark_added else R.string.bookmark_add,
                    ),
                )
            }
            if (bookmarks.isEmpty()) {
                Text(
                    text = stringResource(R.string.bookmarks_empty),
                    modifier = Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
                    itemsIndexed(bookmarks) { _, bookmark ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(bookmark) }
                                .padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = bookmark.label.ifBlank {
                                        if (bookmark.page >= 0) {
                                            stringResource(
                                                R.string.pdf_page_number,
                                                bookmark.page + 1,
                                            )
                                        } else {
                                            stringResource(
                                                R.string.bookmark_position,
                                                bookmark.chapterIndex + 1,
                                                bookmark.segmentIndex + 1,
                                            )
                                        }
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (bookmark.page >= 0) {
                                        PdfSourceBadge()
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = if (bookmark.page >= 0) {
                                            stringResource(
                                                R.string.pdf_page_number,
                                                bookmark.page + 1,
                                            )
                                        } else {
                                            stringResource(
                                                R.string.bookmark_position,
                                                bookmark.chapterIndex + 1,
                                                bookmark.segmentIndex + 1,
                                            )
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(onClick = { onDelete(bookmark.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSettingsSheet(
    style: ReaderStyle,
    onChange: (ReaderStyle) -> Unit,
    onAdvanced: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Открываем сразу развёрнутой: иначе шторка останавливается на половине
    // экрана и часть настроек оказывается под краем.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.reader_appearance),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))

            // Яркость: как в системе; если выключено — ползунок с точкой.
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        onChange(style.copy(followSystemBrightness = !style.followSystemBrightness))
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = style.followSystemBrightness,
                    onCheckedChange = { onChange(style.copy(followSystemBrightness = it)) },
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.reader_brightness_system),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            if (!style.followSystemBrightness) {
                ReaderBrightnessSlider(
                    value = style.brightness,
                    onChange = { onChange(style.copy(brightness = it)) },
                )
            }
            Spacer(Modifier.height(8.dp))

            // Тема фона: карусель.
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                items(ReaderTheme.entries) { theme ->
                    ReaderThemeChip(
                        theme = theme,
                        selected = style.theme == theme,
                        onClick = { onChange(style.copy(theme = theme)) },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            // Шрифт: образец, шесть точек и размер.
            Row(verticalAlignment = Alignment.CenterVertically) {
                val fontShape = RoundedCornerShape(14.dp)
                // Ширина кнопки — по самому длинному названию: область нажатия
                // не зависит от выбранного шрифта и не доходит до «− / +».
                val density = LocalDensity.current
                val measurer = rememberTextMeasurer()
                val fontButtonWidth = remember(density, measurer) {
                    val base = TextStyle(fontSize = 24.sp, lineHeight = 30.sp)
                    val widest = ReaderFont.entries.maxOf { font ->
                        measurer.measure(
                            text = AnnotatedString(font.title),
                            style = base.copy(fontFamily = font.family),
                        ).size.width
                    }
                    with(density) { (widest + 28.dp.roundToPx()).toDp() }
                }
                Column(
                    Modifier
                        .width(fontButtonWidth)
                        .clip(fontShape)
                        .clickable {
                            val fonts = ReaderFont.entries
                            onChange(style.copy(font = fonts[(style.font.ordinal + 1) % fonts.size]))
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    // Высота фиксирована: у разных шрифтов разный рост букв,
                    // иначе при переключении прыгает вся шторка.
                    Box(Modifier.height(34.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            text = style.font.title,
                            style = TextStyle(
                                fontFamily = style.font.family,
                                fontSize = 24.sp,
                                lineHeight = 30.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    ReaderFontDots(style.font)
                }
                Spacer(Modifier.weight(1f))
                ReaderSizeStepper(
                    onMinus = {
                        onChange(
                            style.copy(
                                fontSizeSp = (style.fontSizeSp - ReaderSettingsStore.SIZE_STEP)
                                    .coerceAtLeast(ReaderSettingsStore.MIN_SIZE),
                            ),
                        )
                    },
                    onPlus = {
                        onChange(
                            style.copy(
                                fontSizeSp = (style.fontSizeSp + ReaderSettingsStore.SIZE_STEP)
                                    .coerceAtMost(ReaderSettingsStore.MAX_SIZE),
                            ),
                        )
                    },
                )
            }
            Spacer(Modifier.height(16.dp))

            // Межстрочный интервал и поля — по три режима.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ReaderLineSpacingGroup(
                    mode = style.lineSpacing,
                    modifier = Modifier.weight(1f),
                    onChange = { onChange(style.copy(lineSpacing = it)) },
                )
                ReaderMarginsGroup(
                    mode = style.margins,
                    onChange = { onChange(style.copy(margins = it)) },
                )
            }
            Spacer(Modifier.height(14.dp))

            // Прокрутка текста: выключено — листание тапом по краю.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.reader_scroll_mode),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.width(14.dp))
                Switch(
                    checked = style.scrollMode,
                    onCheckedChange = { onChange(style.copy(scrollMode = it)) },
                )
            }
            Spacer(Modifier.height(4.dp))

            // Выравнивание по ширине страницы — под тумблером прокрутки.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.reader_justify),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.width(14.dp))
                Switch(
                    checked = style.justify,
                    onCheckedChange = { onChange(style.copy(justify = it)) },
                )
            }

            // Дополнительные настройки: зоны, громкость, яркость, нумерация.
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onAdvanced)
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.reader_advanced),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Отступ снизу: последняя строка не должна липнуть к краю экрана.
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderAdvancedSheet(
    style: ReaderStyle,
    onChange: (ReaderStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.reader_settings_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))

            SectionLabel(stringResource(R.string.reader_section_controls))
            Text(
                text = stringResource(R.string.reader_tap_zones),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 10.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReaderTapZones.entries.forEach { zones ->
                    FilterChip(
                        selected = style.tapZones == zones,
                        onClick = { onChange(style.copy(tapZones = zones)) },
                        label = {
                            Text(
                                stringResource(
                                    when (zones) {
                                        ReaderTapZones.BOTH -> R.string.reader_tap_zones_both
                                        ReaderTapZones.RIGHT_ONLY -> R.string.reader_tap_zones_right
                                        ReaderTapZones.LEFT_ONLY -> R.string.reader_tap_zones_left
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            SettingSwitch(
                label = stringResource(R.string.reader_invert_zones),
                checked = style.invertZones,
                onChange = { onChange(style.copy(invertZones = it)) },
            )
            SettingSwitch(
                label = stringResource(R.string.reader_volume_keys),
                checked = style.volumeKeys,
                onChange = { onChange(style.copy(volumeKeys = it)) },
            )
            SettingSwitch(
                label = stringResource(R.string.reader_brightness_gesture),
                checked = style.brightnessGesture,
                onChange = { onChange(style.copy(brightnessGesture = it)) },
            )

            Spacer(Modifier.height(16.dp))
            SectionLabel(stringResource(R.string.reader_section_view))
            SettingSwitch(
                label = stringResource(R.string.reader_page_numbers),
                checked = style.pageNumbers,
                onChange = { onChange(style.copy(pageNumbers = it)) },
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.reader_orientation),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderOrientation.entries.forEach { orientation ->
                    FilterChip(
                        selected = style.orientation == orientation,
                        onClick = { onChange(style.copy(orientation = orientation)) },
                        label = {
                            Text(
                                stringResource(
                                    when (orientation) {
                                        ReaderOrientation.SYSTEM -> R.string.reader_orientation_system
                                        ReaderOrientation.PORTRAIT -> R.string.reader_orientation_portrait
                                        ReaderOrientation.LANDSCAPE -> R.string.reader_orientation_landscape
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            SettingSwitch(
                label = stringResource(R.string.reader_system_nav),
                checked = style.systemNavVisible,
                onChange = { onChange(style.copy(systemNavVisible = it)) },
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SettingSwitch(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Вертикальный свайп по левому краю меняет яркость окна. */
@Composable
private fun BrightnessEdge(
    brightness: Float,
    onChange: (Float) -> Unit,
    progress: androidx.compose.runtime.MutableState<Float?>,
    modifier: Modifier = Modifier,
) {
    var shown by remember { mutableFloatStateOf(brightness) }
    // pointerInput(Unit) живёт всё время, поэтому лямбды берём «свежие»:
    // иначе onChange несёт старый style и вместе с яркостью сбрасывает,
    // например, поля страницы к прежнему значению.
    val currentOnChange by rememberUpdatedState(onChange)
    val currentBrightness by rememberUpdatedState(brightness)
    Box(
        modifier
            .width(28.dp)
            .fillMaxHeight()
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = {
                        shown = currentBrightness
                        progress.value = shown
                    },
                    onDragEnd = { progress.value = null },
                    onDragCancel = { progress.value = null },
                    onVerticalDrag = { change, drag ->
                        change.consume()
                        val delta = -drag / size.height.toFloat()
                        shown = (shown + delta)
                            .coerceIn(ReaderSettingsStore.MIN_BRIGHTNESS, 1f)
                        currentOnChange(shown)
                        progress.value = shown
                    },
                )
            },
    )
}

/**
 * Крупный процент яркости по центру страницы. Читает состояние только здесь,
 * поэтому протяжка не перерисовывает всю читалку.
 */
@Composable
private fun BrightnessIndicator(
    progress: androidx.compose.runtime.MutableState<Float?>,
    textColor: Color,
    plateColor: Color,
    modifier: Modifier = Modifier,
) {
    val value = progress.value ?: return
    Text(
        text = "${(value * 100).toInt()}%",
        style = MaterialTheme.typography.displayLarge,
        color = textColor,
        textAlign = TextAlign.Center,
        modifier = modifier
            .background(plateColor.copy(alpha = 0.95f), RoundedCornerShape(24.dp))
            .padding(horizontal = 32.dp, vertical = 12.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderBrightnessSlider(value: Float, onChange: (Float) -> Unit) {
    // Своя тонкая дорожка (штатная M3 в этой версии — «палочка» и стоп-точка,
    // это ломает вид). Доли считаем от valueRange: `state.value` — это сырое
    // значение, и при range 0.05…1 заливка уезжала за ползунок.
    Slider(
        value = value.coerceIn(ReaderSettingsStore.MIN_BRIGHTNESS, 1f),
        onValueChange = onChange,
        valueRange = ReaderSettingsStore.MIN_BRIGHTNESS..1f,
        colors = SliderDefaults.colors(
            thumbColor = Color.Transparent,
            activeTrackColor = Color.Transparent,
            inactiveTrackColor = Color.Transparent,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
        thumb = {
            Box(
                Modifier
                    .size(16.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
            )
        },
        track = { state ->
            val range = state.valueRange.endInclusive - state.valueRange.start
            val fraction = if (range > 0f) {
                ((state.value - state.valueRange.start) / range).coerceIn(0f, 1f)
            } else {
                0f
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant, CircleShape),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(3.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, start = 6.dp, end = 6.dp),
    )
}

@Composable
private fun ReaderThemeChip(theme: ReaderTheme, selected: Boolean, onClick: () -> Unit) {
    val colors = theme.colors(isSystemInDarkTheme())
    val label = stringResource(
        when (theme) {
            ReaderTheme.WHITE -> R.string.reader_theme_white
            ReaderTheme.SEPIA -> R.string.reader_theme_sepia
            ReaderTheme.GRAY -> R.string.reader_theme_gray
            ReaderTheme.BLACK -> R.string.reader_theme_black
            ReaderTheme.SYSTEM -> R.string.reader_theme_system
        },
    )
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .height(44.dp)
            .clip(shape)
            .background(colors.background)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else colors.line,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = colors.text,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
        )
    }
}

@Composable
private fun ReaderFontDots(font: ReaderFont) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ReaderFont.entries.forEach { item ->
            val active = item == font
            Box(
                Modifier
                    .size(if (active) 9.dp else 7.dp)
                    .background(
                        if (active) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        CircleShape,
                    ),
            )
            Spacer(Modifier.width(6.dp))
        }
    }
}

@Composable
private fun ReaderSizeStepper(onMinus: () -> Unit, onPlus: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .height(44.dp)
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(52.dp)
                    .clickable(onClick = onMinus),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "\u2212", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurface)
            }
            Box(
                Modifier
                    .width(1.dp)
                    .height(24.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            Box(
                Modifier
                    .size(52.dp)
                    .clickable(onClick = onPlus),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "+", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun ReaderLineSpacingGroup(
    mode: ReaderLineSpacing,
    onChange: (ReaderLineSpacing) -> Unit,
    modifier: Modifier = Modifier,
) {
    val modes = ReaderLineSpacing.entries
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        modes.forEach { item ->
            ReaderLineSpacingIcon(
                mode = item,
                active = item == mode,
                onClick = { onChange(item) },
            )
        }
    }
}

@Composable
private fun ReaderLineSpacingIcon(
    mode: ReaderLineSpacing,
    active: Boolean,
    onClick: () -> Unit,
) {
    val color = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    // Густота передаётся числом строк, а не их разбегом: так все три
    // иконки занимают одну и ту же высоту.
    val lines = when (mode) {
        ReaderLineSpacing.COMPACT -> 5
        ReaderLineSpacing.NORMAL -> 4
        ReaderLineSpacing.WIDE -> 3
    }
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(30.dp)) {
            val lineHeight = 2.dp.toPx()
            val step = (size.height - lineHeight) / (lines - 1)
            repeat(lines) { index ->
                drawRoundRect(
                    color = color,
                    topLeft = Offset(0f, step * index),
                    size = Size(size.width, lineHeight),
                    cornerRadius = CornerRadius(lineHeight / 2),
                )
            }
        }
    }
}

@Composable
private fun ReaderMarginsGroup(
    mode: ReaderMargins,
    onChange: (ReaderMargins) -> Unit,
    modifier: Modifier = Modifier,
) {
    val modes = ReaderMargins.entries
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        modes.forEach { item ->
            ReaderMarginsIcon(
                mode = item,
                active = item == mode,
                onClick = { onChange(item) },
            )
        }
    }
}

@Composable
private fun ReaderMarginsIcon(
    mode: ReaderMargins,
    active: Boolean,
    onClick: () -> Unit,
) {
    val color = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val inset = when (mode) {
        ReaderMargins.NARROW -> 3.dp
        ReaderMargins.MEDIUM -> 6.dp
        ReaderMargins.WIDE -> 9.dp
    }
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(30.dp)) {
            val stroke = 1.5.dp.toPx()
            drawRoundRect(
                color = color,
                size = Size(size.width, size.height),
                cornerRadius = CornerRadius(3.dp.toPx()),
                style = Stroke(width = stroke),
            )
            val pad = inset.toPx()
            val lineHeight = 2.dp.toPx()
            val gap = 3.dp.toPx()
            val step = lineHeight + gap
            val lines = 4
            val startY = (size.height - (step * lines - gap)) / 2
            repeat(lines) { index ->
                drawRoundRect(
                    color = color,
                    topLeft = Offset(pad, startY + step * index),
                    size = Size(size.width - pad * 2, lineHeight),
                    cornerRadius = CornerRadius(lineHeight / 2),
                )
            }
        }
    }
}

private fun itemKey(item: ReaderItem): String = when (item) {
    is ReaderItem.Header -> "h-${item.chapterIndex}"
    is ReaderItem.Paragraph -> "p-${item.chapterIndex}-${item.segmentIndex}"
    is ReaderItem.Image -> "i-${item.chapterIndex}-${item.afterSegment}-${item.path.hashCode()}"
}

private fun Context.findActivity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

/**
 * Полноэкранный диалог читалки (поиск, цитаты и заметки, редактор заметки).
 *
 * Диалог по умолчанию затемняет окно под собой, а вместе с ним и строку
 * состояния: она выглядит тёмной полосой над светлым экраном. Оверлеи занимают
 * весь экран, поэтому затемнение не нужно — снимаем его.
 */
@Composable
internal fun DialogWindowEffects() {
    val view = LocalView.current
    LaunchedEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
        window.setDimAmount(0f)
    }
}
