package ru.vtext.app.ui.audio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ru.vtext.app.R
import ru.vtext.app.ui.components.CircleArrowButton
import ru.vtext.app.VtextApp
import ru.vtext.app.data.AudioPlayerSettingsStore

/** Настройки плеера аудиокниг: перемотка и занятое место. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerSettingsScreen(
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit = {},
) {
    val context = LocalContext.current
    val container = (context.applicationContext as VtextApp).container
    val store = container.audioPlayerSettings
    val backSkip by store.backSkipMs.collectAsStateWithLifecycle()
    val forwardSkip by store.forwardSkipMs.collectAsStateWithLifecycle()
    var totalBytes by remember { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()

    // Пересчитываем при каждом возврате на экран: после удаления на «Освободить
    // место» цифра должна обновиться.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch {
            totalBytes = runCatching {
                container.audioDownloads.downloadedBooks().sumOf { it.bytes } +
                    container.repository.readCacheEntries().sumOf { it.bytes }
            }.getOrDefault(0L)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.player_settings_title)) },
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(
                text = stringResource(R.string.player_settings_rewind_section),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            SkipStepper(
                label = stringResource(R.string.player_settings_back),
                valueMs = backSkip,
                onChange = store::setBackSkip,
            )
            Spacer(Modifier.height(10.dp))
            SkipStepper(
                label = stringResource(R.string.player_settings_forward),
                valueMs = forwardSkip,
                onChange = store::setForwardSkip,
            )
            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.player_settings_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(28.dp))
            Text(
                text = stringResource(R.string.storage_section),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                onClick = onOpenDownloads,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.storage_free_up),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (totalBytes > 0L) {
                        Text(
                            text = formatBytes(totalBytes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Строка «Назад · 15 сек · − / +»: шаг 5 секунд, диапазон 5…120. */
@Composable
private fun SkipStepper(
    label: String,
    valueMs: Int,
    onChange: (Int) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${valueMs / 1000} " + stringResource(R.string.player_settings_seconds),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = { onChange(valueMs - AudioPlayerSettingsStore.STEP_MS) },
                enabled = valueMs > AudioPlayerSettingsStore.MIN_SKIP_MS,
                colors = IconButtonDefaults.iconButtonColors(
                    disabledContentColor = MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Icon(
                    Icons.Default.Remove,
                    contentDescription = stringResource(R.string.player_settings_less),
                )
            }
            IconButton(
                onClick = { onChange(valueMs + AudioPlayerSettingsStore.STEP_MS) },
                enabled = valueMs < AudioPlayerSettingsStore.MAX_SKIP_MS,
                colors = IconButtonDefaults.iconButtonColors(
                    disabledContentColor = MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = stringResource(R.string.player_settings_more),
                )
            }
        }
    }
}
