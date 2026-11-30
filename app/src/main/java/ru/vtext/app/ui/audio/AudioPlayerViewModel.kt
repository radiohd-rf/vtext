package ru.vtext.app.ui.audio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import ru.vtext.app.data.AudioBookmark
import ru.vtext.app.data.AudioDownloadManager
import ru.vtext.app.player.audio.AudioPlaybackCoordinator
import ru.vtext.app.player.audio.AudioPlayerState

class AudioPlayerViewModel(
    private val coordinator: AudioPlaybackCoordinator,
    private val downloads: AudioDownloadManager,
) : ViewModel() {

    val state = coordinator.state

    /** path дорожки -> прогресс загрузки; пусто, когда ничего не качается. */
    val downloadStates = downloads.states

    fun load(bookId: String, autoPlay: Boolean = false) {
        if (state.value.bookId == bookId) {
            // Уже открыта: перечитываем папку — могли добавить новые файлы.
            coordinator.refreshTracks(bookId)
            return
        }
        coordinator.load(bookId, autoPlay)
    }

    fun togglePlay() = coordinator.togglePlay()

    fun seekTo(positionMs: Long) = coordinator.seekTo(positionMs)

    fun seekBy(deltaMs: Long) = coordinator.seekBy(deltaMs)

    fun nextChapter() = coordinator.nextChapter()

    fun previousChapter() = coordinator.previousChapter()

    fun selectChapter(index: Int) = coordinator.selectChapter(index)

    fun setSpeed(value: Float) = coordinator.setSpeed(value)

    fun setSleepTimer(minutes: Int?) = coordinator.setSleepTimer(minutes)

    fun sleepUntilChapterEnd() = coordinator.setSleepUntilChapterEnd()

    fun addBookmark(label: String) = coordinator.addBookmark(label)

    fun removeBookmark(id: String) = coordinator.removeBookmark(id)

    fun jumpToBookmark(bookmark: AudioBookmark) = coordinator.jumpToBookmark(bookmark)

    /** Ставит в очередь всю книгу (уже скачанное пропускается). */
    fun downloadBook() {
        val current = state.value
        val bookId = current.bookId ?: return
        downloads.enqueueBook(bookId, current.tracks)
    }

    fun downloadTrack(index: Int) {
        val current = state.value
        val bookId = current.bookId ?: return
        val track = current.tracks.getOrNull(index) ?: return
        downloads.enqueue(bookId, track)
    }

    fun cancelDownloads() {
        state.value.bookId?.let(downloads::cancel)
    }

    fun cancelDownload(index: Int) {
        val current = state.value
        val bookId = current.bookId ?: return
        val track = current.tracks.getOrNull(index) ?: return
        downloads.cancelTrack(bookId, track.path)
    }

    /** Удаляет с устройства все скачанные файлы книги. */
    fun removeDownloads() {
        val bookId = state.value.bookId ?: return
        viewModelScope.launch { downloads.removeAll(bookId) }
    }

    fun removeDownload(index: Int) {
        val current = state.value
        val bookId = current.bookId ?: return
        val track = current.tracks.getOrNull(index) ?: return
        viewModelScope.launch { downloads.removeTrack(bookId, track) }
    }

    fun clearFailure(path: String) {
        state.value.bookId?.let { downloads.clearFailure(it, path) }
    }

    override fun onCleared() {
        // Плеер принадлежит Application: не останавливаем воспроизведение при уходе с экрана.
        super.onCleared()
    }

    companion object {
        fun factory(
            coordinator: AudioPlaybackCoordinator,
            downloads: AudioDownloadManager,
        ) = viewModelFactory {
            initializer { AudioPlayerViewModel(coordinator, downloads) }
        }
    }
}

/** Удобные производные значения для UI. */
val AudioPlayerState.canGoNext: Boolean get() = chapterIndex < tracks.lastIndex
val AudioPlayerState.canGoPrevious: Boolean get() = chapterIndex > 0 || positionMs > 3000
