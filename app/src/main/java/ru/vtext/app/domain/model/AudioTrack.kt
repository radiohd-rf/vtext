package ru.vtext.app.domain.model

/** Одна дорожка аудиокниги: файл и время начала внутри него. */
data class AudioTrack(
    val title: String,
    val path: String,
    val durationMs: Long,
    val startMs: Long = 0,
    /** true — path это путь внутри публичной папки Яндекс.Диска, а не файл на устройстве. */
    val remote: Boolean = false,
    /** Размер файла в байтах; 0 — неизвестен. */
    val sizeBytes: Long = 0L,
    /**
     * Путь к скачанной с облака копии. Заполнен, только когда дорожка уже
     * лежит на устройстве: тогда она играет локально, а [path] остаётся
     * облачным путём для повторной сверки с папкой.
     */
    val localPath: String? = null,
)
