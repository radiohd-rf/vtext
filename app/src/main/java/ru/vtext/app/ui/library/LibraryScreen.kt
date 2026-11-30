package ru.vtext.app.ui.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import ru.vtext.app.R
import ru.vtext.app.VtextApp
import ru.vtext.app.data.BookFlags
import ru.vtext.app.data.BookStatus
import ru.vtext.app.data.BookDownloads
import ru.vtext.app.data.DownloadStatus
import ru.vtext.app.data.YandexDiskLinks
import ru.vtext.app.domain.model.AudioTrack
import ru.vtext.app.domain.model.Book
import ru.vtext.app.domain.model.BookKind
import ru.vtext.app.domain.model.TextPreset
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import ru.vtext.app.ui.audio.MiniKind
import ru.vtext.app.ui.audio.MiniPlayer
import ru.vtext.app.ui.audio.toMiniPlayer
import ru.vtext.app.ui.components.BookCover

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenBook: (String) -> Unit,
    onOpenAudio: (String) -> Unit,
    onSettings: () -> Unit,
    onContinueReading: (bookId: String, chapter: Int, segment: Int) -> Unit = { _, _, _ -> },
) {
    val context = LocalContext.current
    val container = (context.applicationContext as VtextApp).container
    val viewModel: LibraryViewModel = viewModel(
        factory = LibraryViewModel.factory(
            repository = container.repository,
            progressStore = container.progressStore,
            playback = container.playback,
            audioRepository = container.audioRepository,
            audioProgress = container.audioProgress,
            bookFlags = container.bookFlags,
            annotations = container.annotations,
            pdfNotes = container.pdfNotes,
            cloudLibrary = container.cloudLibrary,
            audioDownloads = container.audioDownloads,
            readingStats = container.readingStats,
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Мини-плеер: аудиокнига или озвучка текста — что запускали последним.
    // ExoPlayer и TTS поднимаем только если их уже создали в этой сессии.
    val audioMiniFlow = remember(container) {
        container.audioPlaybackOrNull?.state?.map { it.toMiniPlayer() }?.distinctUntilChanged()
    }
    val textMiniFlow = remember(container) {
        container.playbackOrNull?.state?.map { it.toMiniPlayer() }?.distinctUntilChanged()
    }
    val audioMini by (audioMiniFlow ?: emptyFlow())
        .collectAsStateWithLifecycle(initialValue = null)
    val textMini by (textMiniFlow ?: emptyFlow())
        .collectAsStateWithLifecycle(initialValue = null)
    val backSkipMs by container.audioPlayerSettings.backSkipMs.collectAsStateWithLifecycle()
    val mini = when {
        audioMini == null -> textMini
        textMini == null -> audioMini
        else -> {
            val audioAt = container.audioPlayback?.lastActiveAt ?: 0L
            val textAt = container.playback?.lastActiveAt ?: 0L
            if (audioAt >= textAt) audioMini else textMini
        }
    }
    val miniCover = mini?.let { current ->
        current.coverPath ?: state.books.firstOrNull { it.id == current.bookId }?.coverPath
    }
    // Смахнули полосу — не показываем её снова, пока не сменят книгу
    // или не возобновят воспроизведение.
    var miniDismissed by remember { mutableStateOf(false) }
    LaunchedEffect(mini?.bookId) { miniDismissed = false }
    LaunchedEffect(mini?.isPlaying) {
        if (mini?.isPlaying == true) miniDismissed = false
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }
    // Синхронизация облачной библиотеки идёт в фоне при запуске: обновляем
    // список, когда она закончилась (новые книги, пометки «нет в облаке»).
    val cloudStates by container.cloudLibrary.syncStates.collectAsStateWithLifecycle()
    LaunchedEffect(cloudStates) {
        if (cloudStates.values.any { !it.syncing && it.lastSyncAt > 0 }) viewModel.refresh()
    }
    // Книги добавляются по одной: показываем их сразу, не дожидаясь конца синка.
    val cloudChanges by container.cloudLibrary.changes.collectAsStateWithLifecycle()
    val cloudImports by container.cloudLibrary.imports.collectAsStateWithLifecycle()
    LaunchedEffect(cloudChanges) {
        if (cloudChanges > 0) viewModel.refresh()
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var pendingDelete by remember { mutableStateOf<Book?>(null) }
    var pendingImport by remember { mutableStateOf<List<Uri>?>(null) }
    var pendingAudio by remember { mutableStateOf<List<Uri>?>(null) }
    var showYandexDialog by remember { mutableStateOf(false) }
    var showAddSheet by remember { mutableStateOf(false) }
    var selectedPreset by remember { mutableStateOf(TextPreset.AUTO) }
    // Книга, для которой открыта шторка действий (долгое нажатие).
    var actionBook by remember { mutableStateOf<Book?>(null) }
    var editingBook by remember { mutableStateOf<Book?>(null) }
    var confirmDeleteSelected by remember { mutableStateOf(false) }
    var pullRefreshing by remember { mutableStateOf(false) }
    val pullScope = rememberCoroutineScope()

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) pendingAudio = uris
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            pendingImport = uris
            selectedPreset = TextPreset.AUTO
        }
    }
    val launchPicker: () -> Unit = { picker.launch(bookMimeTypes) }

    LaunchedEffect(state.error) {
        val error = state.error ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(error)
        viewModel.dismissError()
    }

    // Начался импорт — поднимаем список к строке-заглушке, даже если пользователь
    // пролистал библиотеку в середину.
    LaunchedEffect(state.imports.isNotEmpty(), cloudImports.isNotEmpty()) {
        if ((state.imports.isNotEmpty() || cloudImports.isNotEmpty()) &&
            listState.firstVisibleItemIndex > 0
        ) {
            listState.animateScrollToItem(0)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (state.selecting) {
                SelectionTopBar(
                    count = state.selected.size,
                    onClose = viewModel::clearSelection,
                    onShare = {
                        shareBooks(context, state.books.filter { it.id in state.selected })
                    },
                    onDelete = { confirmDeleteSelected = true },
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.library_title),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    },
                    actions = {
                        // На пустой библиотеке кнопка есть в центре — в шапке не дублируем.
                        if (state.books.isNotEmpty()) {
                            Button(
                                onClick = { showAddSheet = true },
                                modifier = Modifier.height(40.dp),
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.add_book),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                        IconButton(onClick = onSettings) {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = stringResource(R.string.settings),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            val current = mini
            if (current != null && !state.selecting && !miniDismissed) {
                MiniPlayer(
                    state = current.copy(coverPath = miniCover),
                    backSkipMs = backSkipMs,
                    onOpen = {
                        when (current.kind) {
                            MiniKind.AUDIO -> onOpenAudio(current.bookId)
                            MiniKind.TEXT -> onContinueReading(
                                current.bookId,
                                current.chapterIndex,
                                current.segmentIndex,
                            )
                        }
                    },
                    onTogglePlay = { container.audioPlayback.togglePlay() },
                    onRewind = { container.audioPlayback.seekBy(-backSkipMs.toLong()) },
                    onDismiss = {
                        miniDismissed = true
                        // Смахивание — «закрыть»: останавливаем и убираем уведомление.
                        when (current.kind) {
                            MiniKind.AUDIO -> container.audioPlayback.close()
                            MiniKind.TEXT -> container.playback.stop()
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.books.isNotEmpty()) {
                LibraryToolbar(
                    query = state.query,
                    sort = state.sort,
                    filter = state.filter,
                    onQueryChange = viewModel::setQuery,
                    onSortChange = viewModel::setSort,
                    onFilterChange = viewModel::setFilter,
                    bookCount = state.visibleBooks.size,
                )
            }
            PullToRefreshBox(
                isRefreshing = pullRefreshing,
                onRefresh = {
                    if (!pullRefreshing) {
                        pullRefreshing = true
                        pullScope.launch {
                            runCatching { container.cloudLibrary.syncAll() }
                            viewModel.refresh()
                            pullRefreshing = false
                        }
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
            Box(Modifier.fillMaxSize()) {
                val cloudSyncing = cloudStates.values.any { it.syncing }
                when {
                    state.loading && state.books.isEmpty() && state.imports.isEmpty() ->
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    state.books.isEmpty() && cloudSyncing && state.imports.isEmpty() ->
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.cloud_syncing_library),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    state.books.isEmpty() && state.imports.isEmpty() -> EmptyLibrary(
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                        onAdd = { showAddSheet = true },
                    )
                    state.visibleBooks.isEmpty() && state.imports.isEmpty() -> NoResults(
                        query = state.query,
                        filter = state.filter,
                        onReset = {
                            viewModel.setQuery("")
                            viewModel.setFilter(LibraryFilter.ALL)
                        },
                    )
                    else -> BookList(
                        books = state.visibleBooks,
                        positions = state.positions,
                        flags = state.flags,
                        selected = state.selected.takeIf { state.selecting },
                        stats = state.stats,
                        preparing = state.preparing,
                        imports = state.imports,
                        cloudImports = cloudImports
                            .filter { task ->
                                state.books.none { book ->
                                    book.cloudKey == task.publicKey &&
                                        book.cloudPath == task.path
                                }
                            }
                            .mapIndexed { index, task ->
                                ImportTask(1_000_000 + index, task.kind, task.progress)
                            },
                        listState = listState,
                        onOpen = { id ->
                            val target = state.visibleBooks.firstOrNull { it.id == id }
                            viewModel.markOpened(id)
                            if (target?.kind == BookKind.AUDIO) onOpenAudio(id) else onOpenBook(id)
                        },
                        onLongPress = { actionBook = it },
                        onToggleSelection = viewModel::toggleSelection,
                    )
                }

                if (cloudSyncing && state.books.isNotEmpty()) {
                    CloudSyncBanner(
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
            }
        }
    }

    if (showAddSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddSheet = false },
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
                    onClick = {
                        showAddSheet = false
                        launchPicker()
                    },
                )
                AddOption(
                    title = stringResource(R.string.add_audio_book),
                    subtitle = stringResource(R.string.add_audio_book_hint),
                    onClick = {
                        showAddSheet = false
                        audioPicker.launch(audioMimeTypes)
                    },
                )
                AddOption(
                    title = stringResource(R.string.add_audio_link),
                    subtitle = stringResource(R.string.add_audio_link_hint),
                    onClick = {
                        showAddSheet = false
                        showYandexDialog = true
                    },
                )
            }
        }
    }

    if (showYandexDialog) {
        var link by remember { mutableStateOf("") }
        var linkError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showYandexDialog = false },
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
                        onValueChange = { value ->
                            // Пробелы уберёт нормализатор ссылки, а поле остаётся обычным:
                            // работают системные «Вставить», «Копировать», «Вырезать».
                            link = value
                            linkError = null
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        placeholder = {
                            Text(
                                text = "https://disk.yandex.ru/d/…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                            )
                        },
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
                            linkError = context.getString(R.string.audio_link_invalid)
                        } else {
                            showYandexDialog = false
                            viewModel.importYandex(publicKey)
                        }
                    },
                ) {
                    Text(stringResource(R.string.audio_link_add))
                }
            },
            dismissButton = {
                TextButton(onClick = { showYandexDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingDelete?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.delete_book)) },
            text = { Text(stringResource(R.string.delete_book_message, book.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(book)
                        pendingDelete = null
                    },
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingAudio?.let { uris ->
        AlertDialog(
            onDismissRequest = { pendingAudio = null },
            title = { Text("Добавить аудиокнигу") },
            text = {
                Text(
                    if (uris.size > 1) {
                        "Выбрано файлов: ${uris.size}. Это одна книга (дорожки по порядку) " +
                            "или несколько отдельных?"
                    } else {
                        "Файл будет добавлен как аудиокнига."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.importAudio(uris, asOneBook = true)
                        pendingAudio = null
                    },
                ) {
                    Text(if (uris.size > 1) "Одна книга" else "Добавить")
                }
            },
            dismissButton = {
                if (uris.size > 1) {
                    TextButton(
                        onClick = {
                            viewModel.importAudio(uris, asOneBook = false)
                            pendingAudio = null
                        },
                    ) {
                        Text("Отдельные книги")
                    }
                } else {
                    TextButton(onClick = { pendingAudio = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            },
        )
    }

    pendingImport?.let { uris ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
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
                                .clickable { selectedPreset = preset }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedPreset == preset,
                                onClick = { selectedPreset = preset },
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
                TextButton(
                    onClick = {
                        viewModel.import(uris, selectedPreset)
                        pendingImport = null
                    },
                ) {
                    Text(stringResource(R.string.import_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    actionBook?.let { book ->
        val flags = state.flagsOf(book)
        // Дорожки нужны только облачным аудиокнигам: по ним считаем размер
        // и понимаем, что уже скачано.
        var actionTracks by remember(book.id) { mutableStateOf<List<AudioTrack>?>(null) }
        LaunchedEffect(book.id) {
            if (book.kind == BookKind.AUDIO && book.audioPublicKey != null) {
                actionTracks = viewModel.audioTracks(book.id)
            }
        }
        // Подписка только пока шторка открыта: прогресс загрузки не дёргает список.
        val downloadStates by container.audioDownloads.states.collectAsStateWithLifecycle()
        val bookDownloads = downloadStates[book.id] ?: BookDownloads()
        BookActionsSheet(
            book = book,
            flags = flags,
            downloads = bookDownloads,
            tracks = actionTracks,
            onDismiss = { actionBook = null },
            onSelect = {
                actionBook = null
                viewModel.startSelection(book)
            },
            onFavorite = {
                actionBook = null
                viewModel.toggleFavorite(book)
            },
            onRead = {
                actionBook = null
                viewModel.toggleStatus(book, BookStatus.READ)
            },
            onShare = {
                actionBook = null
                shareBooks(context, listOf(book))
            },
            onDownload = {
                viewModel.downloadAudio(book.id)
            },
            onCancelDownload = {
                viewModel.cancelAudioDownload(book.id)
            },
            onRemoveDownload = {
                viewModel.removeAudioDownloads(book.id)
            },
            onEdit = {
                actionBook = null
                editingBook = book
            },
            onDelete = {
                actionBook = null
                pendingDelete = book
            },
        )
    }

    editingBook?.let { book ->
        EditBookDialog(
            book = book,
            onDismiss = { editingBook = null },
            onSave = { title, author ->
                viewModel.updateDetails(book, title, author)
                editingBook = null
            },
        )
    }

    if (confirmDeleteSelected) {
        val count = state.selected.size
        AlertDialog(
            onDismissRequest = { confirmDeleteSelected = false },
            title = { Text(stringResource(R.string.delete_selected_title, count)) },
            text = { Text(stringResource(R.string.delete_selected_message, count)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteSelected = false
                        viewModel.deleteSelected()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteSelected = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

/** Поделиться книгой: название и автор обычным текстом. */
private fun shareBooks(context: android.content.Context, books: List<Book>) {
    if (books.isEmpty()) return
    val text = books.joinToString("\n\n") { book ->
        if (book.author.isNullOrBlank()) book.title else "${book.author} — ${book.title}"
    }
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_TEXT, text)
    }
    context.startActivity(
        android.content.Intent.createChooser(intent, context.getString(R.string.share_book)),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
    count: Int,
    onClose: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    TopAppBar(
        title = {
            Text(
                text = stringResource(R.string.selected_count, count),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel))
            }
        },
        actions = {
            IconButton(onClick = onShare) {
                Icon(Icons.Default.Share, contentDescription = stringResource(R.string.share_book))
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = stringResource(R.string.delete),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
        ),
    )
}

/** Шторка действий по долгому нажатию на книгу. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookActionsSheet(
    book: Book,
    flags: BookFlags,
    downloads: BookDownloads,
    tracks: List<AudioTrack>?,
    onDismiss: () -> Unit,
    onSelect: () -> Unit,
    onFavorite: () -> Unit,
    onRead: () -> Unit,
    onShare: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onRemoveDownload: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )
            book.author?.let { author ->
                Text(
                    text = author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            ActionRow(
                icon = Icons.Default.Check,
                title = stringResource(R.string.book_action_select),
                onClick = onSelect,
            )
            ActionRow(
                icon = if (flags.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                title = stringResource(
                    if (flags.favorite) R.string.book_action_unfavorite
                    else R.string.book_action_favorite,
                ),
                onClick = onFavorite,
            )
            ActionRow(
                icon = if (flags.status == BookStatus.READ) {
                    Icons.Default.CheckCircle
                } else {
                    Icons.Default.RadioButtonUnchecked
                },
                title = stringResource(
                    if (flags.status == BookStatus.READ) R.string.book_action_unread
                    else R.string.book_action_read,
                ),
                onClick = onRead,
            )
            if (book.kind == BookKind.AUDIO && book.audioPublicKey != null) {
                // Скачивание с нашей облачной библиотеки: показываем состояние
                // книги в целом, по главам — в «Содержании» плеера.
                val totalBytes = tracks?.sumOf { it.sizeBytes } ?: 0L
                val downloadedBytes = tracks
                    ?.filter { it.path in downloads.done }
                    ?.sumOf { it.sizeBytes } ?: 0L
                val allDone = tracks != null && tracks.isNotEmpty() &&
                    tracks.all { it.path in downloads.done }
                val activeBytes = downloads.running.values.sumOf { it.bytes }
                val fraction = if (totalBytes > 0L) {
                    ((downloadedBytes + activeBytes).toFloat() / totalBytes).coerceIn(0f, 1f)
                } else {
                    0f
                }
                when {
                    downloads.downloading -> ActionRow(
                        icon = Icons.Default.Close,
                        title = stringResource(R.string.download_cancel),
                        subtitle = stringResource(
                            R.string.download_progress,
                            (fraction * 100).toInt(),
                        ),
                        onClick = onCancelDownload,
                    )
                    allDone -> ActionRow(
                        icon = Icons.Default.Delete,
                        title = stringResource(R.string.download_remove),
                        subtitle = formatBytes(downloadedBytes),
                        onClick = onRemoveDownload,
                    )
                    else -> ActionRow(
                        icon = Icons.Default.Download,
                        title = stringResource(R.string.download_book),
                        subtitle = when {
                            downloads.failed -> stringResource(
                                R.string.download_failed_count,
                                downloads.active.values.count {
                                    it.status == DownloadStatus.FAILED
                                },
                            )
                            tracks != null && downloadedBytes > 0L -> stringResource(
                                R.string.download_partial,
                                tracks.count { it.path in downloads.done },
                                tracks.size,
                                formatBytes((totalBytes - downloadedBytes).coerceAtLeast(0L))
                                    .orEmpty(),
                            )
                            else -> tracks?.let { formatBytes(totalBytes) }
                        },
                        onClick = onDownload,
                    )
                }
            }
            ActionRow(
                icon = Icons.Default.Share,
                title = stringResource(R.string.book_action_share),
                onClick = onShare,
            )
            ActionRow(
                icon = Icons.Default.Edit,
                title = stringResource(R.string.book_action_edit),
                onClick = onEdit,
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            ActionRow(
                icon = Icons.Default.Delete,
                title = stringResource(R.string.delete),
                onClick = onDelete,
                danger = true,
            )
        }
    }
}

@Composable
private fun ActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    onClick: () -> Unit,
    danger: Boolean = false,
    subtitle: String? = null,
) {
    val color = if (danger) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = color)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Размер скачанных файлов: «726 МБ», «1,2 ГБ». */
private fun formatBytes(bytes: Long): String? = when {
    bytes <= 0L -> null
    bytes >= 1_073_741_824L -> "%.1f ГБ".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.0f МБ".format(bytes / 1_048_576.0)
    else -> "%.0f КБ".format(bytes / 1024.0)
}

/** Правка названия и автора книги. */
@Composable
private fun EditBookDialog(
    book: Book,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit,
) {
    var title by remember(book.id) { mutableStateOf(book.title) }
    var author by remember(book.id) { mutableStateOf(book.author.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.book_edit_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.book_edit_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text(stringResource(R.string.book_edit_author)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(title.trim(), author.trim().takeIf { it.isNotEmpty() }) },
                enabled = title.isNotBlank(),
            ) {
                Text(stringResource(R.string.book_edit_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

/** Высота поля поиска: как у кнопки сортировки, чтобы строка была тоньше. */
private val SearchHeight = 40.dp

@Composable
private fun LibraryToolbar(
    query: String,
    sort: LibrarySort,
    filter: LibraryFilter,
    onQueryChange: (String) -> Unit,
    onSortChange: (LibrarySort) -> Unit,
    onFilterChange: (LibraryFilter) -> Unit,
    bookCount: Int,
) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(SearchHeight),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            // Тонкая каёмка: в светлой теме поле иначе сливается с фоном.
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Default.Clear,
                        contentDescription = stringResource(R.string.clear_search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .clickable { onQueryChange("") }
                            .padding(3.dp),
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        SortButton(sort = sort, onSortChange = onSortChange)
    }
    // Полки под поиском: один ряд. Сжимаем вертикальные отступы:
    // чипы 32 dp, а не 48 dp по умолчанию.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = filter == LibraryFilter.ALL,
                    onClick = { onFilterChange(LibraryFilter.ALL) },
                    label = { Text(filterLabel(LibraryFilter.ALL)) },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = filter == LibraryFilter.FAVORITE,
                    onClick = { onFilterChange(LibraryFilter.FAVORITE) },
                    label = { Text(filterLabel(LibraryFilter.FAVORITE)) },
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = filter == LibraryFilter.READ,
                    onClick = { onFilterChange(LibraryFilter.READ) },
                    label = { Text(filterLabel(LibraryFilter.READ)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    // Количество книг на текущей полке (с учётом поиска) — под полками.
    Text(
        text = pluralStringResource(R.plurals.books_count, bookCount, bookCount),
        modifier = Modifier.padding(start = 24.dp, top = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    }
}

@Composable
private fun SortButton(sort: LibrarySort, onSortChange: (LibrarySort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilledTonalIconButton(onClick = { expanded = true }) {
            Icon(
                Icons.AutoMirrored.Filled.Sort,
                contentDescription = stringResource(R.string.sort_title),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            LibrarySort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(sortLabel(option)) },
                    onClick = {
                        onSortChange(option)
                        expanded = false
                    },
                    trailingIcon = if (option == sort) {
                        {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
private fun sortLabel(sort: LibrarySort): String = when (sort) {
    LibrarySort.RECENT -> stringResource(R.string.sort_recent)
    LibrarySort.TITLE -> stringResource(R.string.sort_title_az)
    LibrarySort.AUTHOR -> stringResource(R.string.sort_author_az)
}

@Composable
private fun filterLabel(filter: LibraryFilter): String = when (filter) {
    LibraryFilter.ALL -> stringResource(R.string.library_filter_all)
    LibraryFilter.FAVORITE -> stringResource(R.string.library_filter_favorite)
    LibraryFilter.READ -> stringResource(R.string.library_filter_read)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookList(
    books: List<Book>,
    positions: Map<String, ReadingPosition>,
    flags: Map<String, BookFlags>,
    selected: Set<String>?,
    stats: LibraryStats? = null,
    preparing: Map<String, Int> = emptyMap(),
    imports: List<ImportTask> = emptyList(),
    cloudImports: List<ImportTask> = emptyList(),
    listState: LazyListState = rememberLazyListState(),
    onOpen: (String) -> Unit,
    onLongPress: (Book) -> Unit,
    onToggleSelection: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (stats != null && selected == null) {
            item(key = "reading-stats") { StatsCard(stats) }
        }
        items(imports, key = { "import-${it.key}" }) { task ->
            SkeletonBookRow(kind = task.kind, progress = task.progress)
        }
        items(cloudImports, key = { "cloud-${it.key}" }) { task ->
            SkeletonBookRow(kind = task.kind, progress = task.progress)
        }
        items(books, key = { it.id }) { book ->
            BookRow(
                book = book,
                position = positions[book.id],
                flags = flags[book.id] ?: BookFlags(),
                selected = selected?.contains(book.id),
                selecting = selected != null,
                preparing = preparing[book.id],
                onClick = {
                    if (selected != null) onToggleSelection(book.id) else onOpen(book.id)
                },
                onLongClick = {
                    if (selected != null) onToggleSelection(book.id) else onLongPress(book)
                },
            )
        }
    }
}

/** Постер в списке: классические 2:3, но заметно компактнее прежней плитки. */
private val ListPosterWidth = 86.dp
private val ListPosterHeight = 129.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(
    book: Book,
    position: ReadingPosition?,
    flags: BookFlags,
    selected: Boolean?,
    selecting: Boolean,
    preparing: Int? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, label = "bookRowPress")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClickLabel = stringResource(R.string.open_book),
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = stringResource(R.string.book_actions),
            )
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(ListPosterWidth, ListPosterHeight)
                .clip(RoundedCornerShape(6.dp)),
        ) {
            if (preparing != null) {
                // Скелетон-постер: пока книга готовится, вместо обложки — заглушка
                // с круговым индикатором и процентом.
                PreparingPoster(
                    progress = preparing,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                BookCover(
                    book = book,
                    modifier = Modifier.fillMaxSize(),
                    corner = 6.dp,
                    showFormat = false,
                )
            }
            if (preparing == null && position != null && position.started) {
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd),
                    shape = RoundedCornerShape(topEnd = 6.dp, bottomStart = 6.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Text(
                        text = "${position.percent.coerceIn(1, 100)}%",
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
            }
            if (selecting) {
                // В режиме выбора постер притемняется, отмеченная книга получает галочку.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            MaterialTheme.colorScheme.scrim.copy(alpha = if (selected == true) 0.35f else 0.15f),
                        ),
                )
                Icon(
                    imageVector = if (selected == true) {
                        Icons.Default.CheckCircle
                    } else {
                        Icons.Default.RadioButtonUnchecked
                    },
                    contentDescription = null,
                    tint = if (selected == true) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(2.dp)
                        .size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            if (preparing != null) {
                LoadingTitle(style = MaterialTheme.typography.titleMedium)
            } else {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = book.author ?: stringResource(R.string.unknown_author),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(7.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BookKindBadge(book)
                if (flags.favorite) {
                    Icon(
                        Icons.Default.Favorite,
                        contentDescription = stringResource(R.string.book_action_favorite),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp),
                    )
                }
                flags.status.label()?.let { label ->
                    StatusBadge(label)
                }
            }
        }
    }
}

@Composable
private fun BookStatus.label(): String? = when (this) {
    BookStatus.NONE -> null
    BookStatus.READ -> stringResource(R.string.library_filter_read)
}

@Composable
private fun StatsCard(stats: LibraryStats) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            StatCell(
                caption = stringResource(R.string.stats_today),
                value = stringResource(R.string.stats_minutes, stats.minutesToday),
                modifier = Modifier.weight(1f),
            )
            StatCell(
                caption = stringResource(R.string.stats_month),
                value = stringResource(R.string.stats_days, stats.daysThisMonth),
                modifier = Modifier.weight(1f),
            )
            StatCell(
                caption = stringResource(R.string.stats_streak),
                value = stringResource(R.string.stats_days, stats.streak),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatCell(caption: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            text = caption,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatusBadge(label: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

/** Плашка под автором: аудиокнига, текстовая книга или аудиокнига из сети. */
@Composable
private fun KindBadge(kind: BookKind, online: Boolean) {
    val audio = kind == BookKind.AUDIO
    val base = when {
        online -> stringResource(R.string.kind_audio_online)
        audio -> stringResource(R.string.kind_audio)
        else -> stringResource(R.string.kind_text)
    }
    val container = if (audio || online) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val content = if (audio || online) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = container,
        contentColor = content,
    ) {
        Text(
            text = base,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun BookKindBadge(book: Book) {
    val online = book.audioPublicKey != null
    val audio = book.kind == BookKind.AUDIO
    KindBadge(kind = book.kind, online = online)
    if (book.cloudKey != null) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Text(
                text = stringResource(R.string.cloud_badge),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
        }
    }
    // Книга была в подключённой папке Яндекс.Диска, но сейчас её там нет.
    if (book.cloudMissing) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ) {
            Text(
                text = stringResource(R.string.cloud_missing),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
        }
    }
}

/** Тонкая плашка «Обновление библиотеки…» поверх списка, пока идёт синк. */
@Composable
private fun CloudSyncBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.padding(top = 4.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.cloud_syncing_library),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun rememberProgressFraction(progress: Int?): Float {
    val target = ((progress ?: 0).coerceIn(0, 100)) / 100f
    return androidx.compose.animation.core.animateFloatAsState(
        targetValue = target,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 400,
            easing = androidx.compose.animation.core.LinearEasing,
        ),
        label = "prepareProgress",
    ).value
}

/** «Загрузка» с бегущими точками. */
@Composable
private fun LoadingTitle(style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier) {
    var dots by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(400)
            dots = (dots + 1) % 4
        }
    }
    Text(
        text = stringResource(R.string.book_loading) + ".".repeat(dots),
        style = style,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Постер-заглушка: серый фон, по центру круговой прогресс с процентом. */
@Composable
private fun PreparingPoster(progress: Int?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (progress == null) {
            CircularProgressIndicator(
                modifier = Modifier.size(46.dp),
                strokeWidth = 3.dp,
            )
        } else {
            val fraction = rememberProgressFraction(progress)
            CircularProgressIndicator(
                progress = { fraction },
                modifier = Modifier.size(50.dp),
                strokeWidth = 3.5.dp,
            )
            Text(
                text = "${(fraction * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SkeletonBookRow(kind: BookKind, progress: Int?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(ListPosterWidth, ListPosterHeight)
                .clip(RoundedCornerShape(6.dp)),
        ) {
            PreparingPoster(progress = progress, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            LoadingTitle(style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(7.dp))
            KindBadge(kind = kind, online = false)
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
private fun EmptyLibrary(modifier: Modifier = Modifier, onAdd: () -> Unit) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .width(36.dp)
                .height(3.dp)
                .background(MaterialTheme.colorScheme.secondary, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.empty_library_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.empty_library_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAdd) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.add_book))
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.supported_formats),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary,
        )
    }
}

@Composable
private fun NoResults(query: String, filter: LibraryFilter, onReset: () -> Unit) {
    val hasQuery = query.isNotBlank()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(56.dp))
        Text(
            text = if (hasQuery) {
                stringResource(R.string.no_results_title)
            } else {
                stringResource(filterEmptyTitle(filter))
            },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        if (hasQuery) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.no_results_hint, query),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = onReset) {
            Text(
                stringResource(
                    if (hasQuery) R.string.reset_search else R.string.library_filter_show_all,
                ),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun filterEmptyTitle(filter: LibraryFilter): Int = when (filter) {
    LibraryFilter.ALL -> R.string.no_results_title
    LibraryFilter.FAVORITE -> R.string.empty_filter_favorite
    LibraryFilter.READ -> R.string.empty_filter_read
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
