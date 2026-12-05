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
            val staging = File(appContext.filesDir, "ocr.import")
            staging.deleteRecursively()
            staging.mkdirs()
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IOException("не удалось открыть архив")
            input.use { stream ->
                ZipInputStream(stream.buffered()).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val name = entry.name.replace('\\', '/')
                        val relative = if (name.contains('/')) name.substringAfter('/') else name
                        if (!entry.isDirectory && relative.isNotBlank()) {
                            val target = File(staging, relative)
                            if (target.canonicalFile.startsWith(staging.canonicalFile)) {
                                target.parentFile?.mkdirs()
                                target.outputStream().use { output -> zip.copyTo(output) }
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
            dir.deleteRecursively()
            if (!staging.renameTo(dir)) {
                staging.copyRecursively(dir, overwrite = true)
                staging.deleteRecursively()
            }
            onProgress(1f)
        }

    private companion object {
        val REQUIRED = listOf("det.onnx", "rec.onnx", "meta.json")
    }
}
