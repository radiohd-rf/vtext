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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import ru.vtext.app.R
import ru.vtext.app.VtextApp
import ru.vtext.app.data.AuthorApi
import ru.vtext.app.ui.components.CircleArrowButton
import ru.vtext.app.ui.components.RemotePortrait

/**
 * Страница автора: портрет, годы, статья, список произведений.
 * Произведение открывается отдельной страницей, автор открывается из неё.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthorScreen(
    qid: String,
    onBack: () -> Unit,
    onOpenWork: (String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember {
        (context.applicationContext as VtextApp).container.authorApi
    }
    var card by remember(qid) { mutableStateOf<AuthorApi.AuthorHit?>(null) }
    var works by remember(qid) { mutableStateOf<List<AuthorApi.WorkHit>>(emptyList()) }
    var total by remember(qid) { mutableIntStateOf(0) }
    var loading by remember(qid) { mutableStateOf(true) }
    var worksLoading by remember(qid) { mutableStateOf(false) }

    LaunchedEffect(qid) {
        // Карточку показываем, как только пришли данные о человеке; список
        // произведений (SPARQL + пачки сущностей) догружается отдельно.
        val loaded = store.author(qid)
        card = loaded
        loading = false
        if (loaded != null) {
            worksLoading = true
            coroutineScope {
                val countJob = async { store.worksCount(qid) }
                val listJob = async { store.worksOf(qid) }
                total = countJob.await()
                works = listJob.await()
            }
            worksLoading = false
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.author_page_title),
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
            card == null -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.data_load_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> AuthorContent(
                card = card!!,
                works = works,
                total = total,
                worksLoading = worksLoading,
                onOpenWork = onOpenWork,
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        }
    }
}

@Composable
private fun AuthorContent(
    card: AuthorApi.AuthorHit,
    works: List<AuthorApi.WorkHit>,
    total: Int,
    worksLoading: Boolean,
    onOpenWork: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (card.image.isNotBlank()) {
                    RemotePortrait(
                        url = card.image,
                        contentDescription = card.name,
                        modifier = Modifier.size(96.dp),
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
        }
        if (card.pd == "pd") {
            item(key = "pd") {
                Text(
                    text = stringResource(R.string.author_public_domain),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (card.summary.isNotBlank()) {
            item(key = "summary") {
                Text(
                    text = card.summary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (card.ruwiki.isNotBlank()) {
            item(key = "wiki") {
                TextButton(
                    onClick = {
                        val title = card.ruwiki.replace(' ', '_')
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
        if (worksLoading && works.isEmpty()) {
            item(key = "works_loading") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
        }
        if (works.isNotEmpty()) {
            item(key = "works_header") {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        text = stringResource(R.string.author_works, total),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (total > works.size) {
                        Text(
                            text = stringResource(R.string.author_works_shown, works.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(works, key = { "work_${it.qid}" }) { work ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenWork(work.qid) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = work.year?.toString() ?: "—",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(48.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = work.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (work.genre.isNotBlank()) {
                            Text(
                                text = work.genre,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
