package ru.svoytil.v2.util

import android.content.Context
import android.net.Uri
import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

/**
 * Извлечение текста из документов для контекста ИИ-помощника.
 * Поддерживает: txt / md / csv / json / xml / html / rtf (как текст),
 * docx / odt (распаковка XML). PDF — TODO (потребует отдельной библиотеки).
 * Возвращает null при неудаче.
 */
object DocumentTextExtractor {

    private const val MAX_CHARS = 8000

    fun extract(context: Context, uri: Uri): String? {
        val name = fileName(context, uri).lowercase()
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null

        val text = when {
            name.endsWith(".docx") -> extractDocx(bytes)
            name.endsWith(".odt") -> extractOdt(bytes)
            name.endsWith(".pdf") -> null // PDF: не поддерживается в этой версии
            else -> decodeText(bytes)
        } ?: return null
        return text.take(MAX_CHARS)
    }

    /** Имя файла по Uri (для определения формата и имени при загрузке на сервер). */
    fun fileName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            }
        }.getOrNull() ?: ""
    }

    /** docx — ZIP: word/document.xml, текст в тегах <w:t>. */
    private fun extractDocx(bytes: ByteArray): String? {
        val xml = readZipEntry(bytes, "word/document.xml") ?: return null
        val paragraphs = Regex("<w:p[ >].*?</w:p>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
            .map { m ->
                Regex("<w:t[^>]*>([^<]*)</w:t>").findAll(m.value)
                    .map { it.groupValues[1] }.joinToString("")
            }.filter { it.isNotBlank() }.joinToString("\n")
        return unescapeXml(paragraphs).ifBlank { null }
    }

    /** odt — ZIP: content.xml, текст в тегах <text:p> / <text:h>. */
    private fun extractOdt(bytes: ByteArray): String? {
        val xml = readZipEntry(bytes, "content.xml") ?: return null
        val paras = Regex("<text:[hp][^>]*>(.*?)</text:[hp]>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).map { m -> stripTags(m.groupValues[1]) }
            .filter { it.isNotBlank() }.joinToString("\n")
        return unescapeXml(paras).ifBlank { null }
    }

    private fun readZipEntry(bytes: ByteArray, entryName: String): String? {
        return runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name.equals(entryName, ignoreCase = true)) {
                        return@use zip.readBytes().toString(Charsets.UTF_8)
                    }
                    entry = zip.nextEntry
                }
                null
            }
        }.getOrNull()
    }

    private fun stripTags(s: String): String = s.replace(Regex("<[^>]+>"), " ").trim()

    private fun decodeText(bytes: ByteArray): String? {
        val utf8 = bytes.toString(Charsets.UTF_8)
        // Грубая проверка валидности UTF-8 (иначе пробуем Windows-1251).
        return if (utf8.contains('\uFFFD')) {
            bytes.toString(Charset.forName("windows-1251"))
        } else {
            utf8
        }.trim().ifBlank { null }
    }

    private fun unescapeXml(s: String): String = s
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace(Regex("\\s+"), " ")
}
