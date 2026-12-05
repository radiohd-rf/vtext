package ru.vtext.app.ocr

import org.junit.Assert.assertEquals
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
}
