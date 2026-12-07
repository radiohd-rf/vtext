package ru.vtext.app


import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import ru.vtext.app.player.PlaybackService
import ru.vtext.app.ui.audio.AudioPlayerScreen
import ru.vtext.app.ui.audio.AudioPlayerSettingsScreen
import ru.vtext.app.ui.audio.AudioPlayerViewModel
import ru.vtext.app.ui.audio.DownloadsScreen
import ru.vtext.app.ui.book.BookScreen
import ru.vtext.app.ui.MainTabsScreen
import ru.vtext.app.ui.mybooks.MyBooksListScreen
import ru.vtext.app.ui.pdf.PdfViewerScreen
import ru.vtext.app.ui.reader.ReaderScreen
import ru.vtext.app.ui.settings.SettingsScreen
import ru.vtext.app.ui.update.UpdatePrompt
import ru.vtext.app.data.ThemeMode
import ru.vtext.app.ui.theme.VtextTheme

class MainActivity : ComponentActivity() {

    private var pendingBookId by mutableStateOf<String?>(null)

    /**
     * Кнопки громкости листают страницы, пока открыта читалка и включена
     * настройка «Листать кнопками громкости» (флаг ставит ReaderScreen).
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
            val container = (application as VtextApp).container
            if (container.readerPageTurnEnabled) {
                val direction = when (event.keyCode) {
                    android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> 1
                    android.view.KeyEvent.KEYCODE_VOLUME_UP -> -1
                    else -> 0
                }
                if (direction != 0) {
                    container.readerPageTurn.tryEmit(direction)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        // Вход в приложение (в том числе возврат из фона): обновляем облачные библиотеки.
        lifecycleScope.launch {
            runCatching {
                (application as VtextApp).container.cloudLibrary.syncIfConnected()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Контент под системными панелями: фон страницы продолжается в статус-бар.
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        pendingBookId = intent?.getStringExtra(PlaybackService.EXTRA_BOOK_ID)
        val appearance = (application as VtextApp).container.appearance
        setContent {
            val dynamicColor by appearance.dynamicColor.collectAsStateWithLifecycle()
            val themeMode by appearance.themeMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            VtextTheme(darkTheme = darkTheme, dynamicColor = dynamicColor) {
                VtextNavHost(
                    pendingBookId = pendingBookId,
                    onBookConsumed = { pendingBookId = null },
                )
                UpdatePrompt()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingBookId = intent.getStringExtra(PlaybackService.EXTRA_BOOK_ID)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    private companion object {
        const val REQUEST_NOTIFICATIONS = 100
    }
}

@Composable
private fun VtextNavHost(pendingBookId: String?, onBookConsumed: () -> Unit) {
    val navController = rememberNavController()
    // Переход из оригинала PDF к месту в тексте: запоминаем позицию,
    // возвращаемся в уже открытую читалку, она применяет её после загрузки.
    var readerJump by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    LaunchedEffect(pendingBookId) {
        val bookId = pendingBookId ?: return@LaunchedEffect
        navController.navigate("book/$bookId")
        onBookConsumed()
    }

    NavHost(navController = navController, startDestination = "main") {
        composable("main") {
            MainTabsScreen(
                onOpenText = { bookId -> navController.navigate("reader/$bookId") },
                onContinueText = { bookId, chapter, segment ->
                    navController.navigate("reader/$bookId?chapter=$chapter&segment=$segment")
                },
                onOpenAudio = { bookId -> navController.navigate("audio/$bookId") },
                onPlayAudio = { bookId ->
                    navController.navigate("audio/$bookId?autoplay=true")
                },
                onOpenMyBooksList = { filter ->
                    navController.navigate("my-books/$filter")
                },
                onOpenAuthor = { qid -> navController.navigate("author/$qid") },
                onOpenWork = { qid -> navController.navigate("work/$qid") },
                onPreview = { bookId -> navController.navigate("preview/$bookId") },
            )
        }
        composable(
            route = "preview/{bookId}",
            arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
        ) { entry ->
            ru.vtext.app.ui.book.BookPreviewScreen(
                bookId = entry.arguments?.getString("bookId").orEmpty(),
                onBack = { navController.popBackStack() },
                onReadText = { id -> navController.navigate("reader/$id") },
                onListenAudio = { id -> navController.navigate("audio/$id") },
            )
        }
        composable(
            route = "author/{qid}",
            arguments = listOf(navArgument("qid") { type = NavType.StringType }),
        ) { entry ->
            ru.vtext.app.ui.authors.AuthorScreen(
                qid = entry.arguments?.getString("qid").orEmpty(),
                onBack = { navController.popBackStack() },
                onOpenWork = { qid -> navController.navigate("work/$qid") },
            )
        }
        composable(
            route = "work/{qid}",
            arguments = listOf(navArgument("qid") { type = NavType.StringType }),
        ) { entry ->
            ru.vtext.app.ui.authors.WorkScreen(
                qid = entry.arguments?.getString("qid").orEmpty(),
                onBack = { navController.popBackStack() },
                onOpenAuthor = { qid -> navController.navigate("author/$qid") },
            )
        }
        composable(
            route = "my-books/{filter}",
            arguments = listOf(navArgument("filter") { type = NavType.StringType }),
        ) { entry ->
            MyBooksListScreen(
                filter = entry.arguments?.getString("filter").orEmpty(),
                onBack = { navController.popBackStack() },
                onOpenText = { bookId -> navController.navigate("reader/$bookId") },
                onOpenAudio = { bookId -> navController.navigate("audio/$bookId") },
            )
        }
        composable(
            route = "reader/{bookId}?chapter={chapter}&segment={segment}",
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
                navArgument("chapter") { type = NavType.IntType; defaultValue = -1 },
                navArgument("segment") { type = NavType.IntType; defaultValue = -1 },
            ),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId").orEmpty()
            val chapter = entry.arguments?.getInt("chapter") ?: -1
            val segment = entry.arguments?.getInt("segment") ?: -1
            ReaderScreen(
                bookId = bookId,
                onBack = { navController.popBackStack() },
                onOpenPdf = { page ->
                    navController.navigate("pdf/$bookId?page=$page")
                },
                onListen = { chapterIndex, segmentIndex ->
                    navController.navigate("book/$bookId?chapter=$chapterIndex&segment=$segmentIndex")
                },
                jumpTo = readerJump,
                onJumpConsumed = { readerJump = null },
                startChapter = chapter,
                startSegment = segment,
            )
        }
        composable(
            route = "pdf/{bookId}?page={page}",
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
                navArgument("page") { type = NavType.IntType; defaultValue = -1 },
            ),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId").orEmpty()
            val page = entry.arguments?.getInt("page") ?: -1
            PdfViewerScreen(
                bookId = bookId,
                startPage = page,
                onBack = { navController.popBackStack() },
                onOpenText = { chapter, segment ->
                    readerJump = chapter to segment
                    navController.popBackStack()
                },
            )
        }
        composable(
            route = "book/{bookId}?chapter={chapter}&segment={segment}",
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
                navArgument("chapter") { type = NavType.IntType; defaultValue = -1 },
                navArgument("segment") { type = NavType.IntType; defaultValue = -1 },
            ),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId").orEmpty()
            val chapter = entry.arguments?.getInt("chapter") ?: -1
            val segment = entry.arguments?.getInt("segment") ?: -1
            BookScreen(
                bookId = bookId,
                startChapter = chapter,
                startSegment = segment,
                onBack = { navController.popBackStack() },
                onSettings = { navController.navigate("settings") },
                onOpenReader = { chapterIndex, segmentIndex ->
                    navController.navigate(
                        "reader/$bookId?chapter=$chapterIndex&segment=$segmentIndex",
                    )
                },
            )
        }
        composable(
            route = "audio/{bookId}?autoplay={autoplay}",
            arguments = listOf(
                navArgument("bookId") { type = NavType.StringType },
                navArgument("autoplay") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            val bookId = entry.arguments?.getString("bookId").orEmpty()
            val autoPlay = entry.arguments?.getBoolean("autoplay") ?: false
            val context = LocalContext.current
            val container = (context.applicationContext as VtextApp).container
            val audioViewModel: AudioPlayerViewModel = viewModel(
                factory = AudioPlayerViewModel.factory(
                    container.audioPlayback,
                    container.audioDownloads,
                ),
            )
            AudioPlayerScreen(
                bookId = bookId,
                viewModel = audioViewModel,
                onBack = { navController.popBackStack() },
                onSettings = { navController.navigate("settings") },
                onPlayerSettings = { navController.navigate("audio-settings") },
                settings = container.audioPlayerSettings,
                autoPlay = autoPlay,
            )
        }
        composable("audio-settings") {
            AudioPlayerSettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenDownloads = { navController.navigate("downloads") },
            )
        }
        composable("downloads") {
            DownloadsScreen(onBack = { navController.popBackStack() })
        }
        composable("settings") {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
