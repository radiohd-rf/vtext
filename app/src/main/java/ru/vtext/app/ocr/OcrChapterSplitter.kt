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
    /** Сколько строк должно быть под заголовком, чтобы считать его настоящим. */
    private const val MIN_BODY_LINES = 3
    private const val RUNNING_HEADER_SHARE = 0.2f
    private const val PAGES_PER_CHAPTER_FALLBACK = 10
    private const val MAX_PAGE_NUMBER_LENGTH = 4

    fun split(pages: List<OcrPage>): List<Chapter> {
        val fromLayout = splitByLayout(pages)
        if (fromLayout != null) return fromLayout
        val lines = pages.map { it.lines }
        return splitByHeuristic(lines)
    }

    /** Главы по меткам `Section-Header` из `order.onnx`; null — меток нет. */
    private fun splitByLayout(pages: List<OcrPage>): List<Chapter>? {
        val labelled = pages.filter { it.labels.isNotEmpty() }
        if (labelled.isEmpty()) return null
        // Настоящие заголовки: метка модели плюс проверка вида текста.
        // Мусорные «Section-Header» с чертежей (латиница, обрывки) не считаем
        // ни при подсчёте, ни при резке.
        val accepted = labelled.map { page ->
            page.lines.indices.filter { index ->
                page.labels.getOrNull(index) == "Section-Header" &&
                    looksLikeHeading(page.lines[index].text)
            }.toSet()
        }
        if (accepted.sumOf { it.size } < 2) return null
        val chapters = ArrayList<Chapter>()
        var currentTitle: String? = null
        var buffer = ArrayList<OcrLine>()
        // Заголовок уже прочитан, но тела под ним ещё нет: вторая строка
        // заголовка продолжает название, а не начинает новую главу.
        var headingPending = false
        fun flush() {
            if (buffer.isEmpty()) return
            val title = currentTitle ?: "Начало"
            chapters += Chapter(title = title, segments = ParagraphBuilder.build(buffer))
            buffer = ArrayList()
        }
        labelled.forEachIndexed { pageIndex, page ->
            page.lines.forEachIndexed { index, line ->
                if (index in accepted[pageIndex]) {
                    val text = line.text.trim()
                    when {
                        buffer.isNotEmpty() -> {
                            flush()
                            currentTitle = text.ifBlank { "Глава ${chapters.size + 1}" }
                        }
                        headingPending && !currentTitle.isNullOrEmpty() -> {
                            currentTitle = "$currentTitle $text".trim()
                        }
                        else -> {
                            currentTitle = text.ifBlank { "Глава ${chapters.size + 1}" }
                        }
                    }
                    headingPending = true
                } else {
                    buffer += line
                    if (line.text.isNotBlank()) headingPending = false
                }
            }
        }
        flush()
        // Сноски и примечания не теряем: отдельная глава в конце книги.
        val footnotes = pages.flatMap { it.footnotes }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (footnotes.isNotEmpty()) {
            chapters += Chapter(title = "Примечания", segments = footnotes)
        }
        return chapters.filter { it.segments.isNotEmpty() }
    }

    private fun splitByHeuristic(pages: List<List<OcrLine>>): List<Chapter> {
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

        // Высота основного текста — по длинным строкам: подписи и колонцифры
        // в медиану не попадают и не занижают планку.
        val bodyLines = flat.filter { it.text.trim().length >= 30 }
        val bodyHeight = median(
            (if (bodyLines.size >= 20) bodyLines else flat).map { it.box.height },
        )
        val isHeading = flat.map { line ->
            val text = line.text.trim()
            val letters = text.filter { it.isLetter() }
            val allCaps = letters.isNotEmpty() && letters.all { it.isUpperCase() }
            // Заголовки в русских книгах почти всегда набраны капсом — это
            // надёжнее высоты, которая на сканах «плавает».
            allCaps &&
                looksLikeHeading(text) &&
                text.none { it.isDigit() } &&
                text.length in 3..MAX_TITLE_LENGTH &&
                line.box.height >= bodyHeight * HEIGHT_FACTOR &&
                !endsSentence(text) &&
                !text.endsWith("-") && !text.endsWith("—")
        }
        // Заголовок принимаем, только если под ним есть текст: короткие «главы»
        // на технических страницах — это подписи и обрывки строк.
        val headings = isHeading.indices
            .filter { isHeading[it] }
            .filter { index ->
                val next = isHeading.indices.firstOrNull { it > index && isHeading[it] } ?: flat.size
                next - index - 1 >= MIN_BODY_LINES
            }

        if (headings.size < 2) {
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


    /**
     * Похоже ли на заголовок: начинается с заглавной, минимум шесть букв,
     * не мусор из подписей чертежей (латиница/цифры), не подпись рисунка
     * и не обрывок слова с переносом.
     *
     * Требование «с заглавной» отсекает продолжения заголовка и подписи
     * («нарнасов с», «ментов и температурные»), а короткие обрывки («у», «CZO»)
     * отсекает минимум букв. Одно слово допускается: «ВВЕДЕНИЕ» — тоже глава.
     */
    private fun looksLikeHeading(text: String): Boolean {
        val letters = text.count { it.isLetter() }
        val latin = text.count { it in 'A'..'Z' || it in 'a'..'z' }
        val digits = text.count { it.isDigit() }
        val lower = text.lowercase()
        val firstLetter = text.firstOrNull { it.isLetter() } ?: return false
        if (letters < 6) return false
        if (!firstLetter.isUpperCase()) return false
        if (latin * 2 > letters) return false
        if (digits * 10 > text.length * 3) return false
        if (text.endsWith("-") || text.endsWith("—")) return false
        if (lower.startsWith("рис") || lower.startsWith("таблица") ||
            lower.startsWith("схема") || lower.startsWith("figure") ||
            lower.startsWith("table")
        ) {
            return false
        }
        return true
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
