package ru.vtext.app.ocr

import ru.vtext.app.domain.model.Chapter

/**
 * Режет распознанный скан на главы по заголовкам и попутно выкидывает
 * колонтитулы и номера страниц.
 *
 * Раскладку (`tsr_*`) мы не портировали, поэтому заголовок определяется
 * геометрией: он заметно выше обычных строк (крупнее кегль на странице),
 * короткий и не заканчивается точкой или запятой. Колонтитул — наоборот,
 * одна и та же строка на многих страницах; такие строки выбрасываются
 * целиком, а не только из заголовков.
 *
 * Если заголовков нашлось меньше двух, главы режутся по страницам — как
 * раньше, чтобы книга всё равно была навигабельной.
 */
object OcrChapterSplitter {

    private const val MAX_TITLE_LENGTH = 70
    private const val HEIGHT_FACTOR = 1.12f
    private const val MIN_CHAPTER_LINES = 2
    private const val RUNNING_HEADER_SHARE = 0.3f
    private const val PAGES_PER_CHAPTER_FALLBACK = 10
    private const val MAX_PAGE_NUMBER_LENGTH = 4

    fun split(pages: List<List<OcrLine>>): List<Chapter> {
        val nonEmpty = pages.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return emptyList()
        val pageCount = nonEmpty.size

        // Сколько страниц содержат строку — по этому отсеиваем колонтитулы.
        val occurrences = HashMap<String, Int>()
        for (page in nonEmpty) {
            page.map { normalize(it.text) }.filter { it.isNotEmpty() }.distinct()
                .forEach { occurrences[it] = (occurrences[it] ?: 0) + 1 }
        }
        val maxRepeat = (pageCount * RUNNING_HEADER_SHARE).coerceAtLeast(2f)

        val keptByPage = nonEmpty.mapIndexed { pageIndex, page ->
            page.filterIndexed { index, line ->
                val text = line.text.trim()
                if (text.isEmpty()) return@filterIndexed false
                if ((occurrences[normalize(text)] ?: 0) >= maxRepeat) return@filterIndexed false
                val edge = index == 0 || index == page.lastIndex
                val pageNumber = edge && isPageNumber(text)
                !pageNumber
            }
        }

        val flat = keptByPage.flatten()
        if (flat.isEmpty()) return emptyList()

        val medianHeight = median(flat.map { it.box.height })
        val isHeading = flat.map { line ->
            val text = line.text.trim()
            text.length <= MAX_TITLE_LENGTH &&
                line.box.height >= medianHeight * HEIGHT_FACTOR &&
                !endsSentence(text) &&
                text.any { it.isLetter() }
        }
        val headings = isHeading.indices.filter { isHeading[it] }

        if (headings.size < 2 &&
            !(headings.size == 1 && headings.first() >= MIN_CHAPTER_LINES)
        ) {
            return keptByPage
                .filter { it.isNotEmpty() }
                .chunked(PAGES_PER_CHAPTER_FALLBACK)
                .mapIndexed { index, chunk ->
                    val first = index * PAGES_PER_CHAPTER_FALLBACK + 1
                    val last = first + chunk.size - 1
                    Chapter(
                        title = if (first == last) "Стр. $first" else "Стр. $first–$last",
                        segments = ParagraphBuilder.build(chunk.flatten()),
                    )
                }
                .filter { it.segments.isNotEmpty() }
        }

        val chapters = ArrayList<Chapter>()
        // Хвост до первого заголовка (титул, предисловие) — отдельной главой.
        val preamble = flat.subList(0, headings.first())
        if (preamble.size >= MIN_CHAPTER_LINES) {
            val paragraphs = ParagraphBuilder.build(preamble)
            if (paragraphs.isNotEmpty()) {
                chapters += Chapter(title = "Начало", segments = paragraphs)
            }
        }
        val bounds = headings + flat.size
        for (index in headings.indices) {
            val start = bounds[index]
            val end = bounds[index + 1]
            val title = flat[start].text.trim().take(MAX_TITLE_LENGTH)
            val lines = flat.subList(start + 1, end)
            if (lines.isEmpty() && index < headings.size - 1) continue
            chapters += Chapter(
                title = title.ifBlank { "Глава ${chapters.size + 1}" },
                segments = ParagraphBuilder.build(lines).ifEmpty { listOf(title) },
            )
        }
        return chapters
    }

    private fun isPageNumber(text: String): Boolean =
        text.length <= MAX_PAGE_NUMBER_LENGTH &&
            text.all { it.isDigit() || it == '-' || it == '—' || it == ' ' }

    private fun endsSentence(text: String): Boolean {
        val last = text.lastOrNull() ?: return false
        return last in ".!?…”\"'»:;,"
    }

    private fun normalize(text: String): String = text
        .lowercase()
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2f
        } else {
            sorted[middle]
        }
    }
}
