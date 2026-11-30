package ru.vtext.app.ui.audio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import ru.vtext.app.VtextApp

/**
 * Полоса мини-плеера над таббаром. Живёт в одном месте для всех вкладок,
 * поэтому смахивание скрывает её сразу везде.
 */
@Composable
fun MiniPlayerHost(
    onOpenAudio: (String) -> Unit,
    onContinueReading: (bookId: String, chapter: Int, segment: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as VtextApp).container

    val audioMiniFlow = remember(container) {
        container.audioPlaybackOrNull?.state?.map { it.toMiniPlayer() }?.distinctUntilChanged()
    }
    val textMiniFlow = remember(container) {
        container.playbackOrNull?.state?.map { it.toMiniPlayer() }?.distinctUntilChanged()
    }
    val audioMini by (audioMiniFlow ?: emptyFlow())
        .collectAsStateWithLifecycle(initialValue = null)
    val textMini by (textMiniFlow ?: emptyFlow())
        .collectAsStateWithLifecycle(initialValue = null)
    val backSkipMs by container.audioPlayerSettings.backSkipMs.collectAsStateWithLifecycle()

    val mini = when {
        audioMini == null -> textMini
        textMini == null -> audioMini
        else -> {
            val audioAt = container.audioPlaybackOrNull?.lastActiveAt ?: 0L
            val textAt = container.playbackOrNull?.lastActiveAt ?: 0L
            if (audioAt >= textAt) audioMini else textMini
        }
    } ?: return

    var dismissed by remember(mini.bookId) { mutableStateOf(false) }
    LaunchedEffect(mini.isPlaying) {
        if (mini.isPlaying) dismissed = false
    }
    if (dismissed) return

    // Прогресс главы для каёмки сверху. Держим в отдельном состоянии: оно
    // читается только в фазе отрисовки, поэтому тик воспроизведения
    // перерисовывает полоску, но не собирает полосу заново.
    val progress = remember(mini.kind, mini.bookId) { mutableFloatStateOf(0f) }
    LaunchedEffect(mini.kind, mini.bookId) {
        when (mini.kind) {
            MiniKind.AUDIO -> container.audioPlayback.state.collect { s ->
                progress.floatValue = if (s.durationMs > 0L) {
                    (s.positionMs.toFloat() / s.durationMs).coerceIn(0f, 1f)
                } else {
                    0f
                }
            }
            MiniKind.TEXT -> container.playback.state.collect { s ->
                val count = s.segmentCount
                progress.floatValue = if (count > 0) {
                    ((s.segmentIndex + 1).toFloat() / count).coerceIn(0f, 1f)
                } else {
                    0f
                }
            }
        }
    }

    // У текстовой озвучки в состоянии нет обложки — берём её из meta.json.
    var fallbackCover by remember(mini.bookId) { mutableStateOf<String?>(null) }
    LaunchedEffect(mini.bookId, mini.coverPath) {
        fallbackCover = if (mini.coverPath != null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                container.repository.bookMeta(mini.bookId)?.coverPath
            }
        }
    }

    MiniPlayer(
        modifier = modifier,
        state = mini.copy(coverPath = mini.coverPath ?: fallbackCover),
        backSkipMs = backSkipMs,
        onOpen = {
            when (mini.kind) {
                MiniKind.AUDIO -> onOpenAudio(mini.bookId)
                MiniKind.TEXT -> onContinueReading(
                    mini.bookId,
                    mini.chapterIndex,
                    mini.segmentIndex,
                )
            }
        },
        onTogglePlay = { container.audioPlayback.togglePlay() },
        onRewind = { container.audioPlayback.seekBy(-backSkipMs.toLong()) },
        onDismiss = {
            dismissed = true
            // Смахивание — «закрыть»: останавливаем и убираем уведомление.
            when (mini.kind) {
                MiniKind.AUDIO -> container.audioPlayback.close()
                MiniKind.TEXT -> container.playback.stop()
            }
        },
        applyNavigationInsets = false,
        progress = { progress.floatValue },
    )
}
