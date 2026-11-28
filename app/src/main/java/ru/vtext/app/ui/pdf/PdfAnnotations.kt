package ru.vtext.app.ui.pdf

import android.content.Context
import android.graphics.RectF
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import ru.vtext.app.domain.parser.PdfBoxSetup
import java.util.UUID

/** Вид пометки в оригинале PDF. */
enum class PdfNoteKind {
    QUOTE,
    NOTE,
    BOOKMARK;

    companion object {
        fun fromId(id: String): PdfNoteKind =
            entries.firstOrNull { it.name == id } ?: QUOTE
    }
}

/**
 * Пометка к странице оригинала. Для цитаты и заметки хранятся индексы слов
 * в текстовом слое страницы — по ним подсветка восстанавливается без OCR.
 */
data class PdfNote(
    val id: String,
    val kind: PdfNoteKind,
    val page: Int,
    val startWord: Int = -1,
    val endWord: Int = -1,
    val text: String = "",
    val note: String = "",
    val createdAt: Long,
)

/** Пометки оригинала PDF по книге. */
class PdfNotesStore(context: Context) {

    private val prefs = context.getSharedPreferences("pdf_notes", Context.MODE_PRIVATE)

    fun list(bookId: String): List<PdfNote> {
        val raw = prefs.getString(bookId, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                PdfNote(
                    id = item.optString("id", UUID.randomUUID().toString()),
                    kind = PdfNoteKind.fromId(item.optString("kind", "QUOTE")),
                    page = item.optInt("page", 0),
                    startWord = item.optInt("startWord", -1),
                    endWord = item.optInt("endWord", -1),
                    text = item.optString("text", ""),
                    note = item.optString("note", ""),
                    createdAt = item.optLong("createdAt", 0L),
                )
            }.sortedWith(compareBy({ it.page }, { it.startWord }))
        }.getOrDefault(emptyList())
    }

    fun add(bookId: String, note: PdfNote): List<PdfNote> {
        val existing = list(bookId)
        // Закладка на страницу одна: повторный тап её снимает.
        if (note.kind == PdfNoteKind.BOOKMARK && existing.any {
                it.kind == PdfNoteKind.BOOKMARK && it.page == note.page
            }
        ) {
            return existing
        }
        val updated = (existing + note).sortedWith(compareBy({ it.page }, { it.startWord }))
        save(bookId, updated)
        return updated
    }

    fun updateNote(bookId: String, id: String, note: String): List<PdfNote> {
        val updated = list(bookId).map { item ->
            if (item.id == id) item.copy(note = note) else item
        }
        save(bookId, updated)
        return updated
    }

    fun remove(bookId: String, id: String): List<PdfNote> {
        val updated = list(bookId).filterNot { it.id == id }
        save(bookId, updated)
        return updated
    }

    fun clear(bookId: String) {
        prefs.edit().remove(bookId).apply()
    }

    private fun save(bookId: String, notes: List<PdfNote>) {
        val array = JSONArray()
        notes.forEach { note ->
            array.put(
                JSONObject().apply {
                    put("id", note.id)
                    put("kind", note.kind.name)
                    put("page", note.page)
                    put("startWord", note.startWord)
                    put("endWord", note.endWord)
                    put("text", note.text)
                    put("note", note.note)
                    put("createdAt", note.createdAt)
                },
            )
        }
        prefs.edit().putString(bookId, array.toString()).apply()
    }
}

/** Слово текстового слоя страницы. Координаты нормализованы (0..1). */
data class PdfWord(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val start: Int,
    val end: Int,
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/** Текст страницы с геометрией слов: нужен для выделения в оригинале. */
data class PdfPageText(
    val text: String,
    val words: List<PdfWord>,
) {
    /** Слово под точкой (нормализованные координаты) или ближайшее к ней. */
    fun wordAt(x: Float, y: Float): Int? {
        if (words.isEmpty()) return null
        words.forEachIndexed { index, word ->
            if (x >= word.left && x <= word.right && y >= word.top && y <= word.bottom) {
                return index
            }
        }
        // Пальцем мимо строки: берём ближайшее слово по расстоянию до центра.
        var best = -1
        var bestDistance = Float.MAX_VALUE
        words.forEachIndexed { index, word ->
            val dx = word.centerX - x
            val dy = word.centerY - y
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                bestDistance = distance
                best = index
            }
        }
        return if (best >= 0 && bestDistance <= 0.06f) best else null
    }

    fun textOf(from: Int, to: Int): String {
        if (words.isEmpty()) return ""
        val first = minOf(from, to).coerceIn(0, words.lastIndex)
        val last = maxOf(from, to).coerceIn(0, words.lastIndex)
        return text.substring(words[first].start, words[last].end)
    }

    fun rectsOf(from: Int, to: Int): List<RectF> {
        if (words.isEmpty()) return emptyList()
        val first = minOf(from, to).coerceIn(0, words.lastIndex)
        val last = maxOf(from, to).coerceIn(0, words.lastIndex)
        return (first..last).map { index ->
            val word = words[index]
            RectF(word.left, word.top, word.right, word.bottom)
        }
    }
}

/** Извлечение текстового слоя одной страницы (PDFBox). */
object PdfTextLayer {

    fun page(context: Context, file: File, pageIndex: Int): PdfPageText? {
        PdfBoxSetup.ensure()
        return runCatching {
            PDDocument.load(file).use { document ->
                if (pageIndex !in 0 until document.numberOfPages) return@use null
                val page = document.getPage(pageIndex)
                val width = page.cropBox.width.coerceAtLeast(1f)
                val height = page.cropBox.height.coerceAtLeast(1f)
                val collector = WordCollector()
                collector.startPage = pageIndex + 1
                collector.endPage = pageIndex + 1
                collector.sortByPosition = true
                collector.getText(document)
                buildPageText(collector.rawWords, width, height)
            }
        }.getOrNull()
    }

    private fun buildPageText(raw: List<RawWord>, width: Float, height: Float): PdfPageText? {
        val words = raw.mapNotNull { word ->
            val text = word.text.trim()
            if (text.isEmpty()) return@mapNotNull null
            val left = (word.left / width).coerceIn(0f, 1f)
            val right = (word.right / width).coerceIn(0f, 1f)
            val top = (word.top / height).coerceIn(0f, 1f)
            val bottom = (word.bottom / height).coerceIn(0f, 1f)
            if (right <= left || bottom <= top) return@mapNotNull null
            PdfWord(text, left, top, right, bottom, 0, 0)
        }
        if (words.isEmpty()) return null
        val builder = StringBuilder()
        var start = 0
        val withRanges = words.map { word ->
            if (builder.isNotEmpty()) builder.append(' ')
            val wordStart = builder.length
            builder.append(word.text)
            val wordEnd = builder.length
            word.copy(start = wordStart, end = wordEnd)
        }
        return PdfPageText(builder.toString(), withRanges)
    }

    private data class RawWord(
        var text: String = "",
        var left: Float = 0f,
        var top: Float = 0f,
        var right: Float = 0f,
        var bottom: Float = 0f,
    )

    private class WordCollector : PDFTextStripper() {
        val rawWords = mutableListOf<RawWord>()
        private var current: RawWord? = null

        override fun writeString(text: String, textPositions: List<TextPosition>) {
            for (position in textPositions) {
                val symbol = position.unicode ?: continue
                if (symbol.isBlank()) {
                    current = null
                    continue
                }
                val x = position.xDirAdj
                val height = position.heightDir
                val yBottom = position.yDirAdj
                val word = current ?: RawWord().also {
                    it.left = x
                    it.top = yBottom - height
                    it.right = x + position.widthDirAdj
                    it.bottom = yBottom
                    rawWords += it
                    current = it
                }
                word.text += symbol
                word.left = minOf(word.left, x)
                word.top = minOf(word.top, yBottom - height)
                word.right = maxOf(word.right, x + position.widthDirAdj)
                word.bottom = maxOf(word.bottom, yBottom)
            }
            // Конец строки — новый фрагмент начинается с нового слова.
            current = null
        }
    }
}
