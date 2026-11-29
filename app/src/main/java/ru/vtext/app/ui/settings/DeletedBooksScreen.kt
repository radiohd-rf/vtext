package ru.vtext.app.ui.settings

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ru.vtext.app.R
import ru.vtext.app.VtextApp
import ru.vtext.app.data.CloudTombstone

/** Отдельный экран удалённых книг одной облачной библиотеки. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeletedBooksScreen(publicKey: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val cloud = (context.applicationContext as VtextApp).container.cloudLibrary
    val tombstones by cloud.tombstones.collectAsStateWithLifecycle()
    val connections by cloud.connections.collectAsStateWithLifecycle()
    val list = remember(tombstones, publicKey) {
        tombstones.filter { it.publicKey == publicKey }
    }
    val connectionName = connections.firstOrNull { it.publicKey == publicKey }?.name.orEmpty()

    var availability by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var restoring by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun loadAvailability() {
        loading = true
        try {
            val available = cloud.availablePaths(setOf(publicKey))[publicKey].orEmpty()
            availability = list.associate { it.key() to (it.path in available) }
        } finally {
            loading = false
        }
    }

    LaunchedEffect(publicKey) { loadAvailability() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.deleted_books_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                loading && list.isEmpty() -> CircularProgressIndicator(
                    Modifier.align(Alignment.Center),
                )
                list.isEmpty() -> Text(
                    text = stringResource(R.string.deleted_books_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (connectionName.isNotBlank()) {
                        item {
                            Text(
                                text = connectionName,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        }
                    }
                    items(list, key = { it.key() }) { item ->
                        val key = item.key()
                        val available = availability[key] == true
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(
                                    if (available) R.string.deleted_book_available
                                    else R.string.deleted_book_missing,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (available) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (available) {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                error = null
                                                restoring = key
                                                try {
                                                    val result = cloud.restore(item)
                                                    if (result.isFailure) {
                                                        error = result.exceptionOrNull()?.message
                                                            ?: "Не удалось вернуть книгу"
                                                    } else {
                                                        availability = availability - key
                                                    }
                                                } finally {
                                                    restoring = null
                                                }
                                            }
                                        },
                                        enabled = restoring == null,
                                    ) {
                                        if (restoring == key) {
                                            CircularProgressIndicator(
                                                Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Text(stringResource(R.string.deleted_book_restore))
                                        }
                                    }
                                } else {
                                    TextButton(
                                        onClick = {
                                            cloud.removeTombstone(item.publicKey, item.path)
                                            availability = availability - key
                                        },
                                        enabled = restoring == null,
                                    ) {
                                        Text(stringResource(R.string.deleted_book_remove))
                                    }
                                }
                            }
                            error?.let { message ->
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

private fun CloudTombstone.key(): String = "$publicKey\n$path"
