package ru.vtext.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ru.vtext.app.BuildConfig
import ru.vtext.app.R
import ru.vtext.app.ui.components.CircleArrowButton
import ru.vtext.app.VtextApp
import ru.vtext.app.data.PlaybackSettingsStore
import ru.vtext.app.data.ThemeMode
import ru.vtext.app.tts.EngineState
import ru.vtext.app.tts.ModelStatus
import ru.vtext.app.tts.NeuralModel
import ru.vtext.app.tts.SileroVoice
import ru.vtext.app.tts.TtsEngineType
import ru.vtext.app.tts.VoiceGender
import ru.vtext.app.tts.VoiceInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit = {}, showBack: Boolean = true) {
    val context = LocalContext.current
    val container = (context.applicationContext as VtextApp).container
    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            container.ttsManager,
            container.playback,
            container.playbackSettings,
            container.appearance,
            container.updates,
            container.cloudLibrary,
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val update by viewModel.updateState.collectAsStateWithLifecycle()
    var modelPrompt by remember { mutableStateOf(false) }
    var showAddCloud by remember { mutableStateOf(false) }
    var showOcrProbe by remember { mutableStateOf(false) }
    var pendingDisconnect by remember { mutableStateOf<ru.vtext.app.data.CloudConnection?>(null) }
    val cloudConnections by viewModel.cloudConnections.collectAsStateWithLifecycle()
    val cloudSyncStates by viewModel.cloudSyncStates.collectAsStateWithLifecycle()
    val cloudConnectedTick by viewModel.cloudConnectedTick.collectAsStateWithLifecycle()
    val cloudConnecting by viewModel.cloudConnecting.collectAsStateWithLifecycle()
    val cloudLinkError by viewModel.cloudLinkError.collectAsStateWithLifecycle()
    // Успешное подключение закрывает шторку добавления.
    LaunchedEffect(cloudConnectedTick) {
        if (cloudConnectedTick > 0) showAddCloud = false
    }
    val modelPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importModel(NeuralModel.DEFAULT_SILERO.id, uri)
        } else {
            // Файл не выбран — остаёмся на системном TTS.
            viewModel.selectEngine(TtsEngineType.SYSTEM)
        }
    }
    val engineTitle = stringResource(R.string.engine_title)
    val neuralLoading = stringResource(R.string.neural_loading)
    val neuralUnavailable = stringResource(R.string.neural_unavailable)

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    if (showBack) {
                        CircleArrowButton(
                            onClick = onBack,
                            iconRes = R.drawable.ic_back_circle,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                Modifier.fillMaxHeight().widthIn(max = 760.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                appearanceSection(state, viewModel, context)
                cloudLibrariesSection(
                    context = context,
                    connections = cloudConnections,
                    syncStates = cloudSyncStates,
                    onAdd = { showAddCloud = true },
                    onDisconnect = { pendingDisconnect = it },
                )
                sectionHeader(engineTitle)
                items(TtsEngineType.entries, key = { it.id }) { type ->
                    EngineRow(
                        type = type,
                        selected = state.engineType == type,
                        onClick = {
                            val model = state.neural.stateOf(NeuralModel.DEFAULT_SILERO)
                            if (type == TtsEngineType.SILERO && model?.status != ModelStatus.READY) {
                                modelPrompt = true
                            } else {
                                viewModel.selectEngine(type)
                            }
                        },
                    )
                }

                item {
                    Text(
                        text = stringResource(R.string.voice_preview_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            if (state.engineType != TtsEngineType.SYSTEM) {
                when (state.engineState) {
                    EngineState.INITIALIZING -> if (!state.neural.usingSystemFallback) item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = neuralLoading,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                    EngineState.ERROR -> item {
                        Text(
                            text = neuralUnavailable,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                    EngineState.READY -> Unit
                }
            }

            when (state.engineType) {
                TtsEngineType.SYSTEM -> systemVoicesSection(state, viewModel, context)
                TtsEngineType.SILERO -> sileroVoicesSection(state, viewModel, context)
            }

            voiceTuningSection(state, viewModel, context)

            if (state.engineType == TtsEngineType.SILERO) {
                sileroDictionarySection(state, viewModel, context)
            }

            ocrModelsSection(context)

            authorBaseSection(context)

            aboutSection(
                context = context,
                version = BuildConfig.VERSION_NAME,
                update = update,
                onCheck = viewModel::checkUpdates,
                onDownload = viewModel::downloadUpdate,
                onInstall = {
                    viewModel.downloadedUpdate()?.let { installUpdate(context, it) }
                },
            )

            // Служебная проба OCR: только в debug-сборке.
            if (BuildConfig.DEBUG) {
                item(key = "ocr_probe") {
                    SettingsCard(selected = false, onClick = null) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { showOcrProbe = true }
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Проба OCR (скорость Indra)",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
    }

    if (showOcrProbe) {
        OcrProbeDialog(onDismiss = { showOcrProbe = false })
    }

    if (showAddCloud) {
        ModalBottomSheet(            onDismissRequest = {
                showAddCloud = false
                viewModel.clearCloudLinkError()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            AddCloudLibrarySheet(
                error = cloudLinkError,
                connecting = cloudConnecting,
                onConnect = viewModel::connectCloud,
            )
        }
    }

    pendingDisconnect?.let { connection ->
        ModalBottomSheet(
            onDismissRequest = { pendingDisconnect = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            DisconnectCloudSheet(
                name = connection.name,
                onConfirm = {
                    viewModel.disconnectCloud(connection.publicKey)
                    pendingDisconnect = null
                },
                onCancel = { pendingDisconnect = null },
            )
        }
    }

    if (modelPrompt) {
        AlertDialog(
            onDismissRequest = { modelPrompt = false },
            title = { Text(stringResource(R.string.model_prompt_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.model_prompt_text,
                        NeuralModel.DEFAULT_SILERO.approxMegabytes,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        modelPrompt = false
                        viewModel.selectEngine(TtsEngineType.SILERO)
                        modelPicker.launch(
                            arrayOf("application/zip", "application/octet-stream", "*/*"),
                        )
                    },
                ) {
                    Text(stringResource(R.string.import_model))
                }
            },
            dismissButton = {
                TextButton(onClick = { modelPrompt = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

private fun LazyListScope.sectionHeader(title: String) {
    item {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 10.dp),
        )
    }
}

private fun LazyListScope.groupHeader(title: String) {
    item {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp),
        )
    }
}

private fun LazyListScope.appearanceSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    context: Context,
) {
    sectionHeader(context.getString(R.string.appearance_title))
    item {
        SettingsCard(selected = false, onClick = null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    text = stringResource(R.string.theme_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                                        ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                                        ThemeMode.DARK -> stringResource(R.string.theme_dark)
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }
    }
    item {
        val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        SettingsCard(selected = false, onClick = null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.dynamic_color_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = if (supported) {
                            stringResource(R.string.dynamic_color_desc)
                        } else {
                            stringResource(R.string.dynamic_color_unavailable)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.dynamicColor && supported,
                    onCheckedChange = viewModel::setDynamicColor,
                    enabled = supported,
                )
            }
        }
    }
}

/** Облачные библиотеки: список подключённых публичных папок Яндекс.Диска. */
private fun LazyListScope.cloudLibrariesSection(
    context: Context,
    connections: List<ru.vtext.app.data.CloudConnection>,
    syncStates: Map<String, ru.vtext.app.data.CloudSyncState>,
    onAdd: () -> Unit,
    onDisconnect: (ru.vtext.app.data.CloudConnection) -> Unit,
) {
    sectionHeader(context.getString(R.string.cloud_title))
    item {
        Text(
            text = stringResource(R.string.cloud_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
    }
    items(connections, key = { it.publicKey }) { connection ->
        val sync = syncStates[connection.publicKey] ?: ru.vtext.app.data.CloudSyncState()
        SettingsCard(selected = false, onClick = null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = connection.name,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.cloud_connected_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                val status = when {
                    sync.syncing -> stringResource(R.string.cloud_syncing)
                    sync.error != null -> sync.error.orEmpty()
                    sync.lastSyncAt > 0 -> buildString {
                        append(
                            stringResource(
                                R.string.cloud_synced,
                                sync.added,
                                sync.updated,
                            ),
                        )
                        if (sync.missing > 0) {
                            append(
                                stringResource(R.string.cloud_missing_count, sync.missing),
                            )
                        }
                        if (sync.failed > 0) {
                            append(
                                stringResource(R.string.cloud_failed_count, sync.failed),
                            )
                        }
                    }
                    else -> stringResource(R.string.cloud_never_synced)
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (sync.error != null || sync.failed > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                sync.lastError?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { onDisconnect(connection) },
                        enabled = !sync.syncing,
                    ) {
                        Text(stringResource(R.string.cloud_disconnect))
                    }
                }
            }
        }
    }
    item {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            OutlinedButton(
                onClick = onAdd,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.cloud_add))
            }
        }
    }
}

/** Шторка добавления новой облачной библиотеки. */
@Composable
private fun AddCloudLibrarySheet(
    error: String?,
    connecting: Boolean,
    onConnect: (String) -> Unit,
) {
    var link by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
    ) {
        Text(
            text = stringResource(R.string.cloud_add_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.cloud_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        // Обычное текстовое поле: работают системные «Вставить», «Копировать», «Вырезать».
        OutlinedTextField(
            value = link,
            onValueChange = { link = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = error != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            placeholder = {
                Text(
                    text = stringResource(R.string.cloud_link_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                )
            },
        )
        error?.let { message ->
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { onConnect(link) },
            enabled = link.isNotBlank() && !connecting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.cloud_connect))
        }
    }
}

/** Шторка подтверждения отключения облачной библиотеки. */
@Composable
private fun DisconnectCloudSheet(
    name: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
    ) {
        Text(
            text = stringResource(R.string.cloud_disconnect_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.cloud_disconnect_text, name),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onConfirm,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) {
            Text(stringResource(R.string.cloud_disconnect))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.cancel))
        }
    }
}

/** Карточка настройки: мягкая плашка, тонкая рамка, без тяжёлых теней. */
@Composable
private fun SettingsCard(
    selected: Boolean,
    onClick: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
            },
        ),
        content = content,
    )
}

private fun LazyListScope.voiceTuningSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    context: Context,
) {
    sectionHeader(context.getString(R.string.voice_tuning_title))
    item {
        val volumePercent = ((state.volume * 10).roundToInt() * 10).coerceIn(10, 100)
        TuningSlider(
            title = stringResource(R.string.volume),
            valueText = stringResource(R.string.percent_value, volumePercent),
            value = volumePercent.toFloat(),
            range = 10f..100f,
            steps = 8,
            onValueChange = { percent -> viewModel.setVolume(percent / 100f) },
            onValueChangeFinished = viewModel::previewCurrentVoice,
        )
    }
    item {
        val pausePercent = (
            state.fragmentPauseMs.toFloat() / PlaybackSettingsStore.MAX_FRAGMENT_PAUSE_MS * 10
            ).roundToInt().coerceIn(0, 10) * 10
        TuningSlider(
            title = stringResource(R.string.fragment_pause),
            valueText = stringResource(R.string.percent_value, pausePercent),
            value = pausePercent.toFloat(),
            range = 0f..100f,
            steps = 9,
            onValueChange = { percent ->
                viewModel.setFragmentPause(
                    (percent / 100f * PlaybackSettingsStore.MAX_FRAGMENT_PAUSE_MS).roundToInt(),
                )
            },
        )
    }
    if (state.engineType == TtsEngineType.SYSTEM) {
        item {
            TuningSlider(
                title = stringResource(R.string.pitch),
                valueText = stringResource(R.string.pitch_value, state.pitch),
                value = state.pitch,
                range = PlaybackSettingsStore.MIN_PITCH..PlaybackSettingsStore.MAX_PITCH,
                steps = 14,
                onValueChange = viewModel::setPitch,
                onValueChangeFinished = viewModel::previewCurrentVoice,
            )
        }
    }
}


@Composable
private fun TuningSlider(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    SettingsCard(selected = false, onClick = null) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = range,
                steps = steps,
                onValueChangeFinished = onValueChangeFinished,
            )
        }
    }
}

@Composable
private fun EngineRow(
    type: TtsEngineType,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val title = when (type) {
        TtsEngineType.SYSTEM -> stringResource(R.string.engine_system)
        TtsEngineType.SILERO -> stringResource(R.string.engine_silero)
    }
    val subtitle = when (type) {
        TtsEngineType.SYSTEM -> stringResource(R.string.engine_system_desc)
        TtsEngineType.SILERO -> stringResource(R.string.engine_silero_desc)
    }
    SelectableRow(
        title = title,
        subtitle = subtitle,
        selected = selected,
        onClick = onClick,
    )
}

private fun LazyListScope.systemVoicesSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    context: Context,
) {
    sectionHeader(context.getString(R.string.voice_title))
    when (state.systemEngineState) {
        EngineState.INITIALIZING -> item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator()
                Text(
                    text = context.getString(R.string.tts_initializing),
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
        EngineState.ERROR -> item {
            Text(
                text = context.getString(R.string.voice_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(20.dp),
            )
        }
        EngineState.READY -> if (state.systemVoices.isEmpty()) {
            item {
                Text(
                    text = context.getString(R.string.voice_no_russian),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
    }

    item {
        SelectableRow(
            title = context.getString(R.string.voice_default),
            subtitle = null,
            selected = state.systemSelectedVoice == null,
            onClick = { viewModel.selectSystemVoice(null) },
        )
    }

    val (offline, online) = state.systemVoices.partition { !it.requiresNetwork }
    if (offline.isNotEmpty()) {
        groupHeader(context.getString(R.string.voices_offline_title))
        systemVoiceRows(offline, state, viewModel, "off")
    }
    if (online.isNotEmpty()) {
        groupHeader(context.getString(R.string.voices_network_title))
        systemVoiceRows(online, state, viewModel, "net")
    }
}

private fun LazyListScope.systemVoiceRows(
    voices: List<VoiceInfo>,
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    keyPrefix: String,
) {
    items(voices, key = { "$keyPrefix-${it.name}" }) { voice ->
        val gender = when (voice.gender) {
            VoiceGender.FEMALE -> stringResource(R.string.gender_female)
            VoiceGender.MALE -> stringResource(R.string.gender_male)
            VoiceGender.UNKNOWN -> null
        }
        SelectableRow(
            title = voice.displayName,
            subtitle = buildString {
                if (gender != null) {
                    append(gender)
                    append(" · ")
                }
                append(voice.localeTag)
            },
            selected = state.systemSelectedVoice == voice.name,
            onClick = { viewModel.selectSystemVoice(voice.name) },
        )
    }
}

private fun LazyListScope.sileroVoicesSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    context: Context,
) {
    val model = NeuralModel.DEFAULT_SILERO
    val modelState = state.neural.stateOf(model)

    // Модель показываем только пока её нет: когда всё готово, отдельная карточка —
    // третий повтор «Silero v5» на одном экране и лишний шум.
    if (modelState?.status != ModelStatus.READY) return

    sectionHeader(context.getString(R.string.voice_title))
    val female = SileroVoice.entries.filter { it.gender == VoiceGender.FEMALE }
    val male = SileroVoice.entries.filter { it.gender == VoiceGender.MALE }
    groupHeader(context.getString(R.string.voices_female_title))
    items(female, key = { "sf-${it.id}" }) { voice ->
        SelectableRow(
            title = voice.title,
            subtitle = null,
            selected = state.neural.sileroVoice == voice.id,
            onClick = { viewModel.selectSileroVoice(voice.id) },
        )
    }
    groupHeader(context.getString(R.string.voices_male_title))
    items(male, key = { "sm-${it.id}" }) { voice ->
        SelectableRow(
            title = voice.title,
            subtitle = null,
            selected = state.neural.sileroVoice == voice.id,
            onClick = { viewModel.selectSileroVoice(voice.id) },
        )
    }
}

private fun LazyListScope.sileroDictionarySection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    context: Context,
) {
    if (state.neural.stateOf(NeuralModel.DEFAULT_SILERO)?.status != ModelStatus.READY) return
    sectionHeader(context.getString(R.string.silero_dictionary_title))
    item(key = "silero-dictionary") {
        val dictionaryLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) viewModel.importSileroDictionary(uri)
        }
        SettingsCard(selected = false, onClick = null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = stringResource(R.string.silero_dictionary_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { dictionaryLauncher.launch(arrayOf("text/plain", "*/*")) }) {
                    Text(stringResource(R.string.silero_dictionary_import))
                }
            }
        }
    }
}

private fun LazyListScope.ocrModelsSection(context: Context) {
    sectionHeader(context.getString(R.string.ocr_models_title))
    item(key = "ocr_models") {
        val models = remember {
            (context.applicationContext as VtextApp).container.ocrModels
        }
        var installed by remember { mutableStateOf(models.isInstalled) }
        var importing by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        val picker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                importing = true
                error = null
                scope.launch {
                    runCatching { models.importZip(uri) }
                        .onSuccess { installed = true }
                        .onFailure { error = it.message ?: "не удалось прочитать архив" }
                    importing = false
                }
            }
        }
        SettingsCard(selected = false, onClick = null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = stringResource(
                        if (installed) R.string.ocr_models_installed else R.string.ocr_models_missing,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.ocr_models_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (installed) {
                    val megabytes = models.dir.walkTopDown()
                        .filter { it.isFile }
                        .sumOf { it.length() } / (1024.0 * 1024.0)
                    Text(
                        text = stringResource(
                            R.string.ocr_models_size,
                            "%.1f".format(megabytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (importing) {
                    Text(
                        text = "…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row {
                        TextButton(
                            onClick = {
                                picker.launch(arrayOf("application/zip", "application/octet-stream"))
                            },
                        ) {
                            Text(stringResource(R.string.ocr_models_import))
                        }
                        if (installed) {
                            TextButton(
                                onClick = {
                                    models.delete()
                                    installed = false
                                },
                            ) {
                                Text(stringResource(R.string.ocr_models_delete))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.authorBaseSection(context: Context) {
    sectionHeader(context.getString(R.string.authors_base_title))
    item(key = "authors_base") {
        val store = remember {
            (context.applicationContext as VtextApp).container.authorsBase
        }
        val state by store.state.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { store.refresh(scope) }
        SettingsCard(selected = false, onClick = null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = if (state.installed) {
                        context.getString(
                            R.string.authors_base_installed,
                            state.installedVersion.orEmpty(),
                        )
                    } else {
                        context.getString(R.string.authors_base_missing)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = context.getString(R.string.authors_base_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.installed) {
                    Text(
                        text = context.getString(
                            R.string.authors_base_stats,
                            state.authors.toString(),
                            state.works.toString(),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = context.getString(
                            R.string.authors_base_size,
                            "%.1f".format(state.bytes / (1024.0 * 1024.0)),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.updateAvailable && !state.downloading) {
                    Text(
                        text = context.getString(
                            R.string.authors_base_update_available,
                            state.remoteVersion.orEmpty(),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                state.error?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                when {
                    state.downloading -> {
                        Text(
                            text = context.getString(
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
                        TextButton(onClick = { store.cancel() }) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                    state.checking -> {
                        Text(
                            text = stringResource(R.string.authors_base_checking),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> {
                        Row {
                            TextButton(onClick = { store.download(scope) }) {
                                Text(
                                    stringResource(
                                        if (state.installed) R.string.authors_base_update
                                        else R.string.authors_base_download,
                                    ),
                                )
                            }
                            if (state.installed) {
                                TextButton(onClick = { store.delete() }) {
                                    Text(stringResource(R.string.authors_base_delete))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.aboutSection(
    context: Context,
    version: String,
    update: UpdateState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
) {    sectionHeader(context.getString(R.string.about_title))
    item(key = "about") {
        SettingsCard(selected = false, onClick = null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.about_version),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = version,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                when (update) {
                    UpdateState.Idle, is UpdateState.UpToDate, is UpdateState.Failed -> {
                        if (update is UpdateState.UpToDate) {
                            Text(
                                text = stringResource(R.string.update_latest, update.version),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (update is UpdateState.Failed) {
                            Text(
                                text = update.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        TextButton(onClick = onCheck) {
                            Text(
                                stringResource(
                                    if (update is UpdateState.Failed) {
                                        R.string.retry_update
                                    } else {
                                        R.string.check_updates
                                    },
                                ),
                            )
                        }
                    }

                    UpdateState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.update_checking),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    is UpdateState.Available -> {
                        Text(
                            text = stringResource(
                                R.string.update_available,
                                update.version,
                                formatSize(update.sizeBytes),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = onDownload) {
                            Text(stringResource(R.string.update_download))
                        }
                    }

                    is UpdateState.Downloading -> {
                        Text(
                            text = stringResource(
                                R.string.update_downloading,
                                (update.progress * 100).roundToInt(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { update.progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    is UpdateState.Ready -> {
                        Text(
                            text = stringResource(R.string.update_ready, update.version),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = onInstall) {
                            Text(stringResource(R.string.update_install))
                        }
                    }
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val megabytes = bytes / (1024.0 * 1024.0)
    return String.format(Locale.getDefault(), "%.1f МБ", megabytes)
}

private fun installUpdate(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}

@Composable
private fun SelectableRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    SettingsCard(selected = selected, onClick = null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge)
                subtitle?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            RadioButton(selected = selected, onClick = null)
        }
    }
}
