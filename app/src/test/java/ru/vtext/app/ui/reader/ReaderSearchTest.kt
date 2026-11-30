package ru.vtext.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderSearchTest {

    private fun item(chapter: Int, segment: Int, text: String) =
        ReaderItem.Paragraph(chapter, segment, text)

    private val items = listOf(
        ReaderItem.Header(0, "Введение"),
        item(0, 0, "Компания Levi Strauss сохранила большинство работников."),
        item(0, 1, "Совсем другой абзац без совпадений."),
        ReaderItem.Header(1, "Глава 2"),
        item(1, 0, "Про цифровые двойники и прочее."),
        item(1, 1, "Левис и Levi снова рядом, но это уже другая глава."),
    )
    private val chapters = listOf("Введение", "Глава 2")

    @Test
    fun findsAcrossChapters() {
        val hits = ReaderSearch.search(items, chapters, "levi")
        assertEquals(2, hits.size)
        assertEquals(0, hits[0].chapterIndex)
        assertEquals(1, hits[1].chapterIndex)
        assertEquals("Введение", hits[0].chapterTitle)
        assertEquals("Глава 2", hits[1].chapterTitle)
    }

    @Test
    fun ignoresCaseAndYo() {
        val withYo = listOf(item(0, 0, "Ещё один день прошёл."))
        assertTrue(ReaderSearch.search(withYo, listOf("Глава"), "еще").isNotEmpty())
        assertTrue(ReaderSearch.search(withYo, listOf("Глава"), "прошел").isNotEmpty())
        assertTrue(ReaderSearch.search(withYo, listOf("Глава"), "ЕЩЁ").isNotEmpty())
    }

    @Test
    fun ignoresWhitespaceDifference() {
        val text = listOf(item(0, 0, "слово   и\n\nещё слово"))
        assertTrue(ReaderSearch.search(text, listOf("Глава"), "и ещё").isNotEmpty())
    }

    @Test
    fun snippetHighlightsMatch() {
        val long = "начало ".repeat(30) + "Цифровой двойник" + " хвост".repeat(30)
        val hits = ReaderSearch.search(listOf(item(0, 0, long)), listOf("Глава"), "двойник")
        assertEquals(1, hits.size)
        val hit = hits[0]
        val found = hit.snippet.substring(hit.matchStart, hit.matchStart + hit.matchLength)
        assertEquals("двойник", found.lowercase())
        assertTrue(hit.snippet.startsWith("…"))
        assertTrue(hit.snippet.endsWith("…"))
    }

    @Test
    fun ignoresShortQuery() {
        assertTrue(ReaderSearch.search(items, chapters, "l").isEmpty())
        assertTrue(ReaderSearch.search(items, chapters, " ").isEmpty())
    }

    @Test
    fun resetsRegexSpecials() {
        val text = listOf(item(0, 0, "Цена 100 (руб.) за штуку"))
        assertTrue(ReaderSearch.search(text, listOf("Глава"), "(руб.)").isNotEmpty())
        assertTrue(ReaderSearch.search(text, listOf("Глава"), "100").isNotEmpty())
    }

    @Test
    fun percentGrowsThroughBook() {
        val hits = ReaderSearch.search(items, chapters, "levi")
        assertTrue(hits[1].percent > hits[0].percent)
    }
}
