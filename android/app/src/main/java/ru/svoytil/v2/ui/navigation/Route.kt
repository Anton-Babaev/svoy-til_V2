package ru.svoytil.v2.ui.navigation

/**
 * Типизированные маршруты (sealed class) для всех экранов из 06 §7 / 07 §3.
 * Аргументы: id (UUID) / date (ISO). Имена — kebab-case по соглашению 00 §5.
 * `pattern` — шаблон маршрута для NavHost; `route()` — конкретный маршрут для navigate().
 */
sealed class Route(val pattern: String) {

    abstract fun route(): String

    data object Dashboard : Route("dashboard") {
        override fun route() = pattern
    }

    data class Search(val query: String = "") : Route("search?query={query}") {
        override fun route() = if (query.isBlank()) "search" else "search?query=" + android.net.Uri.encode(query)
        companion object {
            const val ARG_QUERY = "query"
            const val PATTERN = "search?query={query}"
        }
    }

    data object ContentList : Route("content/list") {
        override fun route() = pattern
    }

    data class ContentCreate(val type: String = "NEWS") : Route("content/create/{type}") {
        override fun route() = "content/create/$type"
        companion object {
            const val ARG_TYPE = "type"
            const val PATTERN = "content/create/{type}"
        }
    }

    data object ContentGenerate : Route("content/generate") {
        override fun route() = pattern
    }

    data class ContentEdit(val id: String) : Route("content/edit/{id}") {
        override fun route() = "content/edit/$id"
        companion object {
            const val ARG_ID = "id"
            const val PATTERN = "content/edit/{id}"
        }
    }

    data object ContentApproval : Route("content/approval") {
        override fun route() = pattern
    }

    data class ContentAssistant(val type: String) : Route("content/assistant/{type}") {
        override fun route() = "content/assistant/$type"
        companion object {
            const val ARG_TYPE = "type"
            const val PATTERN = "content/assistant/{type}"
        }
    }

    data class ContentPublish(val id: String) : Route("content/publish/{id}") {
        override fun route() = "content/publish/$id"
        companion object {
            const val ARG_ID = "id"
            const val PATTERN = "content/publish/{id}"
        }
    }

    data object Calendar : Route("calendar") {
        override fun route() = pattern
    }

    data class CalendarDay(val date: String) : Route("calendar/day/{date}") {
        override fun route() = "calendar/day/$date"
        companion object {
            const val ARG_DATE = "date"
            const val PATTERN = "calendar/day/{date}"
        }
    }

    data class CalendarCreate(val type: String, val date: String? = null) : Route("calendar/create/{type}?date={date}") {
        override fun route() = "calendar/create/$type" + (date?.let { "?date=$it" } ?: "")
        companion object {
            const val ARG_TYPE = "type"
            const val ARG_DATE = "date"
            const val PATTERN = "calendar/create/{type}?date={date}"
        }
    }

    data class CalendarEdit(val id: String) : Route("calendar/edit/{id}") {
        override fun route() = "calendar/edit/$id"
        companion object {
            const val ARG_ID = "id"
            const val PATTERN = "calendar/edit/{id}"
        }
    }

    data object Contacts : Route("contacts") {
        override fun route() = pattern
    }

    data class ContactDetail(val id: String) : Route("contact/detail/{id}") {
        override fun route() = "contact/detail/$id"
        companion object {
            const val ARG_ID = "id"
            const val PATTERN = "contact/detail/{id}"
        }
    }

    data class ContactEdit(val id: String) : Route("contact/edit/{id}") {
        override fun route() = "contact/edit/$id"
        companion object {
            const val ARG_ID = "id"
            const val PATTERN = "contact/edit/{id}"
        }
    }

    data object Secrets : Route("secrets") {
        override fun route() = pattern
    }

    data object SecretCreate : Route("secret/create") {
        override fun route() = pattern
    }

    data class SecretDetail(val id: String) : Route("secret/detail/{id}") {
        override fun route() = "secret/detail/$id"
        companion object {
            const val ARG_ID = "id"
            const val PATTERN = "secret/detail/{id}"
        }
    }

    data class SecretEdit(val id: String) : Route("secret/edit/{id}") {
        override fun route() = "secret/edit/$id"
        companion object {
            const val ARG_ID = "id"
            const val PATTERN = "secret/edit/{id}"
        }
    }

    data object Documents : Route("documents") {
        override fun route() = pattern
    }

    data object Chat : Route("chat") {
        override fun route() = pattern
    }

    data object Settings : Route("settings") {
        override fun route() = pattern
    }

    data object SettingsFeatures : Route("settings/features") {
        override fun route() = pattern
    }

    data object SettingsUpdate : Route("settings/update") {
        override fun route() = pattern
    }

    data object SettingsDiagnostics : Route("settings/diagnostics") {
        override fun route() = pattern
    }

    data object SettingsPhrases : Route("settings/phrases") {
        override fun route() = pattern
    }
}
