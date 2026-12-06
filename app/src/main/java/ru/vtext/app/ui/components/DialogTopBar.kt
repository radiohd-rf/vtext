package ru.vtext.app.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import ru.vtext.app.R

/**
 * Шапка полноэкранного диалога читалки (цитаты, поиск, заметка).
 *
 * Специально сделана на `CenterAlignedTopAppBar` с теми же размерами, что
 * у обычных экранов: раньше здесь был свой `Row` высотой 56 dp с отступом
 * 48 dp справа, из-за чего заголовок и стрелка стояли ниже и левее, чем
 * на остальных страницах.
 *
 * `windowInsets = 0`: отступ строки состояния уже добавлен родительской
 * колонкой (`statusBarsPadding`), иначе он удвоится.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DialogTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    actions: @Composable RowScope.() -> Unit = {},
) {
    CenterAlignedTopAppBar(
        modifier = modifier,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            CircleArrowButton(
                onClick = onBack,
                iconRes = R.drawable.ic_back_circle,
                contentDescription = stringResource(R.string.back),
                tint = iconTint,
            )
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
        ),
        windowInsets = WindowInsets(0),
    )
}
