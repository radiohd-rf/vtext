package ru.vtext.app.data

import android.content.Context

/** Статус книги в библиотеке: обычная, «хочу прочитать» или прочитанная. */
enum class BookStatus {
    NONE,
    READ;

    companion object {
        fun fromId(id: String): BookStatus =
            entries.firstOrNull { it.name == id } ?: NONE
    }
}

/** Пометки книги: избранное, статус, время открытия и личная полка. */
data class BookFlags(
    val favorite: Boolean = false,
    val status: BookStatus = BookStatus.NONE,
    val lastOpenedAt: Long = 0L,
    /** Книга добавлена в «Мои книги» (у локальных книг это всегда так). */
    val inMyBooks: Boolean = false,
)

/**
 * Пометки библиотеки (избранное, «прочитано») и время
 * последнего открытия. Хранятся отдельно от meta.json: так их можно менять,
 * не перезаписывая разобранную книгу и не сбрасывая кэш глав.
 */
class BookFlagsStore(context: Context) {

    private val prefs = context.getSharedPreferences("book_flags", Context.MODE_PRIVATE)

    fun all(): Map<String, BookFlags> {
        val result = HashMap<String, BookFlags>()
        val ids = HashSet<String>()
        prefs.all.keys.forEach { key ->
            when {
                key.startsWith(FAVORITE) -> ids += key.removePrefix(FAVORITE)
                key.startsWith(STATUS) -> ids += key.removePrefix(STATUS)
                key.startsWith(OPENED) -> ids += key.removePrefix(OPENED)
                key.startsWith(MINE) -> ids += key.removePrefix(MINE)
            }
        }
        ids.forEach { id -> get(id).let { flags -> result[id] = flags } }
        return result
    }

    fun get(bookId: String): BookFlags = BookFlags(
        favorite = prefs.getBoolean(FAVORITE + bookId, false),
        status = BookStatus.fromId(prefs.getString(STATUS + bookId, null).orEmpty()),
        lastOpenedAt = prefs.getLong(OPENED + bookId, 0L),
        inMyBooks = prefs.getBoolean(MINE + bookId, false),
    )

    fun setFavorite(bookId: String, value: Boolean) {
        prefs.edit().putBoolean(FAVORITE + bookId, value).apply()
    }

    fun setStatus(bookId: String, status: BookStatus) {
        if (status == BookStatus.NONE) {
            prefs.edit().remove(STATUS + bookId).apply()
        } else {
            prefs.edit().putString(STATUS + bookId, status.name).apply()
        }
    }

    fun markOpened(bookId: String, at: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(OPENED + bookId, at).apply()
    }

    fun setInMyBooks(bookId: String, value: Boolean) {
        if (value) {
            prefs.edit().putBoolean(MINE + bookId, true).apply()
        } else {
            prefs.edit().remove(MINE + bookId).apply()
        }
    }

    /**
     * Одноразовая миграция: до появления «Моих книг» домашним экраном была
     * библиотека, поэтому все существующие облачные книги считаем добавленными.
     * Новые книги из каталога после миграции требуют явного добавления.
     */
    /**
     * Встроенная школьная библиотека не должна лежать на личной полке:
     * книги из неё появляются в «Моих книгах» только когда их начали читать.
     */
    fun unmarkSchoolBooksOnce(bookIds: Collection<String>) {
        if (prefs.getBoolean("school_unmined", false)) return
        bookIds.forEach { setInMyBooks(it, false) }
        prefs.edit().putBoolean("school_unmined", true).apply()
    }

    fun migrateMyBooksOnce(bookIds: Collection<String>) {
        if (prefs.getBoolean(MINE_MIGRATED, false)) return
        val editor = prefs.edit()
        bookIds.forEach { id ->
            if (!prefs.contains(MINE + id)) editor.putBoolean(MINE + id, true)
        }
        editor.putBoolean(MINE_MIGRATED, true).apply()
    }

    fun clear(bookId: String) {
        prefs.edit()
            .remove(FAVORITE + bookId)
            .remove(STATUS + bookId)
            .remove(OPENED + bookId)
            .remove(MINE + bookId)
            .apply()
    }

    private companion object {
        const val FAVORITE = "fav_"
        const val STATUS = "status_"
        const val OPENED = "opened_"
        const val MINE = "mine_"
        const val MINE_MIGRATED = "mine_migrated"
    }
}
