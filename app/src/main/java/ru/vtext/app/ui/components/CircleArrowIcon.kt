package ru.vtext.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/**
 * Стрелка в кружке, как «+» добавления книги и иконка сортировки:
 * круг и сама стрелка нарисованы в одном векторе одной толщиной (1 единица
 * при viewport 24 → ~1,67 dp при размере 40 dp).
 */
@Composable
fun CircleArrowIcon(
    iconRes: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Icon(
        painter = painterResource(iconRes),
        contentDescription = contentDescription,
        modifier = modifier.size(40.dp),
        tint = tint,
    )
}

/**
 * Кнопка-кружок со стрелкой на том же расстоянии от левого края, что «+»
 * и сортировка от правого (16 dp): слот навигации даёт 4 dp, ещё 8 dp — здесь.
 * Цвет по умолчанию — `onSurfaceVariant`, как у «+»/сортировки.
 */
@Composable
fun CircleArrowButton(
    onClick: () -> Unit,
    iconRes: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.padding(start = 8.dp),
    ) {
        CircleArrowIcon(
            iconRes = iconRes,
            contentDescription = contentDescription,
            tint = tint,
        )
    }
}
