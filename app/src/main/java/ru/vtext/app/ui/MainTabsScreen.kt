package ru.vtext.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
                    )
                    MainTab.SEARCH -> SearchScreen(
                        onOpenText = onOpenText,
                        onOpenAudio = onOpenAudio,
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
                val selected = tab == index
                NavigationBarItem(
                    selected = selected,
                    onClick = { tab = index },
                    icon = {
                        Icon(
                            painter = painterResource(
                                if (selected) item.selectedIconRes else item.iconRes,
                            ),
                            contentDescription = stringResource(item.label),
                        )
                    },
                    // Фон выбранной вкладки не нужен: состояние показывает
                    // сама залитая иконка. Цвет — как у «+», сортировки и
                    // остальных иконок приложения (`onSurfaceVariant`).
                    colors = NavigationBarItemDefaults.colors(
                        indicatorColor = Color.Transparent,
                        selectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}
