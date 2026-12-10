package ru.svoytil.v2.util

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * «Чёрный ящик» приложения: кольцевой буфер в памяти + файл на диске.
 * Пишет ключевые события голосового цикла, диктовки и обновлений —
 * пользователь отправляет их разработчику с экрана «Диагностика».
 */
object AppLog {

    private const val MAX_LINES = 400
    private val lines = ArrayDeque<String>()
    private var file: File? = null
    private val lock = Any()
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun init(context: Context) {
        synchronized(lock) {
            if (file == null) {
                file = File(context.filesDir, "logs/app.log").apply {
                    parentFile?.mkdirs()
                }
            }
        }
    }

    fun d(tag: String, msg: String) = write("D", tag, msg, null)

    fun e(tag: String, msg: String, t: Throwable? = null) = write("E", tag, msg, t)

    private fun write(level: String, tag: String, msg: String, t: Throwable?) {
        val suffix = t?.let { " | ${it.javaClass.simpleName}: ${it.message}" } ?: ""
        val line = "${fmt.format(Date())} $level/$tag: $msg$suffix"
        synchronized(lock) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
            runCatching { file?.appendText(line + "\n") }
        }
        android.util.Log.println(android.util.Log.INFO, "AppLog", line)
    }

    /** Последние [n] строк лога (для экрана диагностики и отправки). */
    fun last(n: Int = 200): String = synchronized(lock) { lines.takeLast(n).joinToString("\n") }
}
