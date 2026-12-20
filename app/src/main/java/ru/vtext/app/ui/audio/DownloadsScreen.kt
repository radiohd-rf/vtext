package ru.vtext.app.ui.audio

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.vtext.app.R
import ru.vtext.app.VtextApp
import ru.vtext.app.data.AudioDownloadManager
import ru.vtext.app.data.BookRepository
import ru.vtext.app.ui.components.CircleArrowButton

/**
 * «Освободить место»: скачанные аудиокниги и кэш книг, прочитанных из памяти
 * (EPUB во временной папке). Показывает, сколько занимает каждая запись,
 * и удаляет по одной или всё сразу.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as VtextApp).container
    val downloads = container.audioDownloads
    val repository = container.repository
    val scope = rememberCoroutineScope()

    var audioBooks by remember {
        mutableStateOf<List<AudioDownloadManager.DownloadedBook>?>(null)
    }
    var cachedReads by remember {
        mutableStateOf<List<BookRepository.CachedRead>?>(null)
    }
    var pendingAudio by remember { mutableStateOf<AudioDownloadManager.DownloadedBook?>(null) }
    var pendingRead by remember { mutableStateOf<BookRepository.CachedRead?>(null) }
    var confirmAll by remember { mutableStateOf(false) }

    suspend fun reload() {
        audioBooks = downloads.downloadedBooks()
        cachedReads = repository.readCacheEntries()
    }

    LaunchedEffect(Unit) { reload() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.downloads_title)) },
                navigationIcon = {
                    CircleArrowButton(
                        onClick = onBack,
                        iconRes = R.drawable.ic_back_circle,
                        contentDescription = stringResource(R.string.back),
                    )
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        val audio = audioBooks
        val reads = cachedReads
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                audio == null || reads == null -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
                audio.isEmpty() && reads.isEmpty() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.downloads_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    LazyColumn(Modifier.weight(1f)) {
                        if (audio.isNotEmpty()) {
                            item(key = "section_audio") {
                                SectionHeader(stringResource(R.string.downloads_section_audio))
                            }
                            items(audio, key = { "audio_${it.bookId}" }) { book ->
                                StorageRow(
                                    title = book.title,
                                    coverPath = book.coverPath,
                                    details = stringResource(
                                        R.string.downloads_row_details,
                                        book.tracks,
                                        formatBytes(book.bytes),
                                    ),
                                    isAudio = true,
                                    onDelete = { pendingAudio = book },
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                        if (reads.isNotEmpty()) {
                            item(key = "section_reads") {
                                SectionHeader(stringResource(R.string.downloads_section_reads))
                            }
                            items(reads, key = { "read_${it.bookId}" }) { entry ->
                                StorageRow(
                                    title = entry.title,
                                    coverPath = entry.coverPath,
                                    details = stringResource(
                                        R.string.downloads_read_details,
                                        formatBytes(entry.bytes),
                                    ),
                                    isAudio = false,
                                    onDelete = { pendingRead = entry },
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                    val total = audio.sumOf { it.bytes } + reads.sumOf { it.bytes }
                    Button(
                        onClick = { confirmAll = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.downloads_delete_all,
                                formatBytes(total),
                            ),
                        )
                    }
                }
            }
        }
    }

    pendingAudio?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingAudio = null },
            title = { Text(stringResource(R.string.downloads_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.downloads_delete_message,
                        book.title,
                        formatBytes(book.bytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingAudio = null
                    scope.launch {
                        downloads.removeAll(book.bookId)
                        reload()
                    }
                }) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAudio = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingRead?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingRead = null },
            title = { Text(stringResource(R.string.downloads_read_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.downloads_read_delete_message,
                        entry.title,
                        formatBytes(entry.bytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRead = null
                    scope.launch {
                        repository.deleteReadCache(entry.bookId)
                        reload()
                    }
                }) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRead = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (confirmAll) {
        val total = (audioBooks.orEmpty().sumOf { it.bytes } +
            cachedReads.orEmpty().sumOf { it.bytes })
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(stringResource(R.string.downloads_delete_all_title)) },
            text = {
                Text(
                    stringResource(R.string.downloads_delete_all_message, formatBytes(total)),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmAll = false
                    scope.launch {
                        audioBooks.orEmpty().forEach { downloads.removeAll(it.bookId) }
                        repository.clearReadCache()
                        reload()
                    }
                }) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmAll = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 2.dp),
    )
}

@Composable
private fun StorageRow(
    title: String,
    coverPath: String?,
    details: String,
    isAudio: Boolean,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onDelete)
            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(coverPath, isAudio)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Default.Delete,
                contentDescription = stringResource(R.string.delete),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun Cover(path: String?, isAudio: Boolean) {
    val bitmap = remember(path) {
        path?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 58.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                if (isAudio) Icons.Default.Headphones
                else Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
