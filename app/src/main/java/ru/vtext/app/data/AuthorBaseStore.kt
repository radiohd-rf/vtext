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
