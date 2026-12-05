package ru.vtext.app.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Резка OCR-текста на главы по заголовкам — без моделей и устройства. */
class OcrChapterSplitterTest {

    private fun line(text: String, y: Float, height: Float = 20f): OcrLine = OcrLine(
        box = LineBox(80f, y, 520f, y + height, 0.95f),
        text = text,
    )

    private fun page(vararg lines: OcrLine): OcrPage =
        OcrPage(lines.toList(), ParagraphBuilder.build(lines.toList()))

    @Test
    fun splitsByTallShortLines() {
        val pages = listOf(
            page(
                line("СКОРО ВЕСНА", 100f, 34f),
                line("Первый абзац книги, он длинный и обычный.", 160f),
                line("Второй абзац продолжает текст главы.", 200f),
                line("Третий абзац заканчивает первую главу.", 240f),
            ),
            page(
                line("ВТОРАЯ ЧАСТЬ", 100f, 34f),
                line("Здесь начинается вторая часть книги.", 160f),
                line("Её текст идёт дальше на этой странице.", 200f),
                line("И заканчивается третьей строкой.", 240f),
            ),
        )
        val chapters = OcrChapterSplitter.split(pages)
        assertEquals(2, chapters.size)
        assertEquals("СКОРО ВЕСНА", chapters[0].title)
        assertEquals("ВТОРАЯ ЧАСТЬ", chapters[1].title)
        assertTrue(chapters[0].segments.first().contains("Первый абзац"))
    }

    @Test
    fun dropsRunningHeadersAndPageNumbers() {
        val pages = listOf(
            page(
                line("ИВАН ПЕТРОВ КНИГА О ВСЁМ", 40f),
                line("Первый абзац первой страницы.", 160f),
                line("1", 1200f, 16f),
            ),
            page(
                line("ИВАН ПЕТРОВ КНИГА О ВСЁМ", 40f),
                line("Второй абзац второй страницы.", 160f),
                line("2", 1200f, 16f),
            ),
        )
        val chapters = OcrChapterSplitter.split(pages)
        // Заголовков нет — падаем на страницы, но колонтитул и номера выброшены.
        assertEquals(1, chapters.size)
        val text = chapters[0].segments.joinToString(" ")
        assertTrue(text.contains("Первый абзац"))
        assertTrue(text.contains("Второй абзац"))
        assertTrue(!text.contains("ИВАН ПЕТРОВ"))
        assertTrue(!text.endsWith(" 1") && !text.endsWith(" 2"))
    }

    @Test
    fun fallsBackToPagesWithoutHeadings() {
        val pages = (1..3).map { index ->
            page(
                line("Обычная строка номер $index без заголовка.", 200f),
                line("Ещё одна строка той же страницы.", 240f),
            )
        }
        val chapters = OcrChapterSplitter.split(pages)
        assertEquals(1, chapters.size)
        assertEquals("Стр. 1–3", chapters[0].title)
    }

    @Test
    fun keepsPreambleBeforeFirstHeading() {
        val pages = listOf(
            page(
                line("Предисловие без заголовка.", 100f),
                line("Ещё строка предисловия.", 140f),
                line("ГЛАВА ПЕРВАЯ", 300f, 34f),
                line("Текст первой главы.", 360f),
                line("Вторая строка той же главы.", 400f),
                line("Третья строка той же главы.", 440f),
                line("ГЛАВА ВТОРАЯ", 700f, 34f),
                line("Текст второй главы.", 760f),
                line("Ещё строка второй главы.", 800f),
                line("И ещё одна строка.", 840f),
            ),
        )
        val chapters = OcrChapterSplitter.split(pages)
        assertEquals(3, chapters.size)
        assertEquals("Начало", chapters[0].title)
        assertEquals("ГЛАВА ПЕРВАЯ", chapters[1].title)
        assertEquals("ГЛАВА ВТОРАЯ", chapters[2].title)
    }

    @Test
    fun splitsBySectionHeaderLabels() {
        val first = OcrPage(
            lines = listOf(
                line("ПЕРВАЯ ЧАСТЬ", 100f, 34f),
                line("Текст первой части идёт здесь.", 160f),
                line("И продолжается на этой странице.", 200f),
            ),
            paragraphs = emptyList(),
            labels = listOf("Section-Header", "Text", "Text"),
        )
        val second = OcrPage(
            lines = listOf(
                line("ВТОРАЯ ЧАСТЬ", 100f, 34f),
                line("Текст второй части.", 160f),
                line("Ещё строка второй части.", 200f),
            ),
            paragraphs = emptyList(),
            labels = listOf("Section-Header", "Text", "Text"),
        )
        val chapters = OcrChapterSplitter.split(listOf(first, second))
        assertEquals(2, chapters.size)
        assertEquals("ПЕРВАЯ ЧАСТЬ", chapters[0].title)
        assertEquals("ВТОРАЯ ЧАСТЬ", chapters[1].title)
        assertTrue(chapters[0].segments.first().contains("Текст первой части"))
    }

    @Test
    fun ignoresJunkSectionHeaders() {
        val first = OcrPage(
            lines = listOf(
                line("TELEETTEE(EERET", 90f, 30f),
                line("НАСТОЯЩИЙ ЗАГОЛОВОК", 140f, 34f),
                line("Текст первой главы книги.", 200f),
                line("Ещё одна строка текста главы.", 240f),
                line("И третья строка текста.", 280f),
            ),
            paragraphs = emptyList(),
            labels = listOf("Section-Header", "Section-Header", "Text", "Text", "Text"),
        )
        val second = OcrPage(
            lines = listOf(
                line("Рис. 7. План конструкций", 90f, 30f),
                line("ВТОРОЙ ЗАГОЛОВОК", 140f, 34f),
                line("Текст второй главы книги.", 200f),
                line("Ещё одна строка текста.", 240f),
                line("И последняя строка текста.", 280f),
            ),
            paragraphs = emptyList(),
            labels = listOf("Section-Header", "Section-Header", "Text", "Text", "Text"),
        )
        val chapters = OcrChapterSplitter.split(listOf(first, second))
        val titles = chapters.map { it.title }
        // Мусор остаётся в тексте, но глав из него не делаем.
        assertFalse("TELEETTEE(EERET" in titles)
        assertFalse("Рис. 7. План конструкций" in titles)
        assertTrue("НАСТОЯЩИЙ ЗАГОЛОВОК" in titles)
        assertTrue("ВТОРОЙ ЗАГОЛОВОК" in titles)
    }

    @Test
    fun keepsFootnotesInSeparateChapter() {
        val first = OcrPage(
            lines = listOf(
                line("ПЕРВАЯ ЧАСТЬ", 90f, 34f),
                line("Текст первой части книги.", 150f),
                line("Ещё строка первой части.", 190f),
            ),
            paragraphs = emptyList(),
            labels = listOf("Section-Header", "Text", "Text"),
            footnotes = listOf("* Сноска про источники."),
        )
        val second = OcrPage(
            lines = listOf(
                line("ВТОРАЯ ЧАСТЬ", 90f, 34f),
                line("Текст второй части книги.", 150f),
                line("Ещё строка второй части.", 190f),
            ),
            paragraphs = emptyList(),
            labels = listOf("Section-Header", "Text", "Text"),
            footnotes = listOf("** Вторая сноска."),
        )
        val chapters = OcrChapterSplitter.split(listOf(first, second))
        assertEquals(3, chapters.size)
        assertEquals("Примечания", chapters.last().title)
        assertEquals(2, chapters.last().segments.size)
    }

    @Test
    fun junkHeadingBetweenParagraphsDoesNotSplitChapter() {
        val page = OcrPage(
            lines = listOf(
                line("НАЧАЛО КНИГИ", 90f, 34f),
                line("Первый абзац текста книги.", 150f),
                line("Второй абзац текста книги.", 190f),
                line("CZO", 230f, 34f),
                line("Третий абзац текста книги.", 290f),
                line("Четвёртый абзац текста книги.", 330f),
            ),
            paragraphs = emptyList(),
            labels = listOf("Section-Header", "Text", "Text", "Section-Header", "Text", "Text"),
        )
        val first = OcrPage(
            lines = listOf(
                line("ПЕРВАЯ ЧАСТЬ", 90f, 34f),
                line("Текст первой части книги.", 150f),
                line("Ещё строка первой части.", 190f),
            ),
            paragraphs = emptyList(),
            labels = listOf("Section-Header", "Text", "Text"),
        )
        val chapters = OcrChapterSplitter.split(listOf(page, first))
        assertEquals(2, chapters.size)
        assertEquals("НАЧАЛО КНИГИ", chapters[0].title)
        assertTrue(chapters[0].segments.any { it.contains("Третий абзац") })
        assertEquals("ПЕРВАЯ ЧАСТЬ", chapters[1].title)
    }

    @Test
    fun joinsTwoLineHeading() {
        val first = OcrPage(
            lines = listOf(
                line("ВЫСОТНЫЕ", 80f, 40f),
                line("ЗДАНИЯ МОСКВЫ", 130f, 36f),
                line("Текст первой главы книги.", 200f),
                line("Ещё строка первой главы.", 240f),
                line("И последняя строка главы.", 280f),
            ),
            paragraphs = emptyList(),
            labels = listOf("Section-Header", "Section-Header", "Text", "Text", "Text"),
        )
        val second = OcrPage(
            lines = listOf(
                line("ВТОРАЯ ЧАСТЬ", 80f, 36f),
                line("Текст второй части книги.", 200f),
                line("Ещё строка второй части.", 240f),
                line("И последняя строка части.", 280f),
            ),
            paragraphs = emptyList(),
            labels = listOf("Section-Header", "Text", "Text", "Text"),
        )
        val chapters = OcrChapterSplitter.split(listOf(first, second))
        assertEquals(2, chapters.size)
        assertEquals("ВЫСОТНЫЕ ЗДАНИЯ МОСКВЫ", chapters[0].title)
        assertEquals("ВТОРАЯ ЧАСТЬ", chapters[1].title)
    }
}
