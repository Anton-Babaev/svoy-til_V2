package ru.svoytil.v2.util

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.vosk.Model
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Провайдер модели Vosk (офлайн ASR, wake word — 06 §5).
 *
 * При первом запуске скачивает модель small-ru (~44 МБ) с нашего сервера
 * (agent.svoy-til.ru) и распаковывает во внутреннее хранилище.
 * Модель не коммитится в репозиторий.
 */
object VoskModelProvider {

    private const val MODEL_DIR = "vosk-model-small-ru-0.22"
    // Модель размещена на нашем сервере (быстрее и надёжнее, чем alphacephei.com).
    private const val MODEL_URL = "https://agent.svoy-til.ru/v2/apk/vosk-model-small-ru-0.22.zip"

    fun loadModel(context: Context): Model? {
        val modelDir = File(context.filesDir, MODEL_DIR)
        return if (modelDir.isDirectory && File(modelDir, "am").isDirectory) {
            Model(modelDir.absolutePath)
        } else {
            null
        }
    }

    /** Загружает модель; при отсутствии — скачивает и распаковывает (сеть, IO-поток).
     *  `onProgress` — (загружено байт, всего байт); total=0, если сервер не сообщил размер. */
    suspend fun downloadAndUnpack(
        context: Context,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): Model? {
        loadModel(context)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val zipFile = File(context.cacheDir, "vosk-model.zip")
                var downloaded = 0L
                val conn = URL(MODEL_URL).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 20_000
                    conn.readTimeout = 60_000
                    val total = conn.contentLengthLong
                    conn.inputStream.use { input ->
                        zipFile.outputStream().use { out ->
                            val buf = ByteArray(65536)
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                out.write(buf, 0, read)
                                downloaded += read
                                onProgress(downloaded, total)
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
                ZipInputStream(FileInputStream(zipFile)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val target = File(context.filesDir, entry.name)
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            target.outputStream().use { zis.copyTo(it) }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                zipFile.delete()
                loadModel(context)
            }.getOrNull()
        }
    }
}
