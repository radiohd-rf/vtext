package ru.vtext.app.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import ru.vtext.app.VtextApp

/**
 * Один `LibraryViewModel` на все вкладки: «Мои книги», «Библиотека» и «Поиск»
 * живут внутри одного пункта навигации, поэтому видят общее состояние.
 */
@Composable
fun rememberLibraryViewModel(): LibraryViewModel {
    val context = LocalContext.current
    val container = (context.applicationContext as VtextApp).container
    val factory = LibraryViewModel.factory(
        context = context.applicationContext,
        repository = container.repository,
        progressStore = container.progressStore,
        playback = container.playback,
        audioRepository = container.audioRepository,
        audioProgress = container.audioProgress,
        bookFlags = container.bookFlags,
        annotations = container.annotations,
        pdfNotes = container.pdfNotes,
        audioDownloads = container.audioDownloads,
        textDownloads = container.textDownloads,
        readingStats = container.readingStats,
        readingSession = container.readingSession,
        ocrModels = container.ocrModels,
        ocrRunner = container.ocrRunner,
    )
    // Один VM на Activity: вкладки и экран списка «Все книги» видят одно состояние.
    val owner = context as? androidx.activity.ComponentActivity
    return if (owner != null) {
        viewModel(viewModelStoreOwner = owner, factory = factory)
    } else {
        viewModel(factory = factory)
    }
}
