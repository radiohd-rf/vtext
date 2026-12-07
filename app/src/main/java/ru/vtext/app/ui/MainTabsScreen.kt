package ru.vtext.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ru.vtext.app.R
import ru.vtext.app.ui.audio.MiniPlayerHost
import ru.vtext.app.ui.library.LibraryScreen
import ru.vtext.app.ui.mybooks.MyBooksScreen
import ru.vtext.app.ui.search.SearchScreen
import ru.vtext.app.ui.settings.SettingsScreen

/**
 * Вкладки таббара. Подписи не рисуются (иконки без текста), но остаются
 * contentDescription для доступности. У выбранной вкладки — залитая иконка,
 * у остальных контурная.
 */
private enum class MainTab(val label: Int, val iconRes: Int, val selectedIconRes: Int) {
    MY_BOOKS(
        R.string.tab_my_books,
        R.drawable.ic_tab_my_books,
        R.drawable.ic_tab_my_books_filled,
    ),
    LIBRARY(
        R.string.tab_library,
        R.drawable.ic_tab_library,
        R.drawable.ic_tab_library_filled,
    ),
    SEARCH(
        R.string.tab_search,
        R.drawable.ic_tab_search,
        R.drawable.ic_tab_search_filled,
    ),
    SETTINGS(
        R.string.tab_settings,
        R.drawable.ic_tab_settings,
        R.drawable.ic_tab_settings_filled,
    ),
}

/**
 * Главный экран приложения: четыре вкладки и общий таббар.
 * Внутренние экраны (читалка, плееры, оригинал PDF) открываются поверх
 * через NavHost и таббар там не показывается.
 */
@Composable
fun MainTabsScreen(
    onOpenText: (String) -> Unit,
    onContinueText: (bookId: String, chapter: Int, segment: Int) -> Unit,
    onOpenAudio: (String) -> Unit,
    onPlayAudio: (String) -> Unit,
    onOpenMyBooksList: (String) -> Unit,
    onOpenAuthor: (String) -> Unit,
    onOpenWork: (String) -> Unit,
    onPreview: (String) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val stateHolder = rememberSaveableStateHolder()

    // Назад с любой вкладки, кроме «Моих книг», возвращает на главную.
    BackHandler(enabled = tab != 0) { tab = 0 }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            stateHolder.SaveableStateProvider(tab) {
                when (MainTab.entries[tab]) {
                    MainTab.MY_BOOKS -> MyBooksScreen(
                        onOpenText = onOpenText,
                        onContinueText = onContinueText,
                        onOpenAudio = onOpenAudio,
                        onPlayAudio = onPlayAudio,
                        onOpenMyBooksList = onOpenMyBooksList,
                    )
                    MainTab.LIBRARY -> LibraryScreen(
                        onOpenBook = onOpenText,
                        onOpenAudio = onOpenAudio,
                        onPreview = onPreview,
                    )
                    MainTab.SEARCH -> SearchScreen(
                        onOpenAuthor = onOpenAuthor,
                        onOpenWork = onOpenWork,
                        onPreview = onPreview,
                    )
                    MainTab.SETTINGS -> SettingsScreen(showBack = false)
                }
            }
        }
        MiniPlayerHost(
            onOpenAudio = onOpenAudio,
            onContinueReading = onContinueText,
        )
        NavigationBar(
            modifier = Modifier
                .navigationBarsPadding()
                .height(64.dp),
            windowInsets = WindowInsets(0),
        ) {
            MainTab.entries.forEachIndexed { index, item ->
                TabButton(
                    selected = tab == index,
                    onClick = { tab = index },
                    iconRes = if (tab == index) item.selectedIconRes else item.iconRes,
                    label = item.label,
                )
            }
        }
    }
}

/**
 * Вкладка таббара. Своя, а не `NavigationBarItem`: у штатной вкладки волна
 * нажатия растянута на всю ячейку и выглядит овалом, а здесь она круглая.
 * Фон выбранной вкладки не нужен — состояние показывает залитая иконка.
 */
@Composable
private fun RowScope.TabButton(
    selected: Boolean,
    onClick: () -> Unit,
    iconRes: Int,
    label: Int,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = interaction,
                indication = ripple(bounded = true, radius = 24.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = stringResource(label),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
