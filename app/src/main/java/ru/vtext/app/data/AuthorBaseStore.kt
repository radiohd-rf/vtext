package ru.vtext.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * База российских авторов: скачивается с публичной папки Яндекс.Диска
 * и лежит локально в `filesDir/authors/authors.db`.
 *
 * В приложении база не поставляется — это отдельный архив (~13 МБ), который
 * обновляется сравнением версии из `manifest.json`.
 */
class AuthorBaseStore(
    private val context: Context,
    private val client: YandexDiskClient = YandexDiskClient(),
) {

    data class State(
        val installedVersion: String? = null,
        val remoteVersion: String? = null,
        /** Что уже лежит локально: версия, число авторов и произведений. */
        val authors: Int = 0,
        val works: Int = 0,
        val bytes: Long = 0,
        val checking: Boolean = false,
        val downloading: Boolean = false,
        val progress: Float = 0f,
        val error: String? = null,
    ) {
        val installed: Boolean get() = installedVersion != null
        val updateAvailable: Boolean
            get() = installedVersion != null && remoteVersion != null &&
                remoteVersion != installedVersion
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null
    private var tempZip: File? = null

    val dir: File get() = File(context.filesDir, "authors")
    val dbFile: File get() = File(dir, "authors.db")

    /** Открывает локальную базу только на чтение; null — если ещё не скачана. */
    fun open(): SQLiteDatabase? = runCatching {
        if (!dbFile.isFile) return null
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
    }.getOrNull()

    /** Проверяет манифест в облаке: есть ли версия новее. */
    fun refresh(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = _state.value.copy(checking = true, error = null)
            try {
                val manifest = fetchManifest()
                _state.value = _state.value.copy(
                    checking = false,
                    remoteVersion = manifest.optString("version").ifBlank { null },
                    error = null,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                _state.value = _state.value.copy(
                    checking = false,
                    error = error.message ?: "не удалось проверить обновления",
                )
            }
        }
    }

    /** Скачивает и распаковывает базу. */
    fun download(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = _state.value.copy(downloading = true, progress = 0f, error = null)
            try {
                val manifest = fetchManifest()
                val version = manifest.optString("version")
                val zipInfo = manifest.optJSONObject("zip")
                val zipName = zipInfo?.optString("name") ?: ZIP_NAME
                val expectedSize = zipInfo?.optLong("size", 0L) ?: 0L
                val expectedHash = zipInfo?.optString("sha256").orEmpty()

                if (version.isNotBlank() && version == _state.value.installedVersion &&
                    dbFile.isFile
                ) {
                    _state.value = _state.value.copy(
                        downloading = false,
                        remoteVersion = version,
                        progress = 1f,
                    )
                    return@launch
                }

                tempZip = File(context.cacheDir, "authors-download.zip").also {
                    if (it.exists()) it.delete()
                }
                client.downloadTo(PUBLIC_KEY, "/$zipName", tempZip!!) { downloaded ->
                    if (expectedSize > 0) {
                        _state.value = _state.value.copy(
                            progress = (downloaded.toFloat() / expectedSize).coerceIn(0f, 1f),
                        )
                    }
                }

                val hash = sha256(tempZip!!)
                if (expectedHash.isNotBlank() && !hash.equals(expectedHash, ignoreCase = true)) {
                    error("Архив скачался с ошибкой (хеш не совпал)")
                }

                val unpacked = File(dir, "authors.db.tmp")
                dir.mkdirs()
                unpackZip(tempZip!!, unpacked)
                if (dbFile.exists()) dbFile.delete()
                if (!unpacked.renameTo(dbFile)) {
                    unpacked.copyTo(dbFile, overwrite = true)
                    unpacked.delete()
                }

                val authors = manifest.optInt("authors", 0)
                val works = manifest.optInt("works", 0)
                val bytes = manifest.optJSONObject("db")?.optLong("size", 0L) ?: 0L
                prefs.edit()
                    .putString(KEY_VERSION, version)
                    .putInt(KEY_AUTHORS, authors)
                    .putInt(KEY_WORKS, works)
                    .putLong(KEY_BYTES, bytes)
                    .apply()
                _state.value = State(
                    installedVersion = version,
                    remoteVersion = version,
                    authors = authors,
                    works = works,
                    bytes = bytes,
                    progress = 1f,
                )
            } catch (cancel: CancellationException) {
                _state.value = _state.value.copy(downloading = false, progress = 0f)
                throw cancel
            } catch (error: Exception) {
                _state.value = _state.value.copy(
                    downloading = false,
                    error = error.message ?: "не удалось скачать базу",
                )
            } finally {
                tempZip?.delete()
                tempZip = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        tempZip?.delete()
        tempZip = null
        _state.value = _state.value.copy(downloading = false, progress = 0f)
    }

    /** Удаляет локальную копию; облако не трогает. */
    fun delete() {
        cancel()
        runCatching { dbFile.delete() }
        prefs.edit()
            .remove(KEY_VERSION)
            .remove(KEY_AUTHORS)
            .remove(KEY_WORKS)
            .remove(KEY_BYTES)
            .apply()
        _state.value = State(remoteVersion = _state.value.remoteVersion)
    }

    // ------------------------------------------------------------------
    // Поиск и карточки
    // ------------------------------------------------------------------

    data class AuthorHit(
        val qid: String,
        val name: String,
        val birth: Int?,
        val death: Int?,
        val citizenship: String,
        val occupations: String,
        val summary: String,
        val image: String,
        val ruwiki: String,
        val pd: String,
    )

    data class WorkHit(
        val qid: String,
        val author: String,
        val title: String,
        val year: Int?,
        val genre: String,
        val description: String,
        val authorName: String?,
        val ruwiki: String,
    )

    suspend fun searchAuthors(query: String, limit: Int = 30): List<AuthorHit> =
        withContext(Dispatchers.IO) {
            // Слова ищем в любом порядке: «Пушкин Александр Сергеевич»
            // и «Александр Сергеевич Пушкин» дают одно и то же.
            val tokens = tokensOf(query)
            if (tokens.isEmpty()) return@withContext emptyList()
            val where = tokens.joinToString(" AND ") { "name_norm LIKE ?" }
            val args = tokens.map { "%$it%" } + limit.toString()
            val database = open() ?: return@withContext emptyList()
            database.use { db ->
                db.rawQuery(
                    "SELECT qid, name, birth, death, citizenship, occupations, summary, " +
                        "image, ruwiki, pd FROM authors WHERE $where " +
                        "ORDER BY death IS NULL, death LIMIT ?",
                    args.toTypedArray(),
                ).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(authorFrom(cursor))
                    }
                }
            }
        }

    suspend fun searchWorks(query: String, limit: Int = 30): List<WorkHit> =
        withContext(Dispatchers.IO) {
            val tokens = tokensOf(query)
            if (tokens.isEmpty()) return@withContext emptyList()
            val where = tokens.joinToString(" AND ") { "w.title_norm LIKE ?" }
            val args = tokens.map { "%$it%" } + limit.toString()
            val database = open() ?: return@withContext emptyList()
            database.use { db ->
                db.rawQuery(
                    "SELECT w.qid, w.author, w.title, w.year, w.genre, w.description, a.name, w.ruwiki " +
                        "FROM works w LEFT JOIN authors a ON a.qid = w.author " +
                        "WHERE $where ORDER BY w.year IS NULL, w.year LIMIT ?",
                    args.toTypedArray(),
                ).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(workFrom(cursor))
                    }
                }
            }
        }

    suspend fun author(qid: String): AuthorHit? = withContext(Dispatchers.IO) {
        val database = open() ?: return@withContext null
        database.use { db ->
            db.rawQuery(
                "SELECT qid, name, birth, death, citizenship, occupations, summary, " +
                    "image, ruwiki, pd FROM authors WHERE qid = ?",
                arrayOf(qid),
            ).use { cursor ->
                if (cursor.moveToNext()) authorFrom(cursor) else null
            }
        }
    }

    suspend fun worksOf(qid: String, limit: Int = 300): List<WorkHit> =
        withContext(Dispatchers.IO) {
            val database = open() ?: return@withContext emptyList()
            database.use { db ->
                db.rawQuery(
                    "SELECT w.qid, w.author, w.title, w.year, w.genre, w.description, a.name, w.ruwiki " +
                        "FROM works w LEFT JOIN authors a ON a.qid = w.author " +
                        "WHERE w.author = ? ORDER BY w.year IS NULL, w.year LIMIT ?",
                    arrayOf(qid, limit.toString()),
                ).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(workFrom(cursor))
                    }
                }
            }
        }

    suspend fun work(qid: String): WorkHit? = withContext(Dispatchers.IO) {
        val database = open() ?: return@withContext null
        database.use { db ->
            db.rawQuery(
                "SELECT w.qid, w.author, w.title, w.year, w.genre, w.description, a.name, w.ruwiki " +
                    "FROM works w LEFT JOIN authors a ON a.qid = w.author " +
                    "WHERE w.qid = ? LIMIT 1",
                arrayOf(qid),
            ).use { cursor ->
                if (cursor.moveToNext()) workFrom(cursor) else null
            }
        }
    }

    suspend fun worksCount(qid: String): Int = withContext(Dispatchers.IO) {
        val database = open() ?: return@withContext 0
        database.use { db ->
            db.rawQuery("SELECT COUNT(*) FROM works WHERE author = ?", arrayOf(qid)).use { cursor ->
                if (cursor.moveToNext()) cursor.getInt(0) else 0
            }
        }
    }

    private fun authorFrom(cursor: android.database.Cursor) = AuthorHit(
        qid = cursor.getString(0),
        name = cursor.getString(1),
        birth = cursor.getIntOrNull(2),
        death = cursor.getIntOrNull(3),
        citizenship = cursor.getString(4).orEmpty(),
        occupations = cursor.getString(5).orEmpty(),
        summary = cursor.getString(6).orEmpty(),
        image = cursor.getString(7).orEmpty(),
        ruwiki = cursor.getString(8).orEmpty(),
        pd = cursor.getString(9).orEmpty(),
    )

    private fun workFrom(cursor: android.database.Cursor) = WorkHit(
        qid = cursor.getString(0),
        author = cursor.getString(1).orEmpty(),
        title = cursor.getString(2).orEmpty(),
        year = cursor.getIntOrNull(3),
        genre = cursor.getString(4).orEmpty(),
        description = cursor.getString(5).orEmpty(),
        authorName = cursor.getString(6),
        ruwiki = cursor.getString(7).orEmpty(),
    )

    private fun android.database.Cursor.getIntOrNull(index: Int): Int? =
        if (isNull(index)) null else getInt(index)

    /** Слова запроса длиной от двух символов, не больше шести. */
    private fun tokensOf(query: String): List<String> = normalize(query)
        .split(' ')
        .filter { it.length >= 2 }
        .take(6)

    /** Тот же ключ, что при сборке: нижний регистр, ё→е, без пунктуации. */
    private fun normalize(text: String): String = text
        .lowercase()
        .replace('ё', 'е')
        .replace(Regex("[^\\p{L}\\p{N}\\s-]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private suspend fun fetchManifest(): JSONObject = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "authors-manifest.json")
        try {
            client.downloadTo(PUBLIC_KEY, "/$MANIFEST_NAME", file)
            JSONObject(file.readText())
        } finally {
            file.delete()
        }
    }

    private fun unpackZip(zip: File, target: File) {
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                if (entry.isDirectory) continue
                if (entry.name.substringAfterLast('/') != "authors.db") continue
                target.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                }
                return
            }
        }
        error("В архиве нет файла authors.db")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun loadState(): State = State(
        installedVersion = prefs.getString(KEY_VERSION, null),
        authors = prefs.getInt(KEY_AUTHORS, 0),
        works = prefs.getInt(KEY_WORKS, 0),
        bytes = prefs.getLong(KEY_BYTES, 0L),
    )

    companion object {
        /** Публичная папка с базой: authors-db.zip, manifest.json, LICENSE-DATA.txt. */
        const val PUBLIC_KEY = "https://disk.yandex.ru/d/eoACx6KmNTr7Fg"
        private const val MANIFEST_NAME = "manifest.json"
        private const val ZIP_NAME = "authors-db.zip"
        private const val PREFS = "authors_base"
        private const val KEY_VERSION = "version"
        private const val KEY_AUTHORS = "authors"
        private const val KEY_WORKS = "works"
        private const val KEY_BYTES = "bytes"
    }
}
