package ru.vtext.app.ui.mybooks

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.vtext.app.R
import ru.vtext.app.data.YandexDiskLinks
import ru.vtext.app.domain.model.Book
import ru.vtext.app.domain.model.BookKind
import ru.vtext.app.domain.model.TextPreset
import ru.vtext.app.ui.components.BookCover
import ru.vtext.app.ui.library.LibraryViewModel
import ru.vtext.app.ui.library.OcrOfferDialog
import ru.vtext.app.ui.library.ReadingPosition
import ru.vtext.app.ui.library.StatsCard
import ru.vtext.app.ui.library.rememberLibraryViewModel

private val bookMimeTypes = arrayOf(
    "text/plain",
    "application/epub+zip",
    "application/x-fictionbook+xml",
    "application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/octet-stream",
    "*/*",
)

private val audioMimeTypes = arrayOf(
    "audio/mpeg",
    "audio/mp4",
    "audio/x-m4a",
    "audio/flac",
    "audio/ogg",
    "audio/opus",
    "audio/wav",
    "audio/x-wav",
    "audio/*",
)

/**
 * «Мои книги» — главный экран: достижения, открытая книга, недавно открытые
 * и счётчики личной полки. Добавление книг живёт здесь.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MyBooksScreen(
    onOpenText: (String) -> Unit,
    onContinueText: (bookId: String, chapter: Int, segment: Int) -> Unit,
    onOpenAudio: (String) -> Unit,
    onPlayAudio: (String) -> Unit,
    onOpenMyBooksList: (String) -> Unit,
) {
    val viewModel = rememberLibraryViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val listState = rememberLazyListState()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    LaunchedEffect(Unit) { viewModel.refresh() }
    // Начали добавлять книгу — показываем строку загрузки, даже если список
    // был прокручен вниз.
    LaunchedEffect(state.imports.isNotEmpty()) {
        if (state.imports.isNotEmpty() &&
            (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
        ) {
            listState.animateScrollToItem(0)
        }
    }
    // Тап по нескачанной облачной книге: сначала скачиваем, потом открываем.
    LaunchedEffect(Unit) {
        viewModel.openAfterDownload.collect { id ->
            viewModel.markOpened(id)
            onOpenText(id)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.error) {
        val error = state.error ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(error)
        viewModel.dismissError()
    }

    var showAddSheet by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<List<Uri>?>(null) }
    var pendingAudio by remember { mutableStateOf<List<Uri>?>(null) }
    var showYandexDialog by remember { mutableStateOf(false) }
    var selectedPreset by remember { mutableStateOf(TextPreset.AUTO) }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> if (uris.isNotEmpty()) pendingAudio = uris }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            pendingImport = uris
            selectedPreset = TextPreset.AUTO
        }
    }

    fun openBook(book: Book) {
        when {
            book.kind == BookKind.AUDIO -> {
                viewModel.markOpened(book.id)
                onOpenAudio(book.id)
            }
            // Книга базы читается из памяти, а не скачивается в библиотеку.
            book.cloudKey == ru.vtext.app.data.SCHOOL_LIBRARY_PUBLIC_KEY -> {
                viewModel.markOpened(book.id)
                viewModel.readFromCloud(book)
            }
            state.isLocal(book) -> {
                viewModel.markOpened(book.id)
                onOpenText(book.id)
            }
            else -> viewModel.downloadText(book, openWhenDone = true)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.my_books_title),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                },
                actions = {
                    IconButton(
                        onClick = { showAddSheet = true },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add_book),
                            contentDescription = stringResource(R.string.add_book),
                            modifier = Modifier.size(40.dp),
                        )
                    }
                    // Кнопка должна стоять на той же вертикали, что и заголовок:
                    // у actions по умолчанию отступ 4 dp, добавляем 12 до 16 dp.
                    Spacer(Modifier.width(12.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when {
            state.loading && state.books.isEmpty() -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            else -> MyBooksContent(
                state = state,
                modifier = Modifier.padding(padding),
                listState = listState,
                onOpenBook = ::openBook,
                onContinueText = { book ->
                    val position = state.positions[book.id]
                    viewModel.markOpened(book.id)
                    onContinueText(
                        book.id,
                        position?.chapter ?: 0,
                        position?.segment ?: 0,
                    )
                },
                onContinueAudio = { book ->
                    viewModel.markOpened(book.id)
                    onPlayAudio(book.id)
                },
                onOpenAll = { onOpenMyBooksList("all") },
                onOpenDevice = { onOpenMyBooksList("device") },
                onOpenBase = { onOpenMyBooksList("base") },
                onAddBook = { showAddSheet = true },
            )
        }
    }

    if (showAddSheet) {
        AddBookSheet(
            onDismiss = { showAddSheet = false },
            onPickText = {
                showAddSheet = false
                picker.launch(bookMimeTypes)
            },
            onPickAudio = {
                showAddSheet = false
                audioPicker.launch(audioMimeTypes)
            },
            onYandex = {
                showAddSheet = false
                showYandexDialog = true
            },
        )
    }

    state.ocrOffer?.let {
        OcrOfferDialog(
            pages = state.ocrOfferPages,
            modelsReady = (context.applicationContext as ru.vtext.app.VtextApp)
                .container.ocrModels.isInstalled,
            progress = state.ocrDownload,
            error = state.ocrError,
            onAccept = viewModel::acceptOcrOffer,
            onDismiss = viewModel::dismissOcrOffer,
        )
    }

    if (showYandexDialog) {
        YandexLinkDialog(
            onDismiss = { showYandexDialog = false },
            onAdd = { publicKey ->
                showYandexDialog = false
                viewModel.importYandex(publicKey)
            },
        )
    }

    pendingAudio?.let { uris ->
        AudioChoiceDialog(
            count = uris.size,
            onOneBook = {
                viewModel.importAudio(uris, asOneBook = true)
                pendingAudio = null
            },
            onSeparate = {
                viewModel.importAudio(uris, asOneBook = false)
                pendingAudio = null
            },
            onDismiss = { pendingAudio = null },
        )
    }

    pendingImport?.let { uris ->
        PresetDialog(
            uris = uris,
            selected = selectedPreset,
            onSelect = { selectedPreset = it },
            onStart = {
                viewModel.import(uris, selectedPreset)
                pendingImport = null
            },
            onDismiss = { pendingImport = null },
        )
    }
}

@Composable
private fun MyBooksContent(
    state: ru.vtext.app.ui.library.LibraryUiState,
    modifier: Modifier,
    listState: LazyListState = rememberLazyListState(),
    onOpenBook: (Book) -> Unit,
    onContinueText: (Book) -> Unit,
    onContinueAudio: (Book) -> Unit,
    onOpenAll: () -> Unit,
    onOpenDevice: () -> Unit,
    onOpenBase: () -> Unit,
    onAddBook: () -> Unit,
) {
    val open = state.openBook
    val carouselState = rememberLazyListState()
    val recentIds = state.recentBooks.map { it.id }
    // После добавления книг они встают в начало «Недавно открытых» — подводим
    // карусель к левому краю, чтобы новые обложки были видны сразу.
    var seenRecentIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(recentIds) {
        if (recentIds.isNotEmpty()) {
            val firstIsNew = recentIds.first() !in seenRecentIds
            if (firstIsNew && seenRecentIds.isNotEmpty()) carouselState.scrollToItem(0)
        }
        seenRecentIds = seenRecentIds + recentIds
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (state.imports.isNotEmpty()) {
            item(key = "import") {
                ImportRow(
                    kind = state.imports.first().kind,
                    progress = state.imports.first().progress,
                )
            }
        }
        state.stats?.let { stats ->
            item(key = "stats") { StatsCard(stats) }
        }
        if (state.myBooks.isEmpty() && state.imports.isEmpty()) {
            item(key = "empty") {
                EmptyMyBooks(onAdd = onAddBook, modifier = Modifier.padding(top = 32.dp))
            }
        } else {
            if (open != null) {
                item(key = "open") {
                    OpenBookCard(
                        book = open,
                        position = state.positions[open.id],
                        onContinue = {
                            if (open.kind == BookKind.AUDIO) {
                                onContinueAudio(open)
                            } else {
                                onContinueText(open)
                            }
                        },
                        onOpen = { onOpenBook(open) },
                    )
                }
            }
            if (state.recentBooks.isNotEmpty()) {
                item(key = "recent") {
                    RecentCarousel(
                        books = state.recentBooks,
                        positions = state.positions,
                        state = carouselState,
                        onOpen = onOpenBook,
                    )
                }
            }
            item(key = "all") {
                CountRow(
                    title = stringResource(R.string.my_books_all),
                    count = state.myBooks.size,
                    onClick = onOpenAll,
                )
            }
            item(key = "base") {
                CountRow(
                    title = stringResource(R.string.my_books_base),
                    count = state.myBooks.count {
                        it.cloudKey == ru.vtext.app.data.SCHOOL_LIBRARY_PUBLIC_KEY
                    },
                    onClick = onOpenBase,
                )
            }
            item(key = "device") {
                CountRow(
                    title = stringResource(R.string.my_books_on_device),
                    count = state.myBooks.count { it.id in state.onDevice },
                    onClick = onOpenDevice,
                )
            }
        }
    }
}

/** Квадратная карточка последней читаемой книги. */
@Composable
private fun OpenBookCard(
    book: Book,
    position: ReadingPosition?,
    onContinue: () -> Unit,
    onOpen: () -> Unit,
) {
    val audio = book.kind == BookKind.AUDIO
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        onClick = onOpen,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            book.author?.takeIf { it.isNotBlank() }?.let { author ->
                Spacer(Modifier.height(2.dp))
                Text(
                    text = author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Постер занимает всё оставшееся место между текстом и кнопкой,
            // сохраняя пропорции 2:3; отступы не дают прилипнуть к ним.
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                val posterHeight = if (maxHeight < maxWidth * 1.5f) {
                    maxHeight
                } else {
                    maxWidth * 1.5f
                }
                val posterWidth = posterHeight * 2f / 3f
                val percent = position?.percent?.coerceIn(0, 100) ?: 0
                val showBadge = position?.started == true
                Box(
                    modifier = Modifier.width(posterWidth).height(posterHeight),
                ) {
                    BookCover(
                        book = book,
                        modifier = Modifier.fillMaxSize(),
                        corner = 12.dp,
                        showFormat = false,
                    )
                    if (showBadge) {
                        ProgressBadge(
                            percent = percent,
                            modifier = Modifier.align(Alignment.TopEnd),
                            large = true,
                            corner = 12.dp,
                        )
                    }
                }
            }
            Button(
                onClick = onContinue,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    text = stringResource(
                        if (audio) R.string.continue_listening else R.string.continue_reading,
                    ),
                )
            }
        }
    }
}

@Composable
private fun ProgressBadge(
    percent: Int,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    corner: Dp = 10.dp,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(topEnd = corner, bottomStart = 8.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Text(
            text = stringResource(R.string.book_percent, percent.coerceIn(1, 100)),
            modifier = Modifier.padding(
                horizontal = if (large) 8.dp else 6.dp,
                vertical = if (large) 3.dp else 2.dp,
            ),
            style = if (large) {
                MaterialTheme.typography.titleSmall
            } else {
                MaterialTheme.typography.labelMedium
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun RecentCarousel(
    books: List<Book>,
    positions: Map<String, ReadingPosition>,
    state: LazyListState,
    onOpen: (Book) -> Unit,
) {
    BoxWithConstraints {
        // ~2.5 постера по ширине, без подписей под ними.
        val spacing = 12.dp
        val posterWidth = ((maxWidth - spacing * 1.5f) / 2.5f).coerceAtLeast(96.dp)
        val posterHeight = posterWidth * 1.5f
        LazyRow(
            state = state,
            contentPadding = PaddingValues(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            items(books, key = { it.id }) { book ->
                Box(
                    modifier = Modifier
                        .width(posterWidth)
                        .height(posterHeight)
                        .clickable { onOpen(book) },
                ) {
                    BookCover(
                        book = book,
                        modifier = Modifier.fillMaxSize(),
                        corner = 10.dp,
                        showFormat = false,
                        showTitleFallback = true,
                    )
                    val position = positions[book.id]
                    if (position?.started == true) {
                        ProgressBadge(
                            percent = position.percent,
                            modifier = Modifier.align(Alignment.TopEnd),
                            corner = 10.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CountRow(
    title: String,
    count: Int,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyMyBooks(onAdd: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(R.string.my_books_empty_title),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.my_books_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        FilledTonalButton(onClick = onAdd) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.add_book))
        }
    }
}

@Composable
private fun ImportRow(kind: BookKind, progress: Int?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            if (progress == null) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            } else {
                CircularProgressIndicator(
                    progress = { progress.coerceIn(0, 100) / 100f },
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 3.dp,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(
                text = stringResource(R.string.book_loading),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = if (progress == null) {
                    stringResource(R.string.import_in_progress)
                } else {
                    stringResource(R.string.import_percent, progress)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AddBookSheet(
    onDismiss: () -> Unit,
    onPickText: () -> Unit,
    onPickAudio: () -> Unit,
    onYandex: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
            Text(
                text = stringResource(R.string.add_book),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            AddOption(
                title = stringResource(R.string.add_text_book),
                subtitle = stringResource(R.string.add_text_book_hint),
                onClick = onPickText,
            )
            AddOption(
                title = stringResource(R.string.add_audio_book),
                subtitle = stringResource(R.string.add_audio_book_hint),
                onClick = onPickAudio,
            )
            AddOption(
                title = stringResource(R.string.add_audio_link),
                subtitle = stringResource(R.string.add_audio_link_hint),
                onClick = onYandex,
            )
        }
    }
}

@Composable
private fun AddOption(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun YandexLinkDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var link by remember { mutableStateOf("") }
    var linkError by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.audio_by_link)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.audio_link_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = link,
                    onValueChange = {
                        link = it
                        linkError = null
                    },
                    singleLine = true,
                    placeholder = { Text("https://disk.yandex.ru/d/…") },
                    modifier = Modifier.fillMaxWidth(),
                )
                linkError?.let { message ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val publicKey = YandexDiskLinks.normalize(link)
                    if (publicKey == null) {
                        linkError = "Нужна публичная ссылка вида https://disk.yandex.ru/d/…"
                    } else {
                        onAdd(publicKey)
                    }
                },
            ) { Text(stringResource(R.string.audio_link_add)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun AudioChoiceDialog(
    count: Int,
    onOneBook: () -> Unit,
    onSeparate: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_audio_book)) },
        text = {
            Text(
                if (count > 1) {
                    "Выбрано файлов: $count. Это одна книга (дорожки по порядку) " +
                        "или несколько отдельных?"
                } else {
                    "Файл будет добавлен как аудиокнига."
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onOneBook) {
                Text(if (count > 1) "Одна книга" else "Добавить")
            }
        },
        dismissButton = {
            if (count > 1) {
                TextButton(onClick = onSeparate) { Text("Отдельные книги") }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

@Composable
private fun PresetDialog(
    uris: List<Uri>,
    selected: TextPreset,
    onSelect: (TextPreset) -> Unit,
    onStart: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_type_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.import_type_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextPreset.entries.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(preset) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected == preset,
                            onClick = { onSelect(preset) },
                        )
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(
                                text = stringResource(presetTitle(preset)),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(presetDescription(preset)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onStart) {
                Text(stringResource(R.string.import_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

private fun presetTitle(preset: TextPreset): Int = when (preset) {
    TextPreset.AUTO -> R.string.preset_auto
    TextPreset.BOOK -> R.string.preset_book
    TextPreset.POETRY -> R.string.preset_poetry
}

private fun presetDescription(preset: TextPreset): Int = when (preset) {
    TextPreset.AUTO -> R.string.preset_auto_desc
    TextPreset.BOOK -> R.string.preset_book_desc
    TextPreset.POETRY -> R.string.preset_poetry_desc
}
