package ru.vtext.app.ui.audio

import android.graphics.BitmapFactory
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import ru.vtext.app.R
import ru.vtext.app.player.PlayerState
import ru.vtext.app.player.audio.AudioPlayerState

/** Что показывает мини-плеер: запись аудиокниги или озвучка текста. */
enum class MiniKind { AUDIO, TEXT }

/**
 * Состояние мини-плеера без позиции: чтобы полоса не перерисовывалась
 * на каждый тик воспроизведения.
 */
data class MiniPlayerState(
    val kind: MiniKind,
    val bookId: String,
    val title: String?,
    val chapter: String?,
    val coverPath: String? = null,
    val isPlaying: Boolean = false,
    val chapterIndex: Int = 0,
    val segmentIndex: Int = 0,
)

fun AudioPlayerState.toMiniPlayer(): MiniPlayerState? = bookId?.let { id ->
    MiniPlayerState(
        kind = MiniKind.AUDIO,
        bookId = id,
        title = title,
        chapter = chapterTitle,
        coverPath = coverPath,
        isPlaying = isPlaying,
        chapterIndex = chapterIndex,
    )
}

fun PlayerState.toMiniPlayer(): MiniPlayerState? = bookId?.let { id ->
    MiniPlayerState(
        kind = MiniKind.TEXT,
        bookId = id,
        title = bookTitle,
        chapter = chapters.getOrNull(chapterIndex)?.title,
        isPlaying = isPlaying,
        chapterIndex = chapterIndex,
        segmentIndex = segmentIndex,
    )
}

/**
 * Полоса мини-плеера над навигацией — как в Яндекс Книгах.
 * Аудиокнига: «Глава · Книга», перемотка и play/pause.
 * Текст: та же плашка, но вместо транспорта кнопка «Читать».
 *
 * Смахивание в любую сторону убирает полосу и останавливает воспроизведение.
 */
@Composable
fun MiniPlayer(
    state: MiniPlayerState,
    backSkipMs: Int,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onRewind: () -> Unit,
    onDismiss: () -> Unit = {},
    applyNavigationInsets: Boolean = true,
    progress: () -> Float = { 0f },
    modifier: Modifier = Modifier,
) {
    var offset by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    fun settle(velocity: Float) {
        val width = widthPx.toFloat().coerceAtLeast(1f)
        val far = abs(offset) > width * 0.25f || abs(velocity) > 1000f
        val target = if (far) (if (offset >= 0f) width else -width) else 0f
        scope.launch {
            animate(
                initialValue = offset,
                targetValue = target,
                animationSpec = tween(if (far) 160 else 200),
            ) { value, _ -> offset = value }
            if (far) onDismiss() else offset = 0f
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .background(NavigationBarDefaults.containerColor)
            .onSizeChanged { widthPx = it.width },
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offset.roundToInt(), 0) }
                .pointerInput(widthPx) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = { tracker.resetTracking() },
                        onDragEnd = {
                            val velocity = tracker.calculateVelocity().x
                            settle(velocity)
                        },
                        onDragCancel = { settle(0f) },
                        onHorizontalDrag = { change, drag ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val bound = widthPx.toFloat().coerceAtLeast(1f)
                            offset = (offset + drag).coerceIn(-bound, bound)
                        },
                    )
                },
            color = NavigationBarDefaults.containerColor,
        ) {
            Box {
                // Тонкая каёмка сверху — прогресс текущей главы. Только показ,
                // без ползунка: тянуть её нельзя, чтобы не мешать свайпу.
                val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                val barColor = MaterialTheme.colorScheme.primary
                Canvas(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(2.dp),
                ) {
                    drawRect(color = trackColor, size = size)
                    val fraction = progress().coerceIn(0f, 1f)
                    if (fraction > 0f) {
                        drawRect(
                            color = barColor,
                            topLeft = Offset.Zero,
                            size = Size(size.width * fraction, size.height),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpen)
                        .then(
                            if (applyNavigationInsets) {
                                Modifier.navigationBarsPadding()
                            } else {
                                Modifier
                            },
                        )
                        .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(state.coverPath)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = state.chapter ?: state.title.orEmpty(),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = state.title.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state.kind == MiniKind.AUDIO) {
                        RewindButton(seconds = backSkipMs / 1000, onClick = onRewind)
                        Spacer(Modifier.width(4.dp))
                        FilledIconButton(
                            onClick = onTogglePlay,
                            modifier = Modifier.size(44.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) {
                                    Icons.Default.Pause
                                } else {
                                    Icons.Default.PlayArrow
                                },
                                contentDescription = stringResource(
                                    if (state.isPlaying) {
                                        R.string.player_pause
                                    } else {
                                        R.string.player_play
                                    },
                                ),
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    } else {
                        // Как кнопка play у аудиокниги: заливка primary (бирюза).
                        Button(
                            onClick = onOpen,
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            Text(stringResource(R.string.player_open_reader))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RewindButton(seconds: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Box(contentAlignment = Alignment.Center) {
            // Тонкая круглая стрелка — той же толщины (1 единица), что кольца
            // у «+» и сортировки.
            Icon(
                painter = painterResource(R.drawable.ic_rewind_circle),
                contentDescription = stringResource(R.string.player_rewind, seconds),
                modifier = Modifier.size(36.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "$seconds",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun Cover(path: String?) {
    val bitmap = remember(path) {
        path?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }
    Box(
        modifier = Modifier
            .size(width = 50.dp, height = 50.dp)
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
                Icons.Default.Headphones,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
