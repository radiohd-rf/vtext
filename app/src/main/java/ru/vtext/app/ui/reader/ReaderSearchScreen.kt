package ru.vtext.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ru.vtext.app.R
import ru.vtext.app.ui.components.CircleArrowButton

/**
 * Поле поиска читалки — одно на страницу поиска и на блокнот: одинаковые
 * скругление, рамка, иконки и цвета, чтобы экраны не выглядели разными.
 */
@Composable
fun ReaderSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = if (focusRequester != null) {
            modifier.focusRequester(focusRequester)
        } else {
            modifier
        },
        placeholder = {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        singleLine = true,
        leadingIcon = {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(
                        Icons.Default.Clear,
                        contentDescription = stringResource(R.string.clear_search),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        shape = MaterialTheme.shapes.large,
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = keyboardActions,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            cursorColor = MaterialTheme.colorScheme.primary,
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}

/**
 * Полноэкранный поиск по книге: поле ввода сверху, результаты по мере ввода.
 * Каждый результат — глава, сниппет с подсветкой совпадения и процент книги.
 */
@Composable
fun ReaderSearchOverlay(
    items: List<ReaderItem>,
    chapters: List<String>,
    colors: ReaderColors,
    onClose: () -> Unit,
    onOpen: (ReaderSearchHit) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ReaderSearchHit>>(emptyList()) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(120)
        runCatching { focusRequester.requestFocus() }
    }

    // При закрытии поиска убираем клавиатуру: поле исчезает из композиции,
    // и без этого IME остаётся висеть поверх читалки.
    DisposableEffect(Unit) {
        onDispose { keyboard?.hide() }
    }

    LaunchedEffect(query, items) {
        val value = query
        if (value.trim().length < 2) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        results = withContext(Dispatchers.Default) {
            ReaderSearch.search(items, chapters, value)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.background,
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
                CircleArrowButton(
                    onClick = onClose,
                    iconRes = R.drawable.ic_back_circle,
                    contentDescription = stringResource(R.string.back),
                    tint = colors.muted,
                )
                Text(
                    text = stringResource(R.string.reader_search_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.text,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(48.dp))
            }
            ReaderSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.reader_search_hint),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                focusRequester = focusRequester,
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            )
            Spacer(Modifier.height(8.dp))

            when {
                query.trim().length < 2 -> Hint(colors, stringResource(R.string.reader_search_prompt))
                results.isEmpty() -> Hint(colors, stringResource(R.string.reader_search_nothing))
                else -> {
                    Text(
                        text = stringResource(R.string.reader_search_found, results.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.muted,
                        modifier = Modifier.padding(start = 20.dp, bottom = 4.dp),
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                    ) {
                        items(results, key = { "${it.itemIndex}" }) { hit ->
                            SearchResultRow(
                                hit = hit,
                                colors = colors,
                                onClick = {
                                    keyboard?.hide()
                                    onOpen(hit)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(colors: ReaderColors, text: String) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SearchResultRow(
    hit: ReaderSearchHit,
    colors: ReaderColors,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = hit.chapterTitle,
                style = MaterialTheme.typography.labelLarge,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${hit.percent}%",
                style = MaterialTheme.typography.labelMedium,
                color = colors.muted,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = highlighted(hit, colors),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.text,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun highlighted(hit: ReaderSearchHit, colors: ReaderColors) = buildAnnotatedString {
    val end = (hit.matchStart + hit.matchLength).coerceAtMost(hit.snippet.length)
    if (hit.matchStart !in 0 until end) {
        append(hit.snippet)
        return@buildAnnotatedString
    }
    append(hit.snippet.substring(0, hit.matchStart))
    withStyle(SpanStyle(background = colors.mark, fontWeight = FontWeight.SemiBold)) {
        append(hit.snippet.substring(hit.matchStart, end))
    }
    append(hit.snippet.substring(end))
}
