package ru.vtext.app.ui.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Calendar
import ru.vtext.app.R
import ru.vtext.app.data.Annotation
import ru.vtext.app.data.AnnotationKind

/**
 * Лист «Цитаты и заметки»: поиск, фильтры по типу, переход к месту, шаринг и удаление.
 * У каждой записи видно, когда она сделана и на каком месте книги.
 */
@Composable
fun AnnotationsScreen(
    annotations: List<Annotation>,
    initialTab: AnnotationKind,
    percentOf: (Annotation) -> Int = { -1 },
    onBack: () -> Unit,
    onOpen: (Annotation) -> Unit,
    onDelete: (Annotation) -> Unit,
) {
    val context = LocalContext.current
    var filter by remember {
        mutableStateOf<AnnotationKind?>(if (initialTab == AnnotationKind.NOTE) AnnotationKind.NOTE else null)
    }
    var query by remember { mutableStateOf("") }

    val quotes = annotations.count { it.kind == AnnotationKind.QUOTE }
    val notes = annotations.count { it.kind == AnnotationKind.NOTE }

    val visible = remember(annotations, filter, query) {
        val needle = query.trim().lowercase()
        annotations
            .filter { filter == null || it.kind == filter }
            .filter { annotation ->
                needle.isEmpty() ||
                    annotation.text.lowercase().contains(needle) ||
                    annotation.note.lowercase().contains(needle)
            }
            .sortedByDescending { it.createdAt }
    }

    Surface(
        // Фон тянется под строку состояния: отступ даём содержимому, иначе
        // над шапкой остаётся полоса чужого (затемнённого) фона.
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
                Text(
                    text = stringResource(R.string.reader_annotations),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(48.dp))
            }

            // Поиск по цитатам и заметкам.
            ReaderSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.annotations_search_hint),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )

            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = filter == null,
                        onClick = { filter = null },
                        label = { Text("${stringResource(R.string.annotations_all)} ${annotations.size}") },
                        colors = FilterChipDefaults.filterChipColors(),
                    )
                    FilterChip(
                        selected = filter == AnnotationKind.QUOTE,
                        onClick = { filter = AnnotationKind.QUOTE },
                        label = { Text("${stringResource(R.string.annotations_quotes)} $quotes") },
                    )
                    FilterChip(
                        selected = filter == AnnotationKind.NOTE,
                        onClick = { filter = AnnotationKind.NOTE },
                        label = { Text("${stringResource(R.string.annotations_notes)} $notes") },
                    )
                }
            }

            if (visible.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(
                            when {
                                query.isNotBlank() -> R.string.annotations_nothing_found
                                filter == AnnotationKind.QUOTE -> R.string.annotations_quotes_empty
                                filter == AnnotationKind.NOTE -> R.string.annotations_notes_empty
                                else -> R.string.annotations_notes_empty
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(32.dp),
                    )
                }
            } else {
                LazyColumn(
                    Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                ) {
                    items(visible, key = { it.id }) { annotation ->
                        AnnotationRow(
                            annotation = annotation,
                            percent = percentOf(annotation),
                            onClick = { onOpen(annotation) },
                            onShare = { sharePlainText(context, annotation.text) },
                            onCopy = { copyPlainText(context, annotation.text) },
                            onDelete = { onDelete(annotation) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

/** Метка «PDF»: пометка сделана в оригинале, а не в тексте книги. */
@Composable
internal fun PdfSourceBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = "PDF",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun AnnotationRow(
    annotation: Annotation,
    percent: Int,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 4.dp, top = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            Modifier
                .weight(1f)
                .clickable(onClick = onClick)
                .padding(bottom = 12.dp),
        ) {
            // Сверху — выделенный текст, под ним — заметка пользователя.
            Text(
                text = annotation.text,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
            if (annotation.kind == AnnotationKind.NOTE && annotation.note.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = annotation.note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Метка «PDF» стоит слева от даты: сразу видно, что пометка
                // сделана в оригинале, а не в тексте книги.
                if (annotation.page >= 0) {
                    PdfSourceBadge()
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = formatAnnotationDate(annotation.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (percent in 0..100) {
                    Text(
                        text = " · $percent%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (annotation.page >= 0) {
                    Text(
                        text = " · " + stringResource(
                            R.string.pdf_page_number,
                            annotation.page + 1,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.annotation_actions),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.annotations_copy)) },
                    onClick = {
                        menu = false
                        onCopy()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.annotations_share)) },
                    onClick = {
                        menu = false
                        onShare()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.delete)) },
                    onClick = {
                        menu = false
                        onDelete()
                    },
                )
            }
        }
    }
}

/** «сегодня», «вчера», «N дн. назад», иначе дата «12.11.26». */
internal fun formatAnnotationDate(
    createdAt: Long,
    now: Long = System.currentTimeMillis(),
): String {
    if (createdAt <= 0L) return ""
    val zone = java.util.TimeZone.getDefault()
    val today = Calendar.getInstance(zone).apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val day = Calendar.getInstance(zone).apply {
        timeInMillis = createdAt
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val days = ((today - day) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "сегодня"
        days == 1 -> "вчера"
        days < 7 -> "$days дн. назад"
        else -> {
            val calendar = Calendar.getInstance(zone).apply { timeInMillis = createdAt }
            val d = calendar.get(Calendar.DAY_OF_MONTH)
            val m = calendar.get(Calendar.MONTH) + 1
            val y = calendar.get(Calendar.YEAR) % 100
            "%02d.%02d.%02d".format(d, m, y)
        }
    }
}

internal fun sharePlainText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, null))
}

internal fun copyPlainText(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText(null, text))
}

/** Экран новой заметки: слева «←», справа галочка, заголовок по центру. */
@Composable
fun NoteEditorScreen(
    quoted: String,
    text: String,
    onTextChange: (String) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onCancel) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
                Text(
                    text = stringResource(R.string.note_new_title),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onSave) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = stringResource(R.string.save),
                    )
                }
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp),
            ) {
                Text(
                    text = quoted,
                    style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
                    placeholder = { Text(stringResource(R.string.note_hint)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                )
            }
        }
    }
}
