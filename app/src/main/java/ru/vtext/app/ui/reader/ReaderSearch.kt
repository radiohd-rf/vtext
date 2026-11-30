package ru.vtext.app.ui.reader

import kotlin.math.roundToInt

/** Найденный фрагмент: куда перейти, что показать в списке и где подсветить. */
data class ReaderSearchHit(
    /** Индекс элемента в ленте читалки — по нему считаем процент. */
    val itemIndex: Int,
    val chapterIndex: Int,
    val segmentIndex: Int,
    val chapterTitle: String,
    val snippet: String,
    /** Начало совпадения внутри [snippet]. */
    val matchStart: Int,
    val matchLength: Int,
    val percent: Int,
)

/**
 * Поиск по книге: ищет по абзацам, которые уже лежат в памяти читалки.
 *
 * Регистр не важен, «е» и «ё» считаются одной буквой, пробелы в запросе
 * совпадают с любым числом пробелов и переводов строк. Сниппет — кусок
 * абзаца вокруг совпадения с заменой переводов строки на пробелы (длина
 * не меняется, поэтому позиция совпадения остаётся верной).
 */
object ReaderSearch {

    private const val SNIPPET_RADIUS = 48

    private fun regexFor(query: String): Regex? =
        runCatching { Regex(patternFor(query), RegexOption.IGNORE_CASE) }.getOrNull()

    fun search(
        items: List<ReaderItem>,
        chapters: List<String>,
        query: String,
        limit: Int = 200,
    ): List<ReaderSearchHit> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        val regex = regexFor(trimmed) ?: return emptyList()
        val result = mutableListOf<ReaderSearchHit>()
        items.forEachIndexed { index, item ->
            if (result.size >= limit) return@forEachIndexed
            if (item !is ReaderItem.Paragraph) return@forEachIndexed
            val text = item.text
            if (text.isEmpty()) return@forEachIndexed
            val first = regex.find(text) ?: return@forEachIndexed
            val start = (first.range.first - SNIPPET_RADIUS).coerceAtLeast(0)
            val end = (first.range.last + 1 + SNIPPET_RADIUS).coerceAtMost(text.length)
            val raw = text.substring(start, end).replace('\n', ' ')
            val prefix = if (start > 0) "…" else ""
            val suffix = if (end < text.length) "…" else ""
            result += ReaderSearchHit(
                itemIndex = index,
                chapterIndex = item.chapterIndex,
                segmentIndex = item.segmentIndex,
                chapterTitle = chapters.getOrNull(item.chapterIndex).orEmpty(),
                snippet = prefix + raw + suffix,
                matchStart = prefix.length + (first.range.first - start),
                matchLength = first.range.last + 1 - first.range.first,
                percent = if (items.isEmpty()) {
                    0
                } else {
                    (index * 100.0 / items.size).roundToInt().coerceIn(0, 100)
                },
            )
        }
        return result
    }

    /** Сколько совпадений в книге — для подписи «N результатов». */
    fun count(items: List<ReaderItem>, query: String): Int {
        val trimmed = query.trim()
        if (trimmed.length < 2) return 0
        val regex = regexFor(trimmed) ?: return 0
        return items.sumOf { item ->
            if (item is ReaderItem.Paragraph) regex.findAll(item.text).count() else 0
        }
    }

    /** Регекс: «е»/«ё» взаимозаменяемы, пробел — любой пробельный блок. */
    private fun patternFor(query: String): String = buildString {
        query.forEach { char ->
            when {
                char.isWhitespace() -> append("\\s+")
                char == 'е' || char == 'ё' || char == 'Е' || char == 'Ё' -> append("[её]")
                else -> append(Regex.escape(char.toString()))
            }
        }
    }
}
