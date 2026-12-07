package ru.vtext.app.ui.mybooks

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.vtext.app.R
import ru.vtext.app.ui.components.CircleArrowButton
import ru.vtext.app.data.BookDownloads
import ru.vtext.app.domain.model.AudioTrack
import ru.vtext.app.domain.model.Book
import ru.vtext.app.domain.model.BookKind
import ru.vtext.app.ui.library.BookActionsSheet
import ru.vtext.app.ui.library.BookList
import ru.vtext.app.ui.library.EditBookDialog
import ru.vtext.app.ui.library.SortButton
import ru.vtext.app.ui.library.rememberLibraryViewModel
import ru.vtext.app.ui.library.shareBooks

/**
 * Полный список личной полки: «все книги» или только то, что лежит
 * на устройстве. Управление книгой — как в «Библиотеке»: долгое нажатие
 * открывает шторку действий, у облачных книг есть кнопка скачивания.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyBooksListScreen(
    filter: String,
    onBack: () -> Unit,
    onOpenText: (String) -> Unit,
    onOpenAudio: (String) -> Unit,
) {
    val context = LocalContext.current
    val viewModel = rememberLibraryViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val onlyDevice = filter == "device"
    val onlyBase = filter == "base"
    val snackbarHostState = remember { SnackbarHostState() }

    var actionBook by remember { mutableStateOf<Book?>(null) }
    var editingBook by remember { mutableStateOf<Book?>(null) }
    var pendingDelete by remember { mutableStateOf<Book?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refresh()
        viewModel.openAfterDownload.collect { id ->
            viewModel.markOpened(id)
            onOpenText(id)
        }
    }
    LaunchedEffect(state.error) {
        val error = state.error ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(error)
        viewModel.dismissError()
    }

    val books = when {
        onlyBase -> state.myBooks.filter {
            it.cloudKey == ru.vtext.app.data.SCHOOL_LIBRARY_PUBLIC_KEY
        }
        onlyDevice -> state.myBooks.filter { it.id in state.onDevice }
        else -> state.myBooks
    }

    fun open(book: Book) {
        viewModel.markOpened(book.id)
        when {
            book.kind == BookKind.AUDIO -> onOpenAudio(book.id)
            state.isLocal(book) -> onOpenText(book.id)
            // Книги школьной базы читаются из памяти, без сохранения на диск.
            book.cloudKey == ru.vtext.app.data.SCHOOL_LIBRARY_PUBLIC_KEY ->
                viewModel.readFromCloud(book)
            else -> viewModel.downloadText(book, openWhenDone = true)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(
                            when {
                                onlyBase -> R.string.my_books_base
                                onlyDevice -> R.string.my_books_on_device
                                else -> R.string.my_books_all
                            },
                        ),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                },
                navigationIcon = {
                    CircleArrowButton(
                        onClick = onBack,
                        iconRes = R.drawable.ic_back_circle,
                        contentDescription = stringResource(R.string.back),
                    )
                },
                actions = {
                    SortButton(sort = state.sort, onSortChange = viewModel::setSort)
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
            state.loading && state.books.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            books.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.my_books_empty_list),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(32.dp),
                )
            }

            else -> Box(Modifier.fillMaxSize().padding(padding)) {
                BookList(
                    books = books,
                    positions = state.positions,
                    flags = state.flags,
                    selected = null,
                    preparing = state.preparing,
                    textDownloads = state.textDownloads,
                    audioDownloads = state.audioDownloads,
                    downloaded = state.downloaded,
                    onOpen = { id -> books.firstOrNull { it.id == id }?.let { open(it) } },
                    onDownload = { book ->
                        if (book.kind == BookKind.AUDIO) {
                            viewModel.downloadAudio(book.id)
                        } else {
                            viewModel.downloadText(book)
                        }
                    },
                    onCancelDownload = { book ->
                        if (book.kind == BookKind.AUDIO) {
                            viewModel.cancelAudioDownload(book.id)
                        } else {
                            viewModel.cancelTextDownload(book.id)
                        }
                    },
                    onLongPress = { actionBook = it },
                    onToggleSelection = {},
                    onAddToMyBooks = { viewModel.addToMyBooks(it) },
                )
            }
        }
    }

    actionBook?.let { book ->
        val flags = state.flagsOf(book)
        // Дорожки нужны облачным аудиокнигам: по ним считаем размер и прогресс.
        var actionTracks by remember(book.id) { mutableStateOf<List<AudioTrack>?>(null) }
        LaunchedEffect(book.id) {
            if (book.kind == BookKind.AUDIO && book.audioPublicKey != null) {
                actionTracks = viewModel.audioTracks(book.id)
            }
        }
        val bookDownloads = state.audioDownloads[book.id] ?: BookDownloads()
        BookActionsSheet(
            book = book,
            flags = flags,
            downloads = bookDownloads,
            tracks = actionTracks,
            textDownload = state.textDownloads[book.id],
            textDownloaded = state.isLocal(book),
            inMyBooks = state.isMine(book),
            showSelect = false,
            onDismiss = { actionBook = null },
            onSelect = {},
            onFavorite = {
                actionBook = null
                viewModel.toggleFavorite(book)
            },
            onMyBooks = {
                actionBook = null
                viewModel.toggleInMyBooks(book)
            },
            onRead = {
                actionBook = null
                viewModel.toggleStatus(book, ru.vtext.app.data.BookStatus.READ)
            },
            onShare = {
                actionBook = null
                shareBooks(context, listOf(book))
            },
            onDownload = { viewModel.downloadAudio(book.id) },
            onCancelDownload = { viewModel.cancelAudioDownload(book.id) },
            onRemoveDownload = { viewModel.removeAudioDownloads(book.id) },
            onTextDownload = { viewModel.downloadText(book) },
            onTextCancelDownload = { viewModel.cancelTextDownload(book.id) },
            onTextRemoveDownload = {
                actionBook = null
                viewModel.removeTextDownload(book)
            },
            onEdit = {
                actionBook = null
                editingBook = book
            },
            onDelete = {
                actionBook = null
                if (book.cloudKey == null) pendingDelete = book else viewModel.delete(book)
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
}
