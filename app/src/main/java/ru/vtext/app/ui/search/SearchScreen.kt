package ru.vtext.app.ui.search

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import ru.vtext.app.R
import ru.vtext.app.VtextApp
import ru.vtext.app.data.AuthorBaseStore
import ru.vtext.app.domain.model.Book
import ru.vtext.app.domain.model.BookKind
import ru.vtext.app.ui.components.BookCover
import ru.vtext.app.ui.components.RemotePortrait
import ru.vtext.app.ui.library.rememberLibraryViewModel
import ru.vtext.app.ui.reader.ReaderSearchField

/**
 * Поиск по библиотекам: книги пользователя (личная библиотека и каталог)
 * и справочник авторов с их произведениями.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onOpenText: (String) -> Unit,
    onOpenAudio: (String) -> Unit,
) {
    val viewModel = rememberLibraryViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val authorBase = remember {
        (context.applicationContext as VtextApp).container.authorsBase
    }
    val authorState by authorBase.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var authorHits by remember { mutableStateOf<List<AuthorBaseStore.AuthorHit>>(emptyList()) }
    var workHits by remember { mutableStateOf<List<AuthorBaseStore.WorkHit>>(emptyList()) }
    var searchingBase by remember { mutableStateOf(false) }
    var selectedAuthor by remember { mutableStateOf<AuthorBaseStore.AuthorHit?>(null) }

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
    LaunchedEffect(state.query, authorState.installed) {
        val query = state.query.trim()
        if (query.length < 2 || !authorState.installed) {
            authorHits = emptyList()
            workHits = emptyList()
            return@LaunchedEffect
        }
        delay(300)
        searchingBase = true
        try {
            authorHits = authorBase.searchAuthors(query)
            workHits = authorBase.searchWorks(query)
        } finally {
            searchingBase = false
        }
    }

    val results = state.searchBooks(state.query)
    val hasAny = results.isNotEmpty() || authorHits.isNotEmpty() || workHits.isNotEmpty()
    val unknownAuthor = stringResource(R.string.unknown_author)
    val listState = rememberLazyListState()

    // Новый запрос — список снова с начала. Ключ включает сами результаты:
    // LazyColumn при смене элементов восстанавливает позицию по ключу первого
    // видимого элемента, и без этого сброс «до» прихода результатов теряется.
    LaunchedEffect(state.query, authorHits, workHits) {
        runCatching { listState.scrollToItem(0) }
    }

    fun open(book: Book) {
        focusManager.clearFocus()
        viewModel.markOpened(book.id)
        when {
            book.kind == BookKind.AUDIO -> onOpenAudio(book.id)
            state.isLocal(book) -> onOpenText(book.id)
            else -> viewModel.downloadText(book, openWhenDone = true)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.tab_search),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ReaderSearchField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                placeholder = stringResource(R.string.search_hint),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            )
            when {
                state.query.isBlank() -> SearchHint(
                    text = stringResource(R.string.search_prompt),
                    modifier = Modifier.fillMaxSize(),
                )
                !hasAny && !searchingBase -> Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SearchHint(
                        text = stringResource(R.string.search_empty),
                        modifier = Modifier.weight(1f),
                    )
                    if (!authorState.installed) {
                        AuthorBaseHint(
                            state = authorState,
                            onDownload = { authorBase.download(scope) },
                            onCancel = { authorBase.cancel() },
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 4.dp,
                        bottom = 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (results.isNotEmpty()) {
                        item(key = "books_header") {
                            SearchSectionHeader(
                                text = stringResource(R.string.search_section_books),
                                count = results.size,
                            )
                        }
                        items(results, key = { "book_${it.id}" }) { book ->
                            SearchResultRow(book = book, onClick = { open(book) })
                        }
                    }
                    if (authorHits.isNotEmpty()) {
                        item(key = "authors_header") {
                            SearchSectionHeader(
                                text = stringResource(R.string.search_section_authors),
                                count = authorHits.size,
                            )
                        }
                        items(authorHits, key = { "author_${it.qid}" }) { author ->
                            AuthorResultRow(author = author, onClick = { selectedAuthor = author })
                        }
                    }
                    if (workHits.isNotEmpty()) {
                        item(key = "works_header") {
                            SearchSectionHeader(
                                text = stringResource(R.string.search_section_works),
                                count = workHits.size,
                            )
                        }
                        items(workHits, key = { "work_${it.qid}" }) { work ->
                            WorkResultRow(work = work, onClick = {
                                selectedAuthor = AuthorBaseStore.AuthorHit(
                                    qid = work.author,
                                    name = work.authorName ?: unknownAuthor,
                                    birth = null,
                                    death = null,
                                    citizenship = "",
                                    occupations = "",
                                    summary = "",
                                    image = "",
                                    ruwiki = "",
                                    pd = "",
                                )
                            })
                        }
                    }
                    if (!authorState.installed) {
                        item(key = "authors_base_hint") {
                            AuthorBaseHint(
                                state = authorState,
                                onDownload = { authorBase.download(scope) },
                                onCancel = { authorBase.cancel() },
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                    if (searchingBase) {
                        item(key = "searching") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }
        }
    }

    selectedAuthor?.let { author ->
        AuthorSheet(
            author = author,
            store = authorBase,
            onDismiss = { selectedAuthor = null },
        )
    }
}

@Composable
private fun SearchSectionHeader(text: String, count: Int) {
    Text(
        text = "$text · $count",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 4.dp),
    )
}

@Composable
private fun AuthorResultRow(author: AuthorBaseStore.AuthorHit, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (author.image.isNotBlank()) {
            RemotePortrait(
                url = author.image,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = author.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val details = buildList {
                if (author.birth != null || author.death != null) {
                    add("${author.birth ?: "?"}–${author.death ?: "?"}")
                }
                if (author.occupations.isNotBlank()) add(author.occupations)
            }.joinToString(" · ")
            if (details.isNotBlank()) {
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (author.summary.isNotBlank()) {
                Text(
                    text = author.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun WorkResultRow(work: AuthorBaseStore.WorkHit, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Text(
            text = work.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val details = buildList {
            work.year?.let { add(it.toString()) }
            work.authorName?.let { add(it) }
        }.joinToString(" · ")
        if (details.isNotBlank()) {
            Text(
                text = details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthorSheet(
    author: AuthorBaseStore.AuthorHit,
    store: AuthorBaseStore,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var card by remember(author.qid) { mutableStateOf(author) }
    var works by remember(author.qid) { mutableStateOf<List<AuthorBaseStore.WorkHit>>(emptyList()) }
    var totalWorks by remember(author.qid) { mutableStateOf(0) }
    LaunchedEffect(author.qid) {
        store.author(author.qid)?.let { card = it }
        totalWorks = store.worksCount(author.qid)
        works = store.worksOf(author.qid)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (card.image.isNotBlank()) {
                    RemotePortrait(
                        url = card.image,
                        contentDescription = card.name,
                        modifier = Modifier.size(72.dp),
                    )
                    Spacer(Modifier.width(16.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(text = card.name, style = MaterialTheme.typography.headlineSmall)
                    val details = buildList {
                        if (card.birth != null || card.death != null) {
                            add("${card.birth ?: "?"}–${card.death ?: "?"}")
                        }
                        if (card.citizenship.isNotBlank()) add(card.citizenship)
                        if (card.occupations.isNotBlank()) add(card.occupations)
                    }.joinToString(" · ")
                    if (details.isNotBlank()) {
                        Text(
                            text = details,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            if (card.pd == "pd") {
                SearchBadge(
                    text = stringResource(R.string.author_public_domain),
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (card.summary.isNotBlank()) {
                Text(
                    text = card.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            if (card.ruwiki.isNotBlank()) {
                TextButton(
                    onClick = {
                        val title = card.ruwiki.replace(' ', '_')
                        val url = "https://ru.wikipedia.org/wiki/" + Uri.encode(title)
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(stringResource(R.string.author_open_wikipedia))
                }
            }
            if (works.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.author_works, totalWorks),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                if (totalWorks > works.size) {
                    Text(
                        text = stringResource(R.string.author_works_shown, works.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                works.forEach { work ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = work.year?.toString() ?: "—",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(44.dp),
                        )
                        Text(
                            text = work.title,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthorBaseHint(
    state: AuthorBaseStore.State,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.search_authors_missing),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (state.downloading) {
                Text(
                    text = stringResource(
                        R.string.authors_base_downloading,
                        (state.progress * 100).toInt(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            } else {
                state.error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                TextButton(onClick = onDownload) {
                    Text(stringResource(R.string.search_authors_download))
                }
            }
        }
    }
}

@Composable
private fun SearchHint(text: String, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}

@Composable
private fun SearchResultRow(book: Book, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(
            book = book,
            modifier = Modifier.width(56.dp).height(84.dp),
            corner = 6.dp,
            showFormat = false,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = book.author ?: stringResource(R.string.unknown_author),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchBadge(
                    text = stringResource(
                        if (book.kind == BookKind.AUDIO) R.string.kind_audio
                        else R.string.kind_text,
                    ),
                )
                if (book.cloudKey != null) {
                    SearchBadge(text = stringResource(R.string.cloud_badge))
                } else if (book.audioPublicKey == null) {
                    SearchBadge(text = stringResource(R.string.device_badge))
                }
                if (book.kind == BookKind.AUDIO) {
                    Icon(
                        Icons.Default.Headphones,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchBadge(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}
