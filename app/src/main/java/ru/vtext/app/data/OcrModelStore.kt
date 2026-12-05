package ru.vtext.app.data

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Модели OCR (Indra): `det.onnx`, `rec.onnx`, `meta.json` в `filesDir/ocr`.
 * Импортируются zip-архивом через SAF — как модель Silero, чтобы не тащить
 * 5,5 МБ в APK и не зависеть от хостинга.
 */
class OcrModelStore(context: Context) {

    private val appContext = context.applicationContext
    val dir: File get() = File(appContext.filesDir, "ocr")

    val isInstalled: Boolean
        get() = REQUIRED.all { File(dir, it).let { file -> file.isFile && file.length() > 0 } }

    fun delete() {
        dir.deleteRecursively()
    }

    /** Распаковывает zip с моделями (файлы могут лежать в корне или в одной папке). */
    suspend fun importZip(uri: android.net.Uri, onProgress: (Float) -> Unit = {}) =
        withContext(Dispatchers.IO) {
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IOException("не удалось открыть архив")
            extract(input, onProgress)
        }

    /** Скачивает архив моделей из GitHub Releases и распаковывает. */
    suspend fun download(onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        val target = java.io.File(appContext.cacheDir, "ocr-models.zip")
        var connection: java.net.HttpURLConnection? = null
        try {
            connection = (java.net.URL(MODELS_URL).openConnection() as java.net.HttpURLConnection)
                .apply {
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                }
            connection.connect()
            if (connection.responseCode !in 200..299) {
                throw IOException("сервер ответил ${connection.responseCode}")
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (total > 0) onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            target.inputStream().use { extract(it, onProgress) }
        } finally {
            target.delete()
            connection?.disconnect()
        }
    }

    private fun extract(input: java.io.InputStream, onProgress: (Float) -> Unit) {
            val staging = File(appContext.filesDir, "ocr.import")
            staging.deleteRecursively()
            staging.mkdirs()
            input.use { stream ->
                ZipInputStream(stream.buffered()).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val name = entry.name.replace('\\', '/')
                        val relative = if (name.contains('/')) name.substringAfter('/') else name
                        if (!entry.isDirectory && relative.isNotBlank()) {
                            val file = File(staging, relative)
                            if (file.canonicalFile.startsWith(staging.canonicalFile)) {
                                file.parentFile?.mkdirs()
                                file.outputStream().use { output -> zip.copyTo(output) }
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }
            // Если модели лежат в подпапке — поднимаем их наверх.
            REQUIRED.forEach { name ->
                if (!File(staging, name).isFile) {
                    val nested = staging.walkTopDown().firstOrNull { it.isFile && it.name == name }
                    nested?.copyTo(File(staging, name), overwrite = true)
                }
            }
            val missing = REQUIRED.filter { !File(staging, it).isFile || File(staging, it).length() == 0L }
            if (missing.isNotEmpty()) {
                staging.deleteRecursively()
                throw IOException("в архиве нет: ${missing.joinToString()}")
            }
            val destination = File(appContext.filesDir, "ocr")
            destination.deleteRecursively()
            if (!staging.renameTo(destination)) {
                staging.copyRecursively(destination, overwrite = true)
                staging.deleteRecursively()
            }
            onProgress(1f)
    }

    private companion object {
        const val MODELS_URL =
            "https://github.com/radiohd-rf/vtext/releases/download/ocr-models-v1/indra-ru.zip"
        val REQUIRED = listOf("det.onnx", "rec.onnx", "meta.json")
    }
}
