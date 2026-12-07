package ru.vtext.app.ui.book

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.vtext.app.R
import ru.vtext.app.data.SCHOOL_LIBRARY_PUBLIC_KEY
import ru.vtext.app.domain.model.BookKind
import ru.vtext.app.ui.components.BookCover
import ru.vtext.app.ui.components.CircleArrowButton
import ru.vtext.app.ui.library.rememberLibraryViewModel

/**
 * Превью книги: постер, название, автор, описание и кнопка запуска.
 *
 * Открывается тапом по карточке в «Личной библиотеке» и в результатах поиска,
 * в том числе для книг встроенной школьной базы. Само чтение начинается
 * с кнопки «Читать»: при необходимости книга сначала скачивается.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookPreviewScreen(
    bookId: String,
    onBack: () -> Unit,
    onReadText: (String) -> Unit,
    onListenAudio: (String) -> Unit,
) {
    val viewModel = rememberLibraryViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val book = state.books.firstOrNull { it.id == bookId }
    val download = state.textDownloads[bookId]

    LaunchedEffect(bookId) {
        viewModel.openAfterDownload.collect { id ->
            if (id == bookId) onReadText(id)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.book_preview_title),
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
                    val target = book
                    if (target != null && target.cloudKey != null) {
                        val inMine = state.flags[target.id]?.inMyBooks == true
                        val local = state.isLocal(target)
                        val downloading = state.textDownloads[target.id] != null
                        when {
                            !inMine -> IconButton(onClick = { viewModel.addToMyBooks(target) }) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = stringResource(R.string.book_preview_add),
                                )
                            }
                            downloading -> IconButton(onClick = {}) {
                                CircularProgressIndicator(
                                    modifier = Modifier.height(20.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                            !local -> IconButton(onClick = { viewModel.downloadText(target) }) {
                                Icon(
                                    Icons.Default.Download,
                                    contentDescription = stringResource(R.string.book_preview_download),
                                )
                            }
                            else -> Icon(
                                Icons.Default.Check,
                                contentDescription = stringResource(R.string.book_preview_downloaded),
                                modifier = Modifier.padding(end = 16.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        when {
            book == null && state.loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            book == null -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.data_load_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top,
            ) {
                Spacer(Modifier.height(12.dp))
                BookCover(
                    book = book,
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .aspectRatio(2f / 3f),
                    corner = 12.dp,
                    showTitleFallback = true,
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                book.author?.takeIf { it.isNotBlank() }?.let { author ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = author,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                book.description?.takeIf { it.isNotBlank() }?.let { description ->
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(28.dp))
                when {
                    state.reading == book.id -> {
                        CircularProgressIndicator()
                    }
                    download?.failed == true -> {
                        Text(
                            text = download.error ?: stringResource(R.string.data_load_error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { startReading(viewModel, state, book, onReadText, onListenAudio) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.book_preview_retry))
                        }
                    }
                    download != null -> {
                        val percent = download.progress
                        if (percent != null) {
                            Text(
                                text = stringResource(R.string.book_preview_downloading, percent),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { percent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            CircularProgressIndicator()
                        }
                    }
                    else -> {
                        Button(
                            onClick = { startReading(viewModel, state, book, onReadText, onListenAudio) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(
                                    if (book.kind == BookKind.AUDIO) R.string.book_preview_listen
                                    else R.string.book_preview_read,
                                ),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

private fun startReading(
    viewModel: ru.vtext.app.ui.library.LibraryViewModel,
    state: ru.vtext.app.ui.library.LibraryUiState,
    book: ru.vtext.app.domain.model.Book,
    onReadText: (String) -> Unit,
    onListenAudio: (String) -> Unit,
) {
    viewModel.markOpened(book.id)
    // Книга школьной базы читается из памяти: на диск не сохраняется,
    // на полку попадает только по кнопке «+».
    if (book.cloudKey == SCHOOL_LIBRARY_PUBLIC_KEY) {
        if (state.isLocal(book)) {
            onReadText(book.id)
        } else {
            viewModel.readFromCloud(book)
        }
        return
    }
    when {
        book.kind == BookKind.AUDIO -> onListenAudio(book.id)
        state.isLocal(book) -> onReadText(book.id)
        else -> viewModel.downloadText(book, openWhenDone = true)
    }
}
