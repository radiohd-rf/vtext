package ru.vtext.app.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.vtext.app.R

/**
 * Предложение распознать скан сразу после импорта: в файле нет текстового слоя.
 * Если модели ещё не скачаны, кнопка сначала качает их (~5 МБ), потом запускает
 * распознавание. Отказ ничего не ломает — в читалке остаётся кнопка
 * «Распознать скан».
 */
@Composable
fun OcrOfferDialog(
    pages: Int,
    modelsReady: Boolean,
    progress: Float?,
    error: String?,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ocr_offer_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.ocr_offer_text),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!modelsReady) {
                    Text(
                        text = stringResource(R.string.ocr_offer_needs_model),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (pages > 0) {
                    Text(
                        text = stringResource(
                            R.string.ocr_offer_size,
                            pages,
                            (pages * 2 + 59) / 60,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.ocr_offer_time),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    )
                    Text(
                        text = stringResource(
                            R.string.ocr_download_progress,
                            (progress * 100).toInt(),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (error != null) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept, enabled = progress == null) {
                Text(
                    stringResource(
                        when {
                            progress != null -> R.string.ocr_download_progress
                            error != null -> R.string.ocr_retry
                            modelsReady -> R.string.ocr_offer_accept_ready
                            else -> R.string.ocr_offer_accept
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ocr_offer_later))
            }
        },
    )
}
