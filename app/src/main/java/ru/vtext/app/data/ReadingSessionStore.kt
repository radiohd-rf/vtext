package ru.vtext.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Последняя открытая печатная книга: мини-плеер показывает её с кнопкой
 * «Читать», даже если озвучка не запускалась.
 */
data class ReadingSession(
    val bookId: String,
    val chapterIndex: Int,
    val segmentIndex: Int,
    val segmentCount: Int,
    val title: String,
    val chapterTitle: String?,
    val coverPath: String?,
    /** Когда книгу читали — по этому времени мини-плеер выбирает, что показать. */
    val updatedAt: Long = System.currentTimeMillis(),
) {
    /** Прогресс текущей главы — для каёмки сверху мини-плеера. */
    val progress: Float
        get() = if (segmentCount > 0) {
            ((segmentIndex + 1).toFloat() / segmentCount).coerceIn(0f, 1f)
        } else {
            0f
        }
}

/** Хранит последнюю читаемую книгу между запусками приложения. */
class ReadingSessionStore(context: Context) {

    private val prefs = context.getSharedPreferences("reading_session", Context.MODE_PRIVATE)
    private val _session = MutableStateFlow(read())
    val session: StateFlow<ReadingSession?> = _session.asStateFlow()

    fun remember(session: ReadingSession) {
        prefs.edit()
            .putString(KEY_BOOK, session.bookId)
            .putInt(KEY_CHAPTER, session.chapterIndex)
            .putInt(KEY_SEGMENT, session.segmentIndex)
            .putInt(KEY_COUNT, session.segmentCount)
            .putString(KEY_TITLE, session.title)
            .putString(KEY_CHAPTER_TITLE, session.chapterTitle)
            .putString(KEY_COVER, session.coverPath)
            .putLong(KEY_UPDATED, session.updatedAt)
            .apply()
        _session.value = session
    }

    fun clear() {
        prefs.edit().clear().apply()
        _session.value = null
    }

    /** Убирает сессию, только если она про эту книгу. */
    fun clearIfBook(bookId: String) {
        if (_session.value?.bookId == bookId) clear()
    }

    private fun read(): ReadingSession? {
        val bookId = prefs.getString(KEY_BOOK, null) ?: return null
        val title = prefs.getString(KEY_TITLE, null) ?: return null
        return ReadingSession(
            bookId = bookId,
            chapterIndex = prefs.getInt(KEY_CHAPTER, 0),
            segmentIndex = prefs.getInt(KEY_SEGMENT, 0),
            segmentCount = prefs.getInt(KEY_COUNT, 0),
            title = title,
            chapterTitle = prefs.getString(KEY_CHAPTER_TITLE, null),
            coverPath = prefs.getString(KEY_COVER, null),
            updatedAt = prefs.getLong(KEY_UPDATED, 0L),
        )
    }

    private companion object {
        const val KEY_BOOK = "book_id"
        const val KEY_CHAPTER = "chapter"
        const val KEY_SEGMENT = "segment"
        const val KEY_COUNT = "segments"
        const val KEY_TITLE = "title"
        const val KEY_CHAPTER_TITLE = "chapter_title"
        const val KEY_COVER = "cover"
        const val KEY_UPDATED = "updated"
    }
}
