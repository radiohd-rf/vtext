package ru.vtext.app.ui.authors

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.dp
import ru.vtext.app.R
import ru.vtext.app.VtextApp
import ru.vtext.app.data.AuthorApi
import ru.vtext.app.ui.components.CircleArrowButton
import ru.vtext.app.ui.components.RemotePortrait

/**
 * Страница произведения: название, год, жанр, автор (переход на его страницу),
 * описание и ссылка на статью в Википедии.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkScreen(
    qid: String,
    onBack: () -> Unit,
    onOpenAuthor: (String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember {
        (context.applicationContext as VtextApp).container.authorApi
    }
    var work by remember(qid) { mutableStateOf<AuthorApi.WorkHit?>(null) }
    var author by remember(qid) { mutableStateOf<AuthorApi.AuthorHit?>(null) }
    var loading by remember(qid) { mutableStateOf(true) }

    LaunchedEffect(qid) {
        val loaded = store.work(qid)
        work = loaded
        loading = false
        loaded?.author?.takeIf { it.isNotBlank() }?.let { authorId ->
            author = store.author(authorId)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.work_page_title),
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        when {
            loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            work == null -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.data_load_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> WorkContent(
                work = work!!,
                author = author,
                onOpenAuthor = onOpenAuthor,
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        }
    }
}

@Composable
private fun WorkContent(
    work: AuthorApi.WorkHit,
    author: AuthorApi.AuthorHit?,
    onOpenAuthor: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "title") {
            Column {
                Text(text = work.title, style = MaterialTheme.typography.headlineSmall)
                val details = buildList {
                    work.year?.let { add(it.toString()) }
                    if (work.genre.isNotBlank()) add(work.genre)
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
        if (work.author.isNotBlank()) {
            item(key = "author") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenAuthor(work.author) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val image = author?.image.orEmpty()
                    if (image.isNotBlank()) {
                        RemotePortrait(
                            url = image,
                            contentDescription = null,
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = author?.name ?: work.authorName.orEmpty()
                                .ifBlank { stringResource(R.string.unknown_author) },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = stringResource(R.string.work_author_link),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        if (work.description.isNotBlank()) {
            item(key = "description") {
                Text(
                    text = work.description,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (work.ruwiki.isNotBlank()) {
            item(key = "wiki") {
                TextButton(
                    onClick = {
                        val title = work.ruwiki.replace(' ', '_')
                        val url = "https://ru.wikipedia.org/wiki/" + android.net.Uri.encode(title)
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(url),
                            ),
                        )
                    },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(stringResource(R.string.author_open_wikipedia))
                }
            }
        }
    }
}
