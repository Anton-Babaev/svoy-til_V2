package ru.svoytil.v2.util

/**
 * Нормализация текста после ЛОКАЛЬНОГО распознавания (Vosk): заглавные буквы
 * и базовая пунктуация. Vosk отдаёт текст без пунктуации — для диктовки в чате
 * добавляем «.» и «?» простыми правилами (серверный SpeechKit пунктуирует сам).
 */
object TextNormalizer {

    private val QUESTION_WORDS = setOf(
        "как", "что", "где", "когда", "почему", "зачем", "кто", "кому", "сколько",
        "какой", "какая", "какие", "какое", "чей", "чья", "чьё", "откуда", "куда",
        "можно", "можно ли", "есть ли", "который", "которых",
    )

    fun normalize(raw: String): String {
        var text = raw.trim().replace(Regex("\\s+"), " ")
        if (text.isEmpty()) return text

        // Заглавная в начале и после точек.
        text = text.lowercase()
        val sb = StringBuilder(text)
        var capitalizeNext = true
        for (i in sb.indices) {
            val c = sb[i]
            when {
                c.isLetter() && capitalizeNext -> {
                    sb.setCharAt(i, c.uppercaseChar())
                    capitalizeNext = false
                }
                c == '.' || c == '!' || c == '?' -> capitalizeNext = true
            }
        }
        text = sb.toString()

        // Знак вопроса, если фраза начинается с вопросительного слова.
        val first = text.substringBefore(' ').trim()
        if (text.none { it == '.' || it == '!' || it == '?' }) {
            text += if (first in QUESTION_WORDS) "?" else "."
        }
        return text
    }
}
