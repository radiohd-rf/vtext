package ru.vtext.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.vtext.app.domain.parser.PdfBoxSetup
import ru.vtext.app.data.AudioProgressStore
import ru.vtext.app.data.AudioRepository
import ru.vtext.app.data.BookRepository
import ru.vtext.app.data.PlaybackSettingsStore
import ru.vtext.app.data.ProgressStore
import ru.vtext.app.data.TtsSettingsStore
import ru.vtext.app.player.PlaybackCoordinator
import ru.vtext.app.player.audio.AudioPlaybackCoordinator
import ru.vtext.app.tts.SpeechEngine
import ru.vtext.app.tts.TtsManager

class VtextApp : Application() {

    lateinit var container: AppContainer
        private set

    /** Фоновые задачи уровня приложения: синхронизация облачной библиотеки. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        PdfBoxSetup.attach(this)
        container = AppContainer(this, appScope)
        appScope.launch {
            runCatching { container.repository.cleanupOrphans() }
            // Облачные книги, добавленные по имени файла, получают нормальные
            // названия и авторов из «Автор_-_Название».
            runCatching { container.repository.repairCloudTitles() }
            runCatching { container.audioDownloads.cleanupPartials() }
            // Одноразовая уборка встроенных книг прежних версий: не держим
            // главный поток на старте.
            runCatching { container.audioRepository.removeLegacySeededBooks { bookId ->
                container.progressStore.clear(bookId)
                container.audioProgress.clear(bookId)
                container.audioPlayback.clearIfBook(bookId)
            } }
            runCatching { container.cloudLibrary.syncIfConnected() }
            // Пока пользователь смотрит библиотеку, разбираем отложенные книги,
            // чтобы первое открытие PDF было быстрым.
            kotlinx.coroutines.delay(3_000)
            runCatching { container.repository.warmUpDeferredBooks() }
        }
    }
}

class AppContainer(application: Application, private val appScope: CoroutineScope) {    val repository = BookRepository(application)
    val progressStore = ProgressStore(application)
    val updates = ru.vtext.app.data.UpdateRepository(application)
    val appearance = ru.vtext.app.data.AppearanceSettingsStore(application)
    val readerSettings = ru.vtext.app.data.ReaderSettingsStore(application)
    val ttsSettings = TtsSettingsStore(application)
    val playbackSettings = PlaybackSettingsStore(application)
    val bookSettings = ru.vtext.app.data.BookSettingsStore(application)
    val bookmarks = ru.vtext.app.data.BookmarkStore(application)
    val annotations = ru.vtext.app.data.AnnotationStore(application)
    val pdfNotes = ru.vtext.app.ui.pdf.PdfNotesStore(application)
    val bookFlags = ru.vtext.app.data.BookFlagsStore(application)
    val readingStats = ru.vtext.app.data.ReadingStatsStore(application)
    /** Последняя читаемая печатная книга — для мини-плеера «Читать». */
    val readingSession = ru.vtext.app.data.ReadingSessionStore(application)
    /** Модели OCR сканов (Indra) и фоновое распознавание. */
    val ocrModels = ru.vtext.app.data.OcrModelStore(application)
    /** Справочник авторов: поиск через Wikidata и Википедию, без локальной базы. */
    val authorApi = ru.vtext.app.data.AuthorApi(application)
    val ocrRunner: ru.vtext.app.ocr.OcrRunner by lazy {
        ru.vtext.app.ocr.OcrRunner(application, repository, ocrModels, appScope)
    }

    /** Кнопки громкости листают страницы, пока открыта читалка. */
    @Volatile
    var readerPageTurnEnabled: Boolean = false

    /** Команды «предыдущая/следующая страница» из кнопок громкости. */
    val readerPageTurn = kotlinx.coroutines.flow.MutableSharedFlow<Int>(extraBufferCapacity = 4)

    // Тяжёлые части поднимаем по требованию: TTS-движок создаёт TextToSpeech,
    // аудиоплеер — ExoPlayer, а на холодном старте они не нужны.
    val ttsManager: TtsManager by lazy { TtsManager(application, ttsSettings, playbackSettings) }
    val speechEngine: SpeechEngine by lazy { ttsManager }
    private val playbackLazy = lazy {
        PlaybackCoordinator(
            application,
            progressStore,
            playbackSettings,
            speechEngine,
            bookSettings,
            bookmarks,
            ttsManager,
        )
    }
    val playback: PlaybackCoordinator get() = playbackLazy.value

    /** Озвучка, только если её уже запускали: библиотеке нужен мини-плеер. */
    val playbackOrNull: PlaybackCoordinator?
        get() = if (playbackLazy.isInitialized()) playbackLazy.value else null

    // Аудиокниги: отдельный плеер, чтобы не смешивать время с текстовыми фрагментами.
    val yandexDisk: ru.vtext.app.data.YandexDiskClient by lazy { ru.vtext.app.data.YandexDiskClient() }
    val audioRepository: AudioRepository by lazy {
        AudioRepository(application, repository, yandexDisk)
    }
    val audioProgress = AudioProgressStore(application)
    val audioPlayerSettings = ru.vtext.app.data.AudioPlayerSettingsStore(application)
    /** Скачивание облачных дорожек: качаем по одной, живёт в scope приложения. */
    val audioDownloads: ru.vtext.app.data.AudioDownloadManager by lazy {
        ru.vtext.app.data.AudioDownloadManager(
            application,
            repository,
            audioRepository,
            yandexDisk,
            appScope,
        )
    }
    /** Скачивание текстов из облака по кнопке: файл, разбор и EPUB. */
    val textDownloads: ru.vtext.app.data.TextDownloadManager by lazy {
        ru.vtext.app.data.TextDownloadManager(
            application,
            repository,
            yandexDisk,
            appScope,
        )
    }
    private val audioPlaybackLazy = lazy {
        AudioPlaybackCoordinator(
            application,
            repository,
            audioRepository,
            audioProgress,
            playbackSettings,
            yandexDisk,
            audioDownloads,
        ).also { coordinator ->
            // Скачали или удалили файл — список дорожек в плеере обновляем.
            audioDownloads.addListener { bookId -> coordinator.onTracksChanged(bookId) }
        }
    }
    val audioPlayback: AudioPlaybackCoordinator get() = audioPlaybackLazy.value

    /**
     * Плеер, только если он уже создан (ExoPlayer тяжёлый). Библиотеке нужен
     * мини-плеер, но поднимать ради него проигрыватель на старте не хочется.
     */
    val audioPlaybackOrNull: AudioPlaybackCoordinator?
        get() = if (audioPlaybackLazy.isInitialized()) audioPlaybackLazy.value else null
    val cloudLibrary: ru.vtext.app.data.CloudLibraryRepository by lazy {
        ru.vtext.app.data.CloudLibraryRepository(
            application,
            repository,
            audioRepository,
            yandexDisk,
        ) { bookId ->
            // Книги отключённой библиотеки удалены — убираем и их следы.
            progressStore.clear(bookId)
            audioProgress.clear(bookId)
            audioDownloads.forget(bookId)
            textDownloads.forget(bookId)
            audioPlayback.clearIfBook(bookId)
        }
    }
}
